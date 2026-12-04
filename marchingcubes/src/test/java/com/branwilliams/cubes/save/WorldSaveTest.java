package com.branwilliams.cubes.save;

import com.branwilliams.cubes.builder.MarchingCubesMeshBuilder;
import com.branwilliams.cubes.builder.SectionMeshUploader;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ChunkJobs;
import com.branwilliams.cubes.world.ChunkStreamer;
import com.branwilliams.cubes.world.ColumnGenerator;
import com.branwilliams.cubes.world.ColumnPos;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.TerrainSection;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Worlds saved and opened again through the streamer: saved columns come back exactly, unexplored columns come from
 * the seed, nothing is written for unchanged columns, and the world folder is locked while open.
 */
public class WorldSaveTest {

    private static final int SIZE = 16;

    private static final int RADIUS = 2;

    private static final Vector3f FORWARD = new Vector3f(1F, 0F, 0F);

    private static final TerrainMaterialRegistry REGISTRY = TerrainMaterialRegistry.fromJson(
            "[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"}},"
                    + " {\"id\": 2, \"name\": \"rock\", \"top\": {\"albedo\": \"r.png\"}},"
                    + " {\"id\": 3, \"name\": \"crystal\", \"top\": {\"albedo\": \"c.png\"}, \"light\": [12, 6, 2]}]");

    /** Small terrain: the ground near y = 18 of a 32-point-tall world. */
    private static final GeneratorSettings SETTINGS = GeneratorSettings.defaults()
            .with("noiseScale", 0.08F).with("groundHeight", 18F).with("groundFalloff", 8F);

    @TempDir
    Path saves;

    /**
     * A world opened from its save, streaming with inline jobs and an inline store.
     * */
    private record Session(WorldSave save, MarchingCubeWorld world, ChunkStreamer streamer, RegionWorldStore store) {

        void settle(Vector3f camera) {
            for (int frame = 0; frame < 20_000; frame++) {
                streamer.update(camera, FORWARD);
                if (streamer.isSettled()) {
                    return;
                }
            }
            fail("Streaming didn't settle: " + streamer.countStates());
        }

        void close() throws IOException {
            streamer.shutdown();
            save.close();
        }
    }

    private Path createWorld(GeneratorSettings settings) throws IOException {
        WorldHeader header = new WorldHeader("Test World", 1L, 1L, 99L, settings, 0F, 1F, SIZE, 2);
        return WorldSave.create(saves, header);
    }

    /**
     * Opens a world, building its generator from its header, optionally overriding the generator settings (as if
     * the code's generator had changed).
     * */
    private static Session open(Path folder, GeneratorSettings override) throws IOException {
        WorldSave save = WorldSave.open(folder);
        WorldHeader header = save.getHeader();
        GeneratorSettings settings = override != null ? override : header.getGenerator();
        MarchingCubeWorld world = new MarchingCubeWorld(header.toProperties(),
                settings.create(header.getSeed(), REGISTRY, header.getIsoLevel()));
        world.setDefaultMaterial(1);
        world.setGeneratorVersion(settings.version());
        world.setLighting(new WorldLighting(world, LightingRules.from(REGISTRY, header.getIsoLevel())));
        RegionWorldStore store = save.openStore(REGISTRY, 1, Runnable::run);
        ChunkStreamer streamer = new ChunkStreamer(world, ChunkJobs.inline(),
                new MarchingCubesMeshBuilder(NormalMode.GRADIENT), SectionMeshUploader.NONE, RADIUS);
        streamer.setStore(store);
        return new Session(save, world, streamer, store);
    }

    private static Map<ColumnPos, TerrainChunkData[]> snapshot(MarchingCubeWorld world) {
        Map<ColumnPos, TerrainChunkData[]> data = new HashMap<>();
        for (ChunkColumn column : world.getColumns()) {
            if (column.hasData()) {
                TerrainSection[] sections = column.getSections();
                TerrainChunkData[] copies = new TerrainChunkData[sections.length];
                for (int s = 0; s < sections.length; s++) {
                    copies[s] = sections[s].getData().copy();
                }
                data.put(column.getPos(), copies);
            }
        }
        return data;
    }

    private static void assertSameShape(TerrainChunkData[] expected, TerrainChunkData[] actual, String what) {
        for (int s = 0; s < expected.length; s++) {
            for (int i = 0; i < expected[s].volume(); i++) {
                if (expected[s].getRawDensity(i) != actual[s].getRawDensity(i)
                        || expected[s].getMaterialAt(i) != actual[s].getMaterialAt(i)) {
                    fail(what + ": section " + s + " differs at point " + i);
                }
            }
        }
    }

    private static void edit(MarchingCubeWorld world) {
        // Carve across the border of columns (0, 0) and (1, 0), and paint a glowing patch in (-1, -1).
        for (int x = 12; x < 20; x++) {
            for (int y = 10; y < 20; y++) {
                world.setDensity(x, y, 5, -3F);
                world.markDirtyAround(x, y, 5);
            }
        }
        for (int x = -10; x < -6; x++) {
            for (int y = 0; y < 16; y++) {
                world.setMaterial(x, y, -10, 3);
            }
        }
    }

    @Test
    public void testAWorldComesBackAsItWasLeft() throws IOException {
        Path folder = createWorld(SETTINGS);
        Vector3f camera = new Vector3f(8F, 30F, 8F);

        Session first = open(folder, null);
        first.settle(camera);
        // Explore a column further, so the second session can walk there without generating anything.
        first.settle(new Vector3f(8F + SIZE, 30F, 8F));
        first.settle(camera);
        edit(first.world());
        assertTrue(first.world().getColumn(0, 0).isEdited());
        first.settle(camera);
        Map<ColumnPos, TerrainChunkData[]> before = snapshot(first.world());
        int loaded = before.size();
        first.close();
        assertEquals(loaded, first.store().getColumnsWritten(), "every generated column is saved");
        assertTrue(Files.exists(folder.resolve("regions").resolve("r.0.0.dat")));
        assertTrue(Files.exists(folder.resolve("regions").resolve("r.-1.-1.dat")), "negative regions too");

        // Opened again, with the generator changed in code: terrain that was generated stays as it was.
        Session second = open(folder, SETTINGS.with("groundHeight", 24F));
        second.settle(camera);
        int compared = 0;
        for (Map.Entry<ColumnPos, TerrainChunkData[]> entry : before.entrySet()) {
            ChunkColumn column = second.world().getColumn(entry.getKey());
            if (column == null) {
                continue;
            }
            compared++;
            TerrainChunkData[] data = new TerrainChunkData[2];
            for (int s = 0; s < 2; s++) {
                data[s] = column.getSection(s).getData();
            }
            assertSameShape(entry.getValue(), data, "column " + entry.getKey());
        }
        int loadDiameter = 2 * (RADIUS + 2) + 1;
        assertEquals(loadDiameter * loadDiameter, compared, "every loaded column was saved before");
        assertTrue(second.world().getColumn(0, 0).isEdited(), "the edited flag is saved");
        assertFalse(second.world().getColumn(3, 3).isEdited());
        assertEquals(3, second.world().getMaterial(-8, 4, -10), "the painted material, by name");

        assertEquals(compared, second.store().getColumnsRead(), "every column came from the save");

        // Walking around the explored area without editing writes nothing.
        second.settle(new Vector3f(8F + SIZE, 30F, 8F));
        second.settle(camera);
        second.close();
        assertEquals(0, second.store().getColumnsWritten(), "unchanged columns aren't written back");
    }

    @Test
    public void testUnexploredTerrainComesFromTheSeedAndSettings() throws IOException {
        Path folder = createWorld(SETTINGS);
        Session first = open(folder, null);
        first.settle(new Vector3f(8F, 30F, 8F));
        first.close();

        // Far from anything explored, with the generator as saved.
        Session second = open(folder, null);
        second.settle(new Vector3f(8F + 20 * SIZE, 30F, 8F));
        ColumnGenerator fresh = new ColumnGenerator(SETTINGS.create(99L, REGISTRY, 0F),
                second.world().getWorldProperties());
        ColumnPos far = new ColumnPos(20, 0);
        TerrainChunkData[] expected = fresh.generate(far, null, 0F).sections();
        ChunkColumn column = second.world().getColumn(far);
        assertSameShape(expected, new TerrainChunkData[] {column.getSection(0).getData(),
                column.getSection(1).getData()}, "a never-generated column");
        long written = second.streamer().saveAll();
        second.close();
        assertTrue(written > 0, "newly generated columns are saved");
    }

    @Test
    public void testALoadQueuedAfterASaveSeesTheSavedData() throws IOException {
        // A store whose requests run only when the test says, as a busy IO thread would.
        Queue<Runnable> pending = new ArrayDeque<>();
        Path regions = saves.resolve("race");
        RegionWorldStore store = RegionWorldStore.withExecutor(regions, 1, SIZE, MaterialMapping.identity(),
                pending::add);
        ColumnPos pos = new ColumnPos(4, -2);
        TerrainChunkData data = new TerrainChunkData(SIZE, SIZE, SIZE);
        data.setDensity(1, 2, 3, 4.5F);
        store.save(new StoredColumn(pos, new TerrainChunkData[] {data}, 1, true));
        AtomicReference<WorldStore.LoadOutcome> outcome = new AtomicReference<>();
        store.load(pos, outcome::set);
        assertNull(outcome.get());
        while (!pending.isEmpty()) {
            pending.poll().run();
        }
        assertNotNull(outcome.get().column(), "the load ran after the save");
        assertEquals(4.5F, outcome.get().column().sections()[0].getDensity(1, 2, 3), 1e-3F);
    }

    @Test
    public void testAnOpenWorldIsLocked() throws IOException {
        Path folder = createWorld(SETTINGS);
        WorldSave open = WorldSave.open(folder);
        assertThrows(WorldLockedException.class, () -> WorldSave.open(folder));
        assertThrows(WorldLockedException.class, () -> WorldSave.delete(folder));
        open.close();
        WorldSave.open(folder).close();
        assertTrue(open.getHeader().getLastPlayed() > 1L, "closing records when it was last played");
    }

    @Test
    public void testListingCreatingAndDeletingWorlds() throws IOException {
        Path a = createWorld(SETTINGS);
        Path b = createWorld(SETTINGS);
        assertEquals("Test World", a.getFileName().toString());
        assertEquals("Test World-2", b.getFileName().toString(), "folder names are made unique");
        assertEquals("a_b_c", WorldSave.folderName(saves, "a/b\\c"));
        assertEquals("__", WorldSave.folderName(saves, ".."), "no path tricks");
        assertEquals("world", WorldSave.folderName(saves, "  "));

        Files.createDirectories(saves.resolve("broken"));
        Files.write(saves.resolve("broken").resolve(WorldHeader.FILE_NAME), new byte[] {1, 2, 3});
        List<WorldSave.Summary> worlds = WorldSave.list(saves);
        assertEquals(3, worlds.size());
        assertTrue(worlds.stream().anyMatch(world -> world.damaged() && world.folder().endsWith("broken")));

        WorldSave.rename(b, "  Renamed World ");
        WorldSave.Summary renamed = WorldSave.list(saves).stream()
                .filter(world -> world.folder().equals(b)).findFirst().orElseThrow();
        assertEquals("Renamed World", renamed.name());
        assertEquals("Test World-2", renamed.folderName(), "the folder keeps its name");
        assertEquals(99L, renamed.seed());
        assertThrows(IllegalArgumentException.class, () -> WorldSave.rename(b, " "));
        WorldSave open = WorldSave.open(b);
        assertThrows(WorldLockedException.class, () -> WorldSave.rename(b, "Busy"));
        open.closeWithoutSaving();

        WorldSave.delete(a);
        assertFalse(Files.exists(a));
        assertEquals(2, WorldSave.list(saves).size());

        assertEquals(42L, WorldSave.seedFromText("42"));
        assertEquals(WorldSave.seedFromText("hello"), WorldSave.seedFromText(" hello "));
        assertNotEquals(WorldSave.seedFromText("hello"), WorldSave.seedFromText("world"));
    }

    @Test
    public void testADamagedColumnIsGeneratedAgainAndTheRegionBackedUp() throws IOException {
        Path folder = createWorld(SETTINGS);
        Session first = open(folder, null);
        Vector3f camera = new Vector3f(8F, 30F, 8F);
        first.settle(camera);
        Map<ColumnPos, TerrainChunkData[]> before = snapshot(first.world());
        first.close();

        // Garble the middle of the region file, where column payloads are.
        Path region = folder.resolve("regions").resolve("r.0.0.dat");
        byte[] bytes = Files.readAllBytes(region);
        for (int i = 3 * SaveFormat.SECTOR_SIZE + 20; i < bytes.length; i += 3) {
            bytes[i] ^= 0x33;
        }
        Files.write(region, bytes);

        Session second = open(folder, null);
        second.settle(camera);
        assertTrue(Files.exists(folder.resolve("regions").resolve("r.0.0.dat.bak")));
        // Damaged columns were generated again from the seed, so they match what was there.
        assertSameShape(before.get(new ColumnPos(0, 0)), new TerrainChunkData[] {
                second.world().getColumn(0, 0).getSection(0).getData(),
                second.world().getColumn(0, 0).getSection(1).getData()}, "a regenerated column");
        second.close();
        assertTrue(second.store().getColumnsWritten() > 0, "regenerated columns are saved again");
    }
}
