package com.branwilliams.cubes.save;

import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.branwilliams.cubes.world.ColumnGenerator;
import com.branwilliams.cubes.world.ColumnPos;
import com.branwilliams.cubes.world.TestWorlds;
import com.branwilliams.cubes.world.WorldProperties;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Records, world headers, the column codec, region files and material remapping.
 */
public class SaveFormatTest {

    @TempDir
    Path temp;

    // --- Records

    @Test
    public void testRecordsRoundTripAndUnknownTagsAreSkipped() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new RecordWriter(bytes).header("TEST", 1, 7)
                .record("AAAA", out -> out.writeInt(42))
                .record("ZZZZ", out -> out.writeUTF("from a newer version"))
                .record("BBBB", out -> out.writeUTF("hello"))
                .flush();

        RecordReader reader = new RecordReader(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(new RecordReader.Header(1, 7), reader.header("TEST", 1));
        List<RecordReader.Record> records = reader.readAll();
        assertEquals(3, records.size());
        assertEquals(42, RecordReader.require(records, "AAAA").data().readInt());
        assertEquals("hello", RecordReader.require(records, "BBBB").data().readUTF());
        assertThrows(SaveFormatException.class, () -> RecordReader.require(records, "CCCC"));
    }

    @Test
    public void testTruncatedRecordsAndBadHeadersAreErrors() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new RecordWriter(bytes).header("TEST", 1, 0).record("AAAA", out -> out.write(new byte[100])).flush();
        byte[] whole = bytes.toByteArray();

        for (int cut : new int[] {whole.length - 1, whole.length - 60, 8 + 2, 8 + 6}) {
            RecordReader reader = new RecordReader(new ByteArrayInputStream(Arrays.copyOf(whole, cut)));
            reader.header("TEST", 1);
            assertThrows(SaveFormatException.class, reader::readAll, "cut at " + cut);
        }
        assertThrows(SaveFormatException.class,
                () -> new RecordReader(new ByteArrayInputStream(whole)).header("NOPE", 1));
        assertThrows(SaveFormatException.class,
                () -> new RecordReader(new ByteArrayInputStream(Arrays.copyOf(whole, 3))).header("TEST", 1));

