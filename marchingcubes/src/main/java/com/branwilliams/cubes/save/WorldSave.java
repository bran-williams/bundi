package com.branwilliams.cubes.save;

import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

/**
 * An open world on disk:
 * <pre>
 * &lt;saves&gt;/&lt;world&gt;/
 *   world.dat                  the header ({@link WorldHeader})
 *   regions/r.&lt;rx&gt;.&lt;rz&gt;.dat    32 × 32 columns per file, every generated column ({@link RegionFile})
 *   session.lock               held while the world is open
 * </pre>
 * Opening a world takes {@code session.lock}; a world another instance has open can't be opened. Close the save to
 * finish writing and release the lock.
 */
public final class WorldSave implements Closeable {

    private static final Logger log = LoggerFactory.getLogger(WorldSave.class);

    public static final String LOCK_FILE = "session.lock";

    public static final String REGIONS = "regions";

    /**
     * A world in the saves directory, for listing.
     *
     * @param damaged True if its header can't be read; then only the folder is known.
     * */
    public record Summary(Path folder, String name, long lastPlayed, long createdAt, long seed, boolean damaged) {

        /**
         * @return The folder's name, which identifies the world within the saves directory.
         * */
        public String folderName() {
            return folder.getFileName().toString();
        }
    }

    private final Path folder;

    private final WorldHeader header;

    private final FileChannel lockChannel;

    private final FileLock lock;

    private RegionWorldStore store;

    private WorldSave(Path folder, WorldHeader header, FileChannel lockChannel, FileLock lock) {
        this.folder = folder;
        this.header = header;
        this.lockChannel = lockChannel;
        this.lock = lock;
    }

    // --- The saves directory

    /**
     * Creates a world: its folder (named after the world, made unique) and its {@code world.dat}.
     *
     * @return The new world's folder.
     * */
    public static Path create(Path savesDirectory, WorldHeader header) throws IOException {
        Files.createDirectories(savesDirectory);
        Path folder = savesDirectory.resolve(folderName(savesDirectory, header.getName()));
        Files.createDirectories(folder.resolve(REGIONS));
        header.writeAtomically(folder.resolve(WorldHeader.FILE_NAME));
        return folder;
    }

