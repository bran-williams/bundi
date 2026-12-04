package com.branwilliams.cubes.save;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.BitSet;

import static com.branwilliams.cubes.save.SaveFormat.REGION_SIZE;
import static com.branwilliams.cubes.save.SaveFormat.SECTOR_SIZE;

/**
 * One region file: the payloads of up to 32 × 32 columns, laid out like Minecraft's region files.
 * <pre>
 * header        magic MCRG, format version u16, flags u16, region x i32, region z i32
 * offset table  1024 entries, one per column: start sector u32, byte length u32 (0, 0: never saved)
 * data          4 KB sectors holding column payloads
 * </pre>
 * <b>Writes commit through the offset table.</b> A new payload goes into free sectors (a gap big enough, or the end of
 * the file), the file is flushed, and only then is the column's 8-byte table entry overwritten and flushed. The old
 * sectors are freed after that. A crash leaves the table pointing at either the old payload or the new one, never at
 * a partial one.
 * <br/><br/>
 * Free space is rebuilt from the table on open. Not thread safe: one thread (the IO thread) owns each open region.
 */
public final class RegionFile implements Closeable {

    private static final Logger log = LoggerFactory.getLogger(RegionFile.class);

    public static final int COLUMNS = REGION_SIZE * REGION_SIZE;

    private static final int HEADER_BYTES = 16;

    private static final int TABLE_BYTES = COLUMNS * 8;

    /** Sectors taken by the header and the offset table. */
    static final int HEADER_SECTORS = (HEADER_BYTES + TABLE_BYTES + SECTOR_SIZE - 1) / SECTOR_SIZE;

    private final Path path;

    private final FileChannel channel;

    private final int[] sectors = new int[COLUMNS];

    private final int[] lengths = new int[COLUMNS];

    /** Sectors in use: the header's and every column's. */
    private final BitSet used = new BitSet();

    private int sectorCount;

    /**
     * Opens a region file, creating it if it doesn't exist.
     *
     * @throws SaveFormatException if the file exists but isn't a region file for this region.
     * */
    public RegionFile(Path path, int regionX, int regionZ) throws IOException {
        this.path = path;
        boolean exists = Files.exists(path) && Files.size(path) > 0;
        this.channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ,
                StandardOpenOption.WRITE);
        try {
            if (exists) {
                readHeader(regionX, regionZ);
            } else {
                writeHeader(regionX, regionZ);
            }
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    private void writeHeader(int regionX, int regionZ) throws IOException {
        ByteBuffer header = ByteBuffer.allocate(HEADER_SECTORS * SECTOR_SIZE);
        header.put(SaveFormat.tagBytes(SaveFormat.REGION_MAGIC));
        header.putShort((short) SaveFormat.FORMAT_VERSION);
        header.putShort((short) 0);
        header.putInt(regionX);
        header.putInt(regionZ);
        header.position(0);
        writeFully(header, 0);
        channel.force(true);
        used.set(0, HEADER_SECTORS);
        sectorCount = HEADER_SECTORS;
    }

    private void readHeader(int regionX, int regionZ) throws IOException {
        long size = channel.size();
        if (size < HEADER_BYTES + TABLE_BYTES) {
            throw new SaveFormatException(path + " is too short to be a region file");
        }
        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES + TABLE_BYTES);
        readFully(header, 0);
        header.flip();
        byte[] magic = new byte[4];
        header.get(magic);
        int version = header.getShort() & 0xFFFF;
        header.getShort();
        int x = header.getInt();
        int z = header.getInt();
        if (!SaveFormat.tagString(magic).equals(SaveFormat.REGION_MAGIC)) {
            throw new SaveFormatException(path + " is not a region file");
        }
        if (version < 1 || version > SaveFormat.FORMAT_VERSION) {
            throw new SaveFormatException(path + " has unsupported version " + version);
        }
        if (x != regionX || z != regionZ) {
            throw new SaveFormatException(path + " holds region " + x + "," + z + ", not " + regionX + "," + regionZ);
        }

        sectorCount = (int) Math.max(HEADER_SECTORS, (size + SECTOR_SIZE - 1) / SECTOR_SIZE);
        used.set(0, HEADER_SECTORS);
        for (int i = 0; i < COLUMNS; i++) {
            int sector = header.getInt();
            int length = header.getInt();
            if (sector == 0 && length == 0) {
                continue;
            }
            int count = sectorsFor(length);
            if (sector < HEADER_SECTORS || length <= 0 || (long) (sector + count) * SECTOR_SIZE > size
                    || used.get(sector, sector + count).cardinality() > 0) {
                log.warn("{}: column {} has a bad table entry (sector {}, length {}); it is treated as unsaved",
                        path, i, sector, length);
                continue;
            }
            sectors[i] = sector;
            lengths[i] = length;
            used.set(sector, sector + count);
        }
    }

