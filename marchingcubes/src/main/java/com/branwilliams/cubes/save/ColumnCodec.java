package com.branwilliams.cubes.save;

import com.branwilliams.cubes.save.RecordReader.Record;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.world.ColumnPos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Encodes a column for a region file. A payload is a compression type ({@code u8}) followed by a record stream,
 * compressed:
 * <pre>
 * COLH  column x and z, generator version, flags (1: edited), section count
 * SECT  per section: index, flags (1: uniform density, 2: uniform material), density, material
 * WATR  per section that holds water: index, flags (1: uniform), the amounts
 * SRCS  per section with springs: index, the count and each spring's point index (varints)
 * </pre>
 * Density is stored as one value when the whole section has it. Otherwise each point is predicted from its neighbors
 * at lower x, y and z (the Lorenzo predictor), and the residual is written as a zigzag varint: residuals of smooth
 * fields are small, so most take one byte. Measured on the scene's generator (32-point sections, 4 per column), this
 * stores density in about 54 KB per column after Deflate, against 171 KB for differences along Z. Material is stored as one id per point, or one id for a uniform section, in the world's saved
 * id space ({@link MaterialMapping}). Light isn't saved.
 */
public final class ColumnCodec {

    private static final int RECORD_VERSION = 1;

    private static final int COLUMN_EDITED = 1;

    private static final int UNIFORM_DENSITY = 1;

    private static final int UNIFORM_MATERIAL = 2;

    private static final int UNIFORM_WATER = 1;

    private ColumnCodec() {}