        ByteArrayOutputStream newer = new ByteArrayOutputStream();
        new RecordWriter(newer).header("TEST", 9, 0).flush();
        assertThrows(SaveFormatException.class,
                () -> new RecordReader(new ByteArrayInputStream(newer.toByteArray())).header("TEST", 1));
    }

    // --- world.dat

    @Test
    public void testWorldHeaderRoundTrip() throws IOException {
        GeneratorSettings settings = GeneratorSettings.defaults().with("groundHeight", 30F).with("extra", 7L);
        WorldHeader header = new WorldHeader("My World", 1000L, 2000L, -1234567890123L, settings, 0.25F, 1F, 32, 4);
        header.getMaterials().put(1, "grass");
        header.getMaterials().put(5, "rock");
        header.setPlayer(new PlayerData(new Vector3f(1.5F, -2F, 300F), 45F, -10F, 1, 3, 1.7F, "rock"));
        Path file = temp.resolve("world.dat");
        header.writeAtomically(file);
        assertFalse(Files.exists(temp.resolve("world.dat.tmp")));

        WorldHeader read = WorldHeader.read(file);
        assertEquals("My World", read.getName());
        assertEquals(1000L, read.getCreatedAt());
        assertEquals(2000L, read.getLastPlayed());
        assertEquals(-1234567890123L, read.getSeed());
        assertEquals(settings, read.getGenerator());
        assertEquals(0.25F, read.getIsoLevel());
        assertEquals(32, read.getSectionSize());
        assertEquals(4, read.getHeightInSections());
        assertEquals(Map.of(1, "grass", 5, "rock"), read.getMaterials());
        PlayerData player = read.getPlayer();
        assertEquals(new Vector3f(1.5F, -2F, 300F), player.position());
        assertEquals(45F, player.yaw());
        assertEquals(-10F, player.pitch());
        assertEquals(1, player.tool());
        assertEquals(3, player.editRadius());
        assertEquals(1.7F, player.editRate());
        assertEquals("rock", player.selectedMaterial());
        assertEquals(128, read.toProperties().getWorldHeight());
    }

    @Test
    public void testAWorldHeaderWithAnUnknownRecordStillReads() throws IOException {
        WorldHeader header = new WorldHeader("w", 1L, 2L, 3L, GeneratorSettings.defaults(), 0F, 1F, 16, 2);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        header.write(bytes);
        ByteArrayOutputStream extra = new ByteArrayOutputStream();
        new RecordWriter(extra).record("FUTR", out -> out.writeUTF("something new"));
        byte[] combined = new byte[bytes.size() + extra.size()];
        System.arraycopy(bytes.toByteArray(), 0, combined, 0, bytes.size());
        System.arraycopy(extra.toByteArray(), 0, combined, bytes.size(), extra.size());
        assertEquals(3L, WorldHeader.read(new ByteArrayInputStream(combined)).getSeed());
        assertNull(WorldHeader.read(new ByteArrayInputStream(combined)).getPlayer(), "PLYR is optional");
    }

    // --- Column codec

    /** A generated column (mixed sections) plus one all-air and one saturated, single-material section. */
    private static StoredColumn sampleColumn(ColumnPos pos) {
        WorldProperties properties = new WorldProperties(4, new Vector3i(16), 1F, 0F);
        ColumnGenerator generator = new ColumnGenerator(TestWorlds.caves(17), properties);
        TerrainChunkData[] sections = generator.generate(pos, null, 0F).sections();
        sections[3] = new TerrainChunkData(16, 16, 16);
        for (int i = 0; i < sections[3].volume(); i++) {
            sections[3].setRawDensity(i, TerrainChunkData.encodeDensity(-TerrainChunkData.MAX_DENSITY));
        }
        sections[0] = new TerrainChunkData(16, 16, 16);
        for (int i = 0; i < sections[0].volume(); i++) {
            sections[0].setRawDensity(i, TerrainChunkData.encodeDensity(TerrainChunkData.MAX_DENSITY));
        }
        sections[0].fillMaterial(2);
        return new StoredColumn(pos, sections, 3, true);
    }

    private static void assertSameData(TerrainChunkData expected, TerrainChunkData actual, String what) {
        for (int i = 0; i < expected.volume(); i++) {
            assertEquals(expected.getRawDensity(i), actual.getRawDensity(i), what + " density at " + i);
            assertEquals(expected.getMaterialAt(i), actual.getMaterialAt(i), what + " material at " + i);
        }
    }

    @Test
    public void testColumnsRoundTripThroughTheCodec() throws IOException {
        StoredColumn column = sampleColumn(new ColumnPos(-40, 7));
        assertTrue(column.sections()[1].getUniformMaterial() < 0, "a section with mixed materials");
        for (int compression : new int[] {SaveFormat.COMPRESSION_NONE, SaveFormat.COMPRESSION_DEFLATE}) {
            byte[] payload = ColumnCodec.encode(column, MaterialMapping.identity(), compression);
            StoredColumn decoded = ColumnCodec.decode(payload, column.pos(), 4, 16, MaterialMapping.identity());
            assertEquals(column.pos(), decoded.pos());
            assertEquals(3, decoded.generatorVersion());
            assertTrue(decoded.edited());
            for (int s = 0; s < 4; s++) {
                assertSameData(column.sections()[s], decoded.sections()[s], "section " + s);
            }
        }
        int raw = ColumnCodec.encode(column, MaterialMapping.identity(), SaveFormat.COMPRESSION_NONE).length;
        int compressed = ColumnCodec.encode(column, MaterialMapping.identity(), SaveFormat.COMPRESSION_DEFLATE).length;
        // This terrain's glowing points come from a hash, which doesn't compress; real terrain does much better.
        assertTrue(compressed < raw * 3 / 4, "deflate with predicted density: " + compressed + " of " + raw);
        // Uniform sections take a few bytes, not a full array.
        assertTrue(raw < 2 * 16 * 16 * 16 * 3 + 200, "uniform sections are stored as one value: " + raw);
    }

    @Test
    public void testDamagedPayloadsAreErrors() throws IOException {
        StoredColumn column = sampleColumn(new ColumnPos(1, 2));
        byte[] payload = ColumnCodec.encode(column, MaterialMapping.identity(), SaveFormat.COMPRESSION_DEFLATE);
        assertThrows(SaveFormatException.class, () -> ColumnCodec.decode(payload, new ColumnPos(1, 3), 4, 16,
                MaterialMapping.identity()), "the wrong column");
        assertThrows(SaveFormatException.class, () -> ColumnCodec.decode(Arrays.copyOf(payload, payload.length / 2),
                column.pos(), 4, 16, MaterialMapping.identity()), "truncated");
        byte[] garbled = payload.clone();
        for (int i = 10; i < garbled.length; i += 7) {
            garbled[i] ^= 0x5A;
        }
        assertThrows(IOException.class, () -> ColumnCodec.decode(garbled, column.pos(), 4, 16,
                MaterialMapping.identity()), "garbled");
        assertThrows(SaveFormatException.class, () -> ColumnCodec.decode(payload, column.pos(), 5, 16,
                MaterialMapping.identity()), "a world of another height");
    }

    // --- Material remapping

    private static TerrainMaterialRegistry registry(String... names) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < names.length; i++) {
            if (names[i] == null) {
                continue;
            }
            json.append(json.length() > 1 ? "," : "").append("{\"id\": ").append(i + 1).append(", \"name\": \"")
                    .append(names[i]).append("\", \"top\": {\"albedo\": \"a.png\"}}");
        }
        return TerrainMaterialRegistry.fromJson(json.append("]").toString());
    }

    @Test
    public void testMaterialsKeepTheirNamesWhenTheRegistryChanges() throws IOException {
        Map<Integer, String> saved = new TreeMap<>();
        TerrainMaterialRegistry before = registry("grass", "rock", "sand");
        MaterialMapping first = MaterialMapping.create(saved, before, 1);
        assertEquals(Map.of(1, "grass", 2, "rock", 3, "sand"), saved);

        TerrainChunkData data = new TerrainChunkData(16, 16, 16);
        for (int i = 0; i < data.volume(); i++) {
            data.setMaterial(i % 16, (i / 16) % 16, i / 256, 1 + i % 3);
        }
        TerrainChunkData[] sections = {data};
        byte[] payload = ColumnCodec.encode(new StoredColumn(new ColumnPos(0, 0), sections, 1, false), first,
                SaveFormat.COMPRESSION_DEFLATE);

        // Reordered, one material added, one removed.
        TerrainMaterialRegistry after = registry("snow", "rock", null, "grass");
        MaterialMapping second = MaterialMapping.create(saved, after, 4);
        assertEquals("snow", saved.get(4), "the new material gets a free saved id");
        StoredColumn read = ColumnCodec.decode(payload, new ColumnPos(0, 0), 1, 16, second);
        for (int i = 0; i < data.volume(); i++) {
            String name = before.get(data.getMaterialAt(i)).getName();
            int expected = name.equals("sand") ? 4 : after.get(name).getId();
            assertEquals(expected, read.sections()[0].getMaterialAt(i), "point " + i + " was " + name);
        }
    }

    // --- Region files

    private static byte[] payload(int length, int seed) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (i * 31 + seed);
        }
        return bytes;
    }

    @Test
    public void testRegionFilesKeepTheLatestPayloadAndReuseSpace() throws IOException {
        Path path = temp.resolve("r.-1.2.dat");
        try (RegionFile region = new RegionFile(path, -1, 2)) {
            assertNull(region.read(0, 0));
            region.write(0, 0, payload(5000, 1));          // 2 sectors
            region.write(31, 31, payload(100, 2));         // 1 sector
            region.write(0, 0, payload(20000, 3));         // larger: 5 sectors, moves to the end
            region.write(5, 9, payload(3000, 4));          // fits in the gap the first payload left
            region.write(31, 31, payload(10, 5));          // smaller: same size class
            assertArrayEquals(payload(20000, 3), region.read(0, 0));
            assertEquals(RegionFile.HEADER_SECTORS + 5 + 1 + 1, region.getUsedSectors());
        }
        try (RegionFile region = new RegionFile(path, -1, 2)) {
            assertArrayEquals(payload(20000, 3), region.read(0, 0));
            assertArrayEquals(payload(10, 5), region.read(31, 31));
            assertArrayEquals(payload(3000, 4), region.read(5, 9));
            assertFalse(region.has(1, 1));
            int sectors = region.getSectorCount();
            region.write(7, 7, payload(4096, 6));
            assertEquals(sectors, region.getSectorCount(), "the freed sector is reused, the file doesn't grow");
        }
        assertThrows(SaveFormatException.class, () -> new RegionFile(path, 0, 2), "the wrong region");
    }

    @Test
    public void testAnUncommittedWriteLeavesTheOldPayload() throws IOException {
        Path path = temp.resolve("r.0.0.dat");
        try (RegionFile region = new RegionFile(path, 0, 0)) {
            region.write(3, 4, payload(6000, 1));
        }
        // A crash after the new payload's sectors were written but before the table entry was: extra data at the
        // end of the file that nothing points to.
        Files.write(path, payload(3 * SaveFormat.SECTOR_SIZE, 9), java.nio.file.StandardOpenOption.APPEND);
        try (RegionFile region = new RegionFile(path, 0, 0)) {
            assertArrayEquals(payload(6000, 1), region.read(3, 4));
            region.write(3, 4, payload(7000, 2));
            assertArrayEquals(payload(7000, 2), region.read(3, 4));
        }
        // A table entry pointing past the end of the file is treated as never saved, not read.
        try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(path,
                java.nio.file.StandardOpenOption.WRITE)) {
            java.nio.ByteBuffer entry = java.nio.ByteBuffer.allocate(8).putInt(100_000).putInt(50).flip();
            channel.write(entry, 16 + (long) (1 + 1 * 32) * 8);
        }
        try (RegionFile region = new RegionFile(path, 0, 0)) {
            assertFalse(region.has(1, 1));
            assertArrayEquals(payload(7000, 2), region.read(3, 4));
        }
    }
}