    private static int sectorsFor(int length) {
        return (length + SECTOR_SIZE - 1) / SECTOR_SIZE;
    }

    private static int index(int localX, int localZ) {
        if (localX < 0 || localX >= REGION_SIZE || localZ < 0 || localZ >= REGION_SIZE) {
            throw new IllegalArgumentException("Local column coordinates are 0 to 31: " + localX + "," + localZ);
        }
        return localX + localZ * REGION_SIZE;
    }

    /**
     * @return True if the column has a payload.
     * */
    public boolean has(int localX, int localZ) {
        return lengths[index(localX, localZ)] > 0;
    }

    /**
     * @return The column's payload, or null if it was never saved.
     * */
    public byte[] read(int localX, int localZ) throws IOException {
        int i = index(localX, localZ);
        if (lengths[i] == 0) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.allocate(lengths[i]);
        readFully(buffer, (long) sectors[i] * SECTOR_SIZE);
        return buffer.array();
    }

    /**
     * Writes a column's payload, committing it through the offset table (see the class description).
     * */
    public void write(int localX, int localZ, byte[] payload) throws IOException {
        if (payload.length == 0) {
            throw new IllegalArgumentException("Payloads are never empty");
        }
        int i = index(localX, localZ);
        int count = sectorsFor(payload.length);
        int start = findFree(count);
        used.set(start, start + count);
        sectorCount = Math.max(sectorCount, start + count);

        // Pad to whole sectors, so the file always ends on a sector boundary.
        ByteBuffer data = ByteBuffer.allocate(count * SECTOR_SIZE);
        data.put(payload);
        data.position(0);
        writeFully(data, (long) start * SECTOR_SIZE);
        channel.force(false);

        ByteBuffer entry = ByteBuffer.allocate(8);
        entry.putInt(start).putInt(payload.length).flip();
        writeFully(entry, HEADER_BYTES + (long) i * 8);
        channel.force(false);

        int oldSector = sectors[i];
        int oldCount = sectorsFor(lengths[i]);
        sectors[i] = start;
        lengths[i] = payload.length;
        if (oldCount > 0) {
            used.clear(oldSector, oldSector + oldCount);
        }
    }

    /**
     * @return The first run of free sectors long enough, or the end of the file.
     * */
    private int findFree(int count) {
        int start = used.nextClearBit(HEADER_SECTORS);
        while (start < sectorCount) {
            int end = used.nextSetBit(start);
            if (end < 0 || end - start >= count) {
                return start;
            }
            start = used.nextClearBit(end);
        }
        return sectorCount;
    }

    private void writeFully(ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) {
            position += channel.write(buffer, position);
        }
    }

    private void readFully(ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, position);
            if (read < 0) {
                throw new SaveFormatException(path + " ends inside a payload");
            }
            position += read;
        }
    }

    /**
     * @return The number of sectors the file spans.
     * */
    public int getSectorCount() {
        return sectorCount;
    }

    /**
     * @return The number of sectors holding the header, the table, or a column's payload.
     * */
    public int getUsedSectors() {
        return used.cardinality();
    }

    public Path getPath() {
        return path;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