    public static byte[] encode(StoredColumn column, MaterialMapping mapping, int compression) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(16 * 1024);
        bytes.write(compression);
        Deflater deflater = null;
        DataOutputStream out;
        if (compression == SaveFormat.COMPRESSION_DEFLATE) {
            deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
            out = new DataOutputStream(new DeflaterOutputStream(bytes, deflater, 8192));
        } else if (compression == SaveFormat.COMPRESSION_NONE) {
            out = new DataOutputStream(bytes);
        } else {
            throw new IllegalArgumentException("Unknown compression " + compression);
        }
        try {
            RecordWriter writer = new RecordWriter(out);
            TerrainChunkData[] sections = column.sections();
            writer.record(SaveFormat.COLUMN_HEADER, data -> {
                data.writeByte(RECORD_VERSION);
                data.writeInt(column.pos().x());
                data.writeInt(column.pos().z());
                data.writeShort(column.generatorVersion());
                data.writeByte(column.edited() ? COLUMN_EDITED : 0);
                data.writeByte(sections.length);
            });
            for (int s = 0; s < sections.length; s++) {
                int index = s;
                writer.record(SaveFormat.SECTION, data -> writeSection(data, index, sections[index], mapping));
            }
            for (int s = 0; s < sections.length; s++) {
                int index = s;
                if (!sections[index].isDry()) {
                    writer.record(SaveFormat.WATER, data -> writeWater(data, index, sections[index]));
                }
                if (sections[index].getSprings().length > 0) {
                    writer.record(SaveFormat.SPRINGS, data -> writeSprings(data, index, sections[index]));
                }
            }
            out.close();
        } finally {
            if (deflater != null) {
                deflater.end();
            }
        }
        return bytes.toByteArray();
    }

    /**
     * Water is uniform (one value) or stored as differences from the previous point, which are mostly zero: still
     * water changes only with depth.
     * */
    private static void writeWater(DataOutputStream out, int index, TerrainChunkData data) throws IOException {
        out.writeByte(RECORD_VERSION);
        out.writeByte(index);
        boolean uniform = data.isUniformWater();
        out.writeByte(uniform ? UNIFORM_WATER : 0);
        if (uniform) {
            out.writeShort(data.getWaterAt(0));
            return;
        }
        short previous = 0;
        for (int i = 0; i < data.volume(); i++) {
            short value = (short) data.getWaterAt(i);
            writeVarint(out, zigzag((short) (value - previous)));
            previous = value;
        }
    }

    /**
     * Springs: their count, then each one's point index.
     * */
    private static void writeSprings(DataOutputStream out, int index, TerrainChunkData data) throws IOException {
        out.writeByte(RECORD_VERSION);
        out.writeByte(index);
        int[] springs = data.getSprings();
        writeVarint(out, springs.length);
        for (int spring : springs) {
            writeVarint(out, spring);
        }
    }

    private static void readSprings(DataInputStream in, TerrainChunkData[] sections) throws IOException {
        RecordReader.recordVersion(in, SaveFormat.SPRINGS, RECORD_VERSION);
        int index = in.readUnsignedByte();
        if (index >= sections.length || sections[index] == null) {
            throw new SaveFormatException("Springs for a missing section " + index);
        }
        int count = readVarint(in);
        if (count < 0 || count > sections[index].volume()) {
            throw new SaveFormatException("Too many springs: " + count);
        }
        int[] springs = new int[count];
        for (int i = 0; i < count; i++) {
            springs[i] = readVarint(in);
            if (springs[i] < 0 || springs[i] >= sections[index].volume()) {
                throw new SaveFormatException("A spring outside its section: " + springs[i]);
            }
        }
        sections[index].setSprings(springs);
    }

    private static void readWater(DataInputStream in, TerrainChunkData[] sections) throws IOException {
        RecordReader.recordVersion(in, SaveFormat.WATER, RECORD_VERSION);
        int index = in.readUnsignedByte();
        if (index >= sections.length || sections[index] == null) {
            throw new SaveFormatException("Water for a missing section " + index);
        }
        TerrainChunkData data = sections[index];
        int flags = in.readUnsignedByte();
        if ((flags & UNIFORM_WATER) != 0) {
            data.fillWater(in.readShort());
            return;
        }
        short previous = 0;
        for (int i = 0; i < data.volume(); i++) {
            previous = (short) (previous + unzigzag(readVarint(in)));
            if (previous < 0) {
                throw new SaveFormatException("A negative water amount");
            }
            data.setWaterAt(i, previous);
        }
        data.compact();
    }

    private static void writeSection(DataOutputStream out, int index, TerrainChunkData data, MaterialMapping mapping)
            throws IOException {
        int volume = data.volume();
        boolean uniformDensity = true;
        short firstDensity = data.getRawDensity(0);
        for (int i = 1; i < volume && uniformDensity; i++) {
            uniformDensity = data.getRawDensity(i) == firstDensity;
        }
        int uniformMaterial = data.getUniformMaterial();

        out.writeByte(RECORD_VERSION);
        out.writeByte(index);
        out.writeByte((uniformDensity ? UNIFORM_DENSITY : 0) | (uniformMaterial >= 0 ? UNIFORM_MATERIAL : 0));
        if (uniformDensity) {
            out.writeShort(firstDensity);
        } else {
            int size = data.getSizeX();
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    for (int z = 0; z < size; z++) {
                        int residual = data.getRawDensity(data.index(x, y, z)) - predict(data, x, y, z);
                        writeVarint(out, zigzag((short) residual));
                    }
                }
            }
        }
        if (uniformMaterial >= 0) {
            out.writeByte(mapping.toSaved(uniformMaterial));
        } else {
            byte[] materials = new byte[volume];
            for (int i = 0; i < volume; i++) {
                materials[i] = (byte) mapping.toSaved(data.getMaterialAt(i));
            }
            out.write(materials);
        }
    }

    /**
     * Predicts a density from its already-coded neighbors at lower x, y and z (the Lorenzo predictor, exact for any
     * field that is linear in each axis). Points outside the section count as 0. Arithmetic wraps to 16 bits on both
     * sides, so the round trip is exact.
     * */
    private static int predict(TerrainChunkData data, int x, int y, int z) {
        return value(data, x - 1, y, z) + value(data, x, y - 1, z) + value(data, x, y, z - 1)
                - value(data, x - 1, y - 1, z) - value(data, x - 1, y, z - 1) - value(data, x, y - 1, z - 1)
                + value(data, x - 1, y - 1, z - 1);
    }

    private static int value(TerrainChunkData data, int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 ? 0 : data.getRawDensity(data.index(x, y, z));
    }

    /** Maps a signed 16-bit value to unsigned so small magnitudes stay small: 0, -1, 1, -2, ... → 0, 1, 2, 3, ... */
    private static int zigzag(short value) {
        return ((value << 1) ^ (value >> 15)) & 0xFFFF;
    }

    private static short unzigzag(int value) {
        return (short) ((value >>> 1) ^ -(value & 1));
    }

    /** Writes 7 bits per byte, low bits first; small residuals take one byte. */
    private static void writeVarint(DataOutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    private static int readVarint(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 21; shift += 7) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new SaveFormatException("A malformed density value");
    }

    /**
     * Decodes a payload.
     *
     * @param expected The position the payload should be for; anything else is corruption.
     * @param heightInSections The number of sections a column has.
     * @param sectionSize The size of a section along each axis.
     * @throws SaveFormatException if the payload is malformed.
     * */
    public static StoredColumn decode(byte[] payload, ColumnPos expected, int heightInSections, int sectionSize,
                                      MaterialMapping mapping) throws IOException {
        if (payload.length < 1) {
            throw new SaveFormatException("An empty column payload");
        }
        int compression = payload[0] & 0xFF;
        InputStream in = new ByteArrayInputStream(payload, 1, payload.length - 1);
        Inflater inflater = null;
        if (compression == SaveFormat.COMPRESSION_DEFLATE) {
            inflater = new Inflater();
            in = new InflaterInputStream(in, inflater, 8192);
        } else if (compression != SaveFormat.COMPRESSION_NONE) {
            throw new SaveFormatException("Unknown compression type " + compression);
        }
        try {
            List<Record> records = new RecordReader(in).readAll();
            DataInputStream header = RecordReader.require(records, SaveFormat.COLUMN_HEADER).data();
            RecordReader.recordVersion(header, SaveFormat.COLUMN_HEADER, RECORD_VERSION);
            ColumnPos pos = new ColumnPos(header.readInt(), header.readInt());
            if (!pos.equals(expected)) {
                throw new SaveFormatException("Expected column " + expected + " but the payload is for " + pos);
            }
            int generatorVersion = header.readUnsignedShort();
            boolean edited = (header.readUnsignedByte() & COLUMN_EDITED) != 0;
            int count = header.readUnsignedByte();
            if (count != heightInSections) {
                throw new SaveFormatException("Column " + pos + " has " + count + " sections, the world has "
                        + heightInSections);
            }

            TerrainChunkData[] sections = new TerrainChunkData[heightInSections];
            for (Record record : records) {
                if (record.tag().equals(SaveFormat.SECTION)) {
                    readSection(record.data(), sections, sectionSize, mapping);
                }
            }
            for (int s = 0; s < sections.length; s++) {
                if (sections[s] == null) {
                    throw new SaveFormatException("Column " + pos + " is missing section " + s);
                }
            }
            for (Record record : records) {
                if (record.tag().equals(SaveFormat.WATER)) {
                    readWater(record.data(), sections);
                } else if (record.tag().equals(SaveFormat.SPRINGS)) {
                    readSprings(record.data(), sections);
                }
            }
            return new StoredColumn(pos, sections, generatorVersion, edited);
        } catch (java.io.EOFException e) {
            throw new SaveFormatException("A truncated column payload", e);
        } catch (IOException e) {
            if (e.getCause() instanceof DataFormatException || e instanceof java.util.zip.ZipException) {
                throw new SaveFormatException("A column payload that doesn't decompress", e);
            }
            throw e;
        } finally {
            if (inflater != null) {
                inflater.end();
            }
        }
    }

    private static void readSection(DataInputStream in, TerrainChunkData[] sections, int size,
                                    MaterialMapping mapping) throws IOException {
        RecordReader.recordVersion(in, SaveFormat.SECTION, RECORD_VERSION);
        int index = in.readUnsignedByte();
        if (index >= sections.length || sections[index] != null) {
            throw new SaveFormatException("Bad or repeated section index " + index);
        }
        int flags = in.readUnsignedByte();
        TerrainChunkData data = new TerrainChunkData(size, size, size);
        int volume = data.volume();
        if ((flags & UNIFORM_DENSITY) != 0) {
            short value = in.readShort();
            for (int i = 0; i < volume; i++) {
                data.setRawDensity(i, value);
            }
        } else {
            // The same order as encoding, so every point's predictor neighbors are already decoded.
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    for (int z = 0; z < size; z++) {
                        short residual = unzigzag(readVarint(in));
                        data.setRawDensity(data.index(x, y, z), (short) (predict(data, x, y, z) + residual));
                    }
                }
            }
        }
        if ((flags & UNIFORM_MATERIAL) != 0) {
            data.fillMaterial(mapping.toCurrent(in.readUnsignedByte()));
        } else {
            byte[] materials = new byte[volume];
            in.readFully(materials);
            for (int i = 0; i < volume; i++) {
                materials[i] = (byte) mapping.toCurrent(materials[i]);
            }
            data.setMaterials(materials);
            data.compact();
        }
        sections[index] = data;
    }
}
