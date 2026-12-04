package com.branwilliams.cubes.save;

import com.branwilliams.cubes.world.ColumnPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static com.branwilliams.cubes.save.SaveFormat.REGION_SHIFT;
import static com.branwilliams.cubes.save.SaveFormat.REGION_SIZE;

/**
 * Keeps columns in region files ({@code regions/r.<rx>.<rz>.dat}) on one {@code cubes-io} thread, which owns every
 * open region file. One thread orders all reads and writes, so there are no locks, and a load queued after a save of
 * the same column (a column unloaded and requested again at once) reads the saved data.
 * <br/><br/>
 * Encoding, compression and material id translation happen on the IO thread too.
 * <br/><br/>
 * <b>Damaged data</b> is logged and treated as never saved, so the column is generated again from the seed. Before
 * that, the region file is backed up to {@code r.<rx>.<rz>.dat.bak} (a damaged region header moves the file there and
 * starts a new one).
 */
public final class RegionWorldStore implements WorldStore {

    private static final Logger log = LoggerFactory.getLogger(RegionWorldStore.class);

    public static final String THREAD_NAME = "cubes-io";

    /** Region files kept open at once; the least recently used is closed first. */
    private static final int MAX_OPEN_REGIONS = 16;

    private final Path regionsDirectory;

    private final int heightInSections;

    private final int sectionSize;

    private final MaterialMapping mapping;

    private final ExecutorService ownedExecutor;

    private final Executor executor;

    private final Map<Long, RegionFile> openRegions = new LinkedHashMap<>(32, 0.75F, true);

    private final Set<Path> backedUp = new HashSet<>();

    private final AtomicLong columnsWritten = new AtomicLong();

    private final AtomicLong bytesWritten = new AtomicLong();

    private final AtomicLong columnsRead = new AtomicLong();

    private int compression = SaveFormat.COMPRESSION_DEFLATE;

    private volatile boolean closed;

    private RegionWorldStore(Path regionsDirectory, int heightInSections, int sectionSize, MaterialMapping mapping,
                             ExecutorService ownedExecutor, Executor executor) {
        this.regionsDirectory = regionsDirectory;
        this.heightInSections = heightInSections;
        this.sectionSize = sectionSize;
        this.mapping = mapping;
        this.ownedExecutor = ownedExecutor;
        this.executor = executor;
    }

