package com.branwilliams.cubes.save;

import com.branwilliams.cubes.save.RecordReader.Record;
import com.branwilliams.cubes.world.WorldProperties;
import org.joml.Vector3f;
import org.joml.Vector3i;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A world's {@code world.dat}: its name and times, seed, generator, grid, saved material ids and the player.
 * <pre>
 * META  name, created-at and last-played times (epoch millis)
 * SEED  seed
 * GENR  generator type, version and parameters ({@link GeneratorSettings})
 * GRID  iso level, cube size, section size, sections per column
 * MATS  saved material id → material name, the id space of this world's region files
 * PLYR  camera position, yaw, pitch, tool, brush radius, edit rate, selected material (optional)
 * </pre>
 * The file is small and rewritten whole: written to {@code world.dat.tmp}, then moved over the old one atomically.
 */
public final class WorldHeader {

    public static final String FILE_NAME = "world.dat";

    private static final int RECORD_VERSION = 1;

    private String name;

    private final long createdAt;

    private long lastPlayed;

    private final long seed;

    private final GeneratorSettings generator;

    private float isoLevel;

    private final float cubeSize;

    private final int sectionSize;

    private final int heightInSections;

    /** Saved material id → name. */
    private final Map<Integer, String> materials = new TreeMap<>();

    private PlayerData player;

    public WorldHeader(String name, long createdAt, long lastPlayed, long seed, GeneratorSettings generator,
                       float isoLevel, float cubeSize, int sectionSize, int heightInSections) {
        if (sectionSize < 1 || sectionSize > 128 || Integer.bitCount(sectionSize) != 1) {
            throw new IllegalArgumentException("Section sizes are powers of two up to 128: " + sectionSize);
        }
        if (heightInSections < 1 || heightInSections > 255) {
            throw new IllegalArgumentException("A column holds 1 to 255 sections: " + heightInSections);
        }
        this.name = name;
        this.createdAt = createdAt;
        this.lastPlayed = lastPlayed;
        this.seed = seed;
        this.generator = generator;
        this.isoLevel = isoLevel;
        this.cubeSize = cubeSize;
        this.sectionSize = sectionSize;
        this.heightInSections = heightInSections;
    }

    /**
     * @return The world's grid, as {@link WorldProperties}.
     * */
    public WorldProperties toProperties() {
        return new WorldProperties(heightInSections, new Vector3i(sectionSize), cubeSize, isoLevel);
    }

    // --- Reading and writing