    /**
     * @return A folder name for a world: the name with unsafe characters replaced, and a suffix such as {@code -2}
     * if the folder already exists.
     * */
    public static String folderName(Path savesDirectory, String name) {
        String base = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9 _-]", "_").replaceAll("\\s+", " ");
        if (base.isBlank() || base.matches("\\.+")) {
            base = "world";
        }
        if (base.length() > 48) {
            base = base.substring(0, 48);
        }
        String candidate = base;
        for (int suffix = 2; Files.exists(savesDirectory.resolve(candidate)); suffix++) {
            candidate = base + "-" + suffix;
        }
        return candidate;
    }

    /**
     * @return The worlds in the saves directory, most recently played first.
     * */
    public static List<Summary> list(Path savesDirectory) throws IOException {
        List<Summary> worlds = new ArrayList<>();
        if (!Files.isDirectory(savesDirectory)) {
            return worlds;
        }
        try (Stream<Path> folders = Files.list(savesDirectory)) {
            for (Path folder : (Iterable<Path>) folders::iterator) {
                Path file = folder.resolve(WorldHeader.FILE_NAME);
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                try {
                    WorldHeader header = WorldHeader.read(file);
                    worlds.add(new Summary(folder, header.getName(), header.getLastPlayed(), header.getCreatedAt(),
                            header.getSeed(), false));
                } catch (IOException e) {
                    log.warn("World {} is damaged", folder, e);
                    worlds.add(new Summary(folder, folder.getFileName().toString(), 0L, 0L, 0L, true));
                }
            }
        }
        worlds.sort(Comparator.comparingLong(Summary::lastPlayed).reversed());
        return worlds;
    }

    /**
     * Deletes a world's folder.
     *
     * @throws WorldLockedException if the world is open.
     * */
    public static void delete(Path folder) throws IOException {
        // Opening and closing proves nobody has it open.
        open(folder).closeWithoutSaving();
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(path);
            }
        }
    }

    /**
     * Renames a world. Its folder keeps its name; only the name shown changes.
     *
     * @throws WorldLockedException if the world is open.
     * */
    public static void rename(Path folder, String name) throws IOException {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A world needs a name");
        }
        WorldSave save = open(folder);
        try {
            save.getHeader().setName(name.trim());
            save.writeHeader();
        } finally {
            save.closeWithoutSaving();
        }
    }

    /**
     * @return A seed from text: random if blank, the number if it is one, and a hash of the text otherwise.
     * */
    public static long seedFromText(String text) {
        if (text == null || text.isBlank()) {
            return ThreadLocalRandom.current().nextLong();
        }
        String trimmed = text.trim();
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            long hash = 1125899906842597L;
            for (int i = 0; i < trimmed.length(); i++) {
                hash = 31 * hash + trimmed.charAt(i);
            }
            return hash;
        }
    }

    // --- Opening and closing

    /**
     * Opens a world: takes its session lock and reads its header.
     *
     * @throws WorldLockedException if the world is open elsewhere.
     * */
    public static WorldSave open(Path folder) throws IOException {
        Path lockPath = folder.resolve(LOCK_FILE);
        FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null;
        }
        if (lock == null) {
            channel.close();
            throw new WorldLockedException("The world in " + folder + " is already open");
        }
        try {
            WorldHeader header = WorldHeader.read(folder.resolve(WorldHeader.FILE_NAME));
            return new WorldSave(folder, header, channel, lock);
        } catch (IOException | RuntimeException e) {
            lock.release();
            channel.close();
            throw e;
        }
    }

    /**
     * Opens the world's column store, with its own IO thread. Material ids are translated between the registry and
     * the world's saved ids; materials the world hasn't seen get saved ids, and the header is rewritten so they are
     * recorded before any column uses them.
     *
     * @param executor The executor to run IO on, or null for a new {@code cubes-io} thread.
     * */
    public RegionWorldStore openStore(TerrainMaterialRegistry registry, int defaultMaterial, Executor executor)
            throws IOException {
        if (store != null) {
            throw new IllegalStateException("The store is already open");
        }
        MaterialMapping mapping = MaterialMapping.create(header.getMaterials(), registry, defaultMaterial);
        writeHeader();
        Path regions = folder.resolve(REGIONS);
        store = executor == null
                ? RegionWorldStore.threaded(regions, header.getHeightInSections(), header.getSectionSize(), mapping)
                : RegionWorldStore.withExecutor(regions, header.getHeightInSections(), header.getSectionSize(),
                mapping, executor);
        return store;
    }

    /**
     * Rewrites {@code world.dat} from the header.
     * */
    public void writeHeader() throws IOException {
        header.writeAtomically(folder.resolve(WorldHeader.FILE_NAME));
    }

    /**
     * Finishes writing columns, writes the header with the time last played, closes the store and releases the
     * lock.
     * */
    @Override
    public void close() throws IOException {
        try {
            if (store != null) {
                store.close();
            }
            header.setLastPlayed(System.currentTimeMillis());
            writeHeader();
        } finally {
            releaseLock();
        }
    }

    /**
     * Closes the store and releases the lock without rewriting the header.
     * */
    public void closeWithoutSaving() throws IOException {
        try {
            if (store != null) {
                store.close();
            }
        } finally {
            releaseLock();
        }
    }

    private void releaseLock() throws IOException {
        if (lock.isValid()) {
            lock.release();
        }
        lockChannel.close();
    }

    public Path getFolder() {
        return folder;
    }

    public WorldHeader getHeader() {
        return header;
    }

    /**
     * @return The column store, or null before {@link #openStore}.
     * */
    public RegionWorldStore getStore() {
        return store;
    }
}