    /**
     * @return A store with its own IO thread.
     * */
    public static RegionWorldStore threaded(Path regionsDirectory, int heightInSections, int sectionSize,
                                            MaterialMapping mapping) {
        ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, THREAD_NAME);
            thread.setDaemon(true);
            return thread;
        });
        return new RegionWorldStore(regionsDirectory, heightInSections, sectionSize, mapping, executor, executor);
    }

    /**
     * @return A store that runs requests on the given executor, which must run them one at a time in order. Pass
     * {@code Runnable::run} to run them on the calling thread.
     * */
    public static RegionWorldStore withExecutor(Path regionsDirectory, int heightInSections, int sectionSize,
                                                MaterialMapping mapping, Executor executor) {
        return new RegionWorldStore(regionsDirectory, heightInSections, sectionSize, mapping, null, executor);
    }

    /**
     * Sets how payloads are compressed ({@link SaveFormat#COMPRESSION_DEFLATE} by default).
     * */
    public void setCompression(int compression) {
        this.compression = compression;
    }

    // --- Requests

    @Override
    public void load(ColumnPos pos, Consumer<LoadOutcome> callback) {
        execute(() -> callback.accept(readColumn(pos)));
    }

    @Override
    public void save(StoredColumn column) {
        execute(() -> writeColumn(column));
    }

    private void execute(Runnable task) {
        if (closed) {
            throw new IllegalStateException("The world store is closed");
        }
        executor.execute(task);
    }

    @Override
    public void flush() {
        if (closed) {
            return;
        }
        FutureTask<Void> marker = new FutureTask<>(() -> {}, null);
        executor.execute(marker);
        try {
            marker.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            log.error("Flushing the world store failed", e.getCause());
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        flush();
        FutureTask<Void> closeFiles = new FutureTask<>(this::closeRegions, null);
        executor.execute(closeFiles);
        try {
            closeFiles.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            log.error("Closing region files failed", e.getCause());
        }
        closed = true;
        if (ownedExecutor != null) {
            ownedExecutor.shutdown();
            try {
                if (!ownedExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                    log.warn("The IO thread didn't stop within 10 seconds");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // --- On the IO thread

    private LoadOutcome readColumn(ColumnPos pos) {
        RegionFile region;
        try {
            region = region(pos, false);
        } catch (IOException e) {
            return new LoadOutcome(pos, null, e);
        }
        if (region == null) {
            return new LoadOutcome(pos, null, null);
        }
        try {
            byte[] payload = region.read(localX(pos), localZ(pos));
            if (payload == null) {
                return new LoadOutcome(pos, null, null);
            }
            StoredColumn column = ColumnCodec.decode(payload, pos, heightInSections, sectionSize, mapping);
            columnsRead.incrementAndGet();
            return new LoadOutcome(pos, column, null);
        } catch (IOException | RuntimeException e) {
            log.error("Column {} in {} is damaged; it will be generated again", pos, region.getPath(), e);
            backUp(region.getPath());
            return new LoadOutcome(pos, null, e);
        }
    }

    private void writeColumn(StoredColumn column) {
        try {
            byte[] payload = ColumnCodec.encode(column, mapping, compression);
            RegionFile region = region(column.pos(), true);
            region.write(localX(column.pos()), localZ(column.pos()), payload);
            columnsWritten.incrementAndGet();
            bytesWritten.addAndGet(payload.length);
        } catch (IOException | RuntimeException e) {
            log.error("Unable to save column {}", column.pos(), e);
        }
    }

    /**
     * @param create True to create the region file if it doesn't exist.
     * @return The open region file, or null if it doesn't exist and create is false.
     * */
    private RegionFile region(ColumnPos pos, boolean create) throws IOException {
        int regionX = pos.x() >> REGION_SHIFT;
        int regionZ = pos.z() >> REGION_SHIFT;
        long key = ColumnPos.key(regionX, regionZ);
        RegionFile region = openRegions.get(key);
        if (region != null) {
            return region;
        }
        Path path = regionPath(regionX, regionZ);
        if (!create && !Files.exists(path)) {
            return null;
        }
        Files.createDirectories(regionsDirectory);
        try {
            region = new RegionFile(path, regionX, regionZ);
        } catch (SaveFormatException e) {
            log.error("Region file {} is damaged; moving it to a backup and starting a new one", path, e);
            Files.move(path, backupPath(path), StandardCopyOption.REPLACE_EXISTING);
            backedUp.add(path);
            if (!create) {
                return null;
            }
            region = new RegionFile(path, regionX, regionZ);
        }
        openRegions.put(key, region);
        evictRegions();
        return region;
    }

    private void evictRegions() {
        Iterator<RegionFile> iterator = openRegions.values().iterator();
        while (openRegions.size() > MAX_OPEN_REGIONS && iterator.hasNext()) {
            RegionFile region = iterator.next();
            iterator.remove();
            closeQuietly(region);
        }
    }

    private void backUp(Path path) {
        if (!backedUp.add(path)) {
            return;
        }
        try {
            Files.copy(path, backupPath(path), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("Unable to back up {}", path, e);
        }
    }

    private void closeRegions() {
        for (RegionFile region : openRegions.values()) {
            closeQuietly(region);
        }
        openRegions.clear();
    }

    private static void closeQuietly(RegionFile region) {
        try {
            region.close();
        } catch (IOException e) {
            log.error("Unable to close {}", region.getPath(), e);
        }
    }

    // --- Paths

    public Path regionPath(int regionX, int regionZ) {
        return regionsDirectory.resolve("r." + regionX + "." + regionZ + ".dat");
    }

    private static Path backupPath(Path path) {
        return path.resolveSibling(path.getFileName() + ".bak");
    }

    private static int localX(ColumnPos pos) {
        return pos.x() & (REGION_SIZE - 1);
    }

    private static int localZ(ColumnPos pos) {
        return pos.z() & (REGION_SIZE - 1);
    }

    // --- Stats

    public long getColumnsWritten() {
        return columnsWritten.get();
    }

    public long getBytesWritten() {
        return bytesWritten.get();
    }

    public long getColumnsRead() {
        return columnsRead.get();
    }

    public MaterialMapping getMapping() {
        return mapping;
    }
}