    public static WorldHeader read(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            return read(in);
        }
    }

    public static WorldHeader read(InputStream in) throws IOException {
        RecordReader reader = new RecordReader(in);
        reader.header(SaveFormat.WORLD_MAGIC, SaveFormat.FORMAT_VERSION);
        List<Record> records = reader.readAll();

        DataInputStream meta = data(records, SaveFormat.META);
        String name = meta.readUTF();
        long createdAt = meta.readLong();
        long lastPlayed = meta.readLong();

        long seed = data(records, SaveFormat.SEED).readLong();
        GeneratorSettings generator = GeneratorSettings.read(data(records, SaveFormat.GENERATOR));

        DataInputStream grid = data(records, SaveFormat.GRID);
        float isoLevel = grid.readFloat();
        float cubeSize = grid.readFloat();
        int sectionSize = grid.readUnsignedByte();
        int heightInSections = grid.readUnsignedByte();

        WorldHeader header;
        try {
            header = new WorldHeader(name, createdAt, lastPlayed, seed, generator, isoLevel, cubeSize, sectionSize,
                    heightInSections);
        } catch (IllegalArgumentException e) {
            throw new SaveFormatException("Bad GRID record: " + e.getMessage(), e);
        }

        DataInputStream materials = data(records, SaveFormat.MATERIALS);
        int count = materials.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            header.materials.put(materials.readUnsignedByte(), materials.readUTF());
        }

        Record player = RecordReader.find(records, SaveFormat.PLAYER);
        if (player != null) {
            DataInputStream data = player.data();
            RecordReader.recordVersion(data, SaveFormat.PLAYER, RECORD_VERSION);
            Vector3f position = new Vector3f(data.readFloat(), data.readFloat(), data.readFloat());
            header.player = new PlayerData(position, data.readFloat(), data.readFloat(), data.readUnsignedByte(),
                    data.readUnsignedShort(), data.readFloat(), data.readUTF());
        }
        return header;
    }

    /**
     * @return The payload of a required record, after its record version.
     * */
    private static DataInputStream data(List<Record> records, String tag) throws IOException {
        DataInputStream data = RecordReader.require(records, tag).data();
        RecordReader.recordVersion(data, tag, RECORD_VERSION);
        return data;
    }

    public void write(OutputStream out) throws IOException {
        RecordWriter writer = new RecordWriter(out);
        writer.header(SaveFormat.WORLD_MAGIC, SaveFormat.FORMAT_VERSION, 0);
        writer.record(SaveFormat.META, data -> {
            data.writeByte(RECORD_VERSION);
            data.writeUTF(name);
            data.writeLong(createdAt);
            data.writeLong(lastPlayed);
        });
        writer.record(SaveFormat.SEED, data -> {
            data.writeByte(RECORD_VERSION);
            data.writeLong(seed);
        });
        writer.record(SaveFormat.GENERATOR, data -> {
            data.writeByte(RECORD_VERSION);
            generator.write(data);
        });
        writer.record(SaveFormat.GRID, data -> {
            data.writeByte(RECORD_VERSION);
            data.writeFloat(isoLevel);
            data.writeFloat(cubeSize);
            data.writeByte(sectionSize);
            data.writeByte(heightInSections);
        });
        writer.record(SaveFormat.MATERIALS, data -> {
            data.writeByte(RECORD_VERSION);
            data.writeShort(materials.size());
            for (Map.Entry<Integer, String> entry : materials.entrySet()) {
                data.writeByte(entry.getKey());
                data.writeUTF(entry.getValue());
            }
        });
        if (player != null) {
            writer.record(SaveFormat.PLAYER, data -> {
                data.writeByte(RECORD_VERSION);
                data.writeFloat(player.position().x);
                data.writeFloat(player.position().y);
                data.writeFloat(player.position().z);
                data.writeFloat(player.yaw());
                data.writeFloat(player.pitch());
                data.writeByte(player.tool());
                data.writeShort(player.editRadius());
                data.writeFloat(player.editRate());
                data.writeUTF(player.selectedMaterial() == null ? "" : player.selectedMaterial());
            });
        }
        writer.flush();
    }

    /**
     * Writes the header to a temporary file beside the target, then moves it over the target atomically, so a crash
     * leaves either the old file or the new one.
     * */
    public void writeAtomically(Path file) throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(temporary))) {
            write(out);
        }
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // --- Properties

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getLastPlayed() {
        return lastPlayed;
    }

    public void setLastPlayed(long lastPlayed) {
        this.lastPlayed = lastPlayed;
    }

    public long getSeed() {
        return seed;
    }

    public GeneratorSettings getGenerator() {
        return generator;
    }

    public float getIsoLevel() {
        return isoLevel;
    }

    public void setIsoLevel(float isoLevel) {
        this.isoLevel = isoLevel;
    }

    public float getCubeSize() {
        return cubeSize;
    }

    public int getSectionSize() {
        return sectionSize;
    }

    public int getHeightInSections() {
        return heightInSections;
    }

    /**
     * @return Saved material id → name: the id space of this world's region files. Live; {@link MaterialMapping}
     * extends it.
     * */
    public Map<Integer, String> getMaterials() {
        return materials;
    }

    /**
     * @return The saved player, or null for a world that hasn't been played.
     * */
    public PlayerData getPlayer() {
        return player;
    }

    public void setPlayer(PlayerData player) {
        this.player = player;
    }
}
