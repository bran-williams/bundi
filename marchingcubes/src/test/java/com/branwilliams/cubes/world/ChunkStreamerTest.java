package com.branwilliams.cubes.world;

import com.branwilliams.cubes.builder.MarchingCubesMeshBuilder;
import com.branwilliams.cubes.builder.SectionMeshData;
import com.branwilliams.cubes.builder.SectionMeshUploader;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Streaming without OpenGL: columns reach their targets by distance, nothing is meshed before its neighbors are lit,
 * columns unload behind a moving camera, edits are rebuilt, and workers shut down.
 */
public class ChunkStreamerTest {

    private static final int SIZE = 16;

    private static final int RADIUS = 2;

    private static final Vector3f FORWARD = new Vector3f(1F, 0F, 0F);

    /**
     * Keeps the last mesh uploaded for each section, in place of OpenGL.
     * */
    private static final class RecordingUploader implements SectionMeshUploader {

        final Map<TerrainSection, SectionMeshData> meshes = new IdentityHashMap<>();

        int uploads;

        int releases;

        @Override
        public long upload(TerrainSection section, SectionMeshData data) {
            uploads++;
            if (data.isEmpty()) {
                meshes.remove(section);
            } else {
                meshes.put(section, data);
            }
            return data.byteSize();
        }

        @Override
        public void release(TerrainSection section) {
            if (meshes.remove(section) != null) {
                releases++;
            }
        }

        @Override
        public void destroy() {
            meshes.clear();
        }
    }

    private static ChunkStreamer streamer(MarchingCubeWorld world, ChunkJobs jobs, RecordingUploader uploader) {
        return new ChunkStreamer(world, jobs, new MarchingCubesMeshBuilder(NormalMode.GRADIENT), uploader, RADIUS);
    }

    private static void settle(ChunkStreamer streamer, Vector3f camera) throws InterruptedException {
        for (int frame = 0; frame < 20_000; frame++) {
            streamer.update(camera, FORWARD);
            if (streamer.isSettled()) {
                return;
            }
            if (streamer.getJobs().getThreads() > 0) {
                Thread.sleep(1);
            }
        }
        fail("Streaming didn't settle: " + streamer.countStates());
    }

    private static void assertTargetsReached(MarchingCubeWorld world, int centerX, int centerZ) {
        for (int x = centerX - RADIUS - 2; x <= centerX + RADIUS + 2; x++) {
            for (int z = centerZ - RADIUS - 2; z <= centerZ + RADIUS + 2; z++) {
                ChunkColumn column = world.getColumn(x, z);
                assertNotNull(column, "column " + x + "," + z);
                int distance = column.getPos().distance(centerX, centerZ);
                ColumnState expected = distance <= RADIUS ? ColumnState.READY
                        : distance == RADIUS + 1 ? ColumnState.LIT : ColumnState.GENERATED;
                assertTrue(column.getState().isAtLeast(expected), column + " at distance " + distance);
                if (distance > RADIUS + 1) {
                    assertNotEquals(ColumnState.READY, column.getState(), "only columns in view are meshed");
                }
            }
        }
    }

    @Test
    public void testColumnsReachTheirTargetsByDistance() throws InterruptedException {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 2, true);
        RecordingUploader uploader = new RecordingUploader();
        ChunkStreamer streamer = streamer(world, ChunkJobs.inline(), uploader);
        settle(streamer, new Vector3f(8F, 30F, 8F));

        int loadDiameter = 2 * (RADIUS + 2) + 1;
        assertEquals(loadDiameter * loadDiameter, world.getColumns().size());
        assertTargetsReached(world, 0, 0);
        assertEquals(0, streamer.getReadyRuleViolations());
        assertTrue(uploader.meshes.size() > 10, "sections with surfaces were uploaded");

        // Only sections in view were meshed.
        for (TerrainSection section : uploader.meshes.keySet()) {
            assertTrue(section.getColumn().getPos().distance(0, 0) <= RADIUS, section.toString());
        }
    }

    @Test
    public void testMovingUnloadsBehindAndLoadsAhead() throws InterruptedException {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 2, true);
        RecordingUploader uploader = new RecordingUploader();
        ChunkStreamer streamer = streamer(world, ChunkJobs.inline(), uploader);
        settle(streamer, new Vector3f(8F, 30F, 8F));

        // Fly ten columns in +X, a column at a time, as a camera would.
        for (int step = 1; step <= 10; step++) {
            settle(streamer, new Vector3f(8F + step * SIZE, 30F, 8F));
        }
        assertTargetsReached(world, 10, 0);
        for (ChunkColumn column : world.getColumns()) {
            assertTrue(column.getPos().distance(10, 0) <= RADIUS + 3, "unloaded beyond the gap ring: " + column);
        }
        int maxDiameter = 2 * (RADIUS + 3) + 1;
        assertTrue(world.getColumns().size() <= maxDiameter * maxDiameter);
        for (TerrainSection section : uploader.meshes.keySet()) {
            assertTrue(section.getColumn().getPos().distance(10, 0) <= RADIUS + 1,
                    "meshes are released two rings out of view: " + section);
            assertSame(section.getColumn(), world.getColumn(section.getColumn().getPos()), "a stale section");
        }
        assertTrue(uploader.releases > 0);
        assertEquals(0, streamer.getReadyRuleViolations());

        // Back and forth across a column boundary doesn't unload anything.
        int columns = world.getColumns().size();
        settle(streamer, new Vector3f(8F + 9 * SIZE, 30F, 8F));
        settle(streamer, new Vector3f(8F + 10 * SIZE, 30F, 8F));
        assertEquals(columns, world.getColumns().size());
    }

    @Test
    public void testEditsAreRebuiltAndVersionsSettle() throws InterruptedException {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 6, true);
        RecordingUploader uploader = new RecordingUploader();
        ChunkStreamer streamer = streamer(world, ChunkJobs.inline(), uploader);
        Vector3f camera = new Vector3f(8F, 30F, 8F);
        settle(streamer, camera);

        // Carve a hole across the border between two sections in view.
        int uploadsBefore = uploader.uploads;
        for (int x = 13; x <= 18; x++) {
            for (int y = 14; y <= 18; y++) {
                world.setDensity(x, y, 8, -2F);
                world.markDirtyAround(x, y, 8);
            }
        }
        TerrainSection left = world.getSectionAtGrid(15, 16, 8);
        TerrainSection right = world.getSectionAtGrid(16, 16, 8);
        assertTrue(left.isDirty() && right.isDirty() && left.isUrgent());
        settle(streamer, camera);

        assertFalse(left.isDirty());
        assertFalse(right.isDirty());
        assertTrue(uploader.uploads > uploadsBefore);
        MarchingCubesMeshBuilder mesher = new MarchingCubesMeshBuilder(NormalMode.GRADIENT);
        for (TerrainSection section : new TerrainSection[] {left, right}) {
            SectionMeshData expected = mesher.build(world, section);
            assertArrayEquals(expected.positions(), uploader.meshes.get(section).positions(),
                    "the drawn mesh matches the edited data");
            assertArrayEquals(expected.lights(), uploader.meshes.get(section).lights(), "and its light");
        }
    }

    @Test
    public void testWorkersBuildTheSameWorldAndShutDown() throws InterruptedException {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 13, true);
        RecordingUploader uploader = new RecordingUploader();
        ChunkJobs jobs = ChunkJobs.withThreads(4);
        ChunkStreamer streamer = streamer(world, jobs, uploader);
        Vector3f camera = new Vector3f(8F, 30F, 8F);
        settle(streamer, camera);
        settle(streamer, new Vector3f(8F + 3 * SIZE, 30F, -8F));
        assertTargetsReached(world, 3, -1);
        assertEquals(0, streamer.getReadyRuleViolations());

        // Every drawn mesh is what a direct build of the final data gives.
        MarchingCubesMeshBuilder mesher = new MarchingCubesMeshBuilder(NormalMode.GRADIENT);
        int checked = 0;
        for (ChunkColumn column : world.getColumns()) {
            if (column.getState() != ColumnState.READY || column.getPos().distance(3, -1) > RADIUS) {
                continue;
            }
            for (TerrainSection section : column.getSections()) {
                SectionMeshData expected = mesher.build(world, section);
                SectionMeshData drawn = uploader.meshes.get(section);
                if (expected.isEmpty()) {
                    assertNull(drawn, section.toString());
                } else {
                    assertNotNull(drawn, section.toString());
                    assertArrayEquals(expected.positions(), drawn.positions(), section.toString());
                    assertArrayEquals(expected.lights(), drawn.lights(), section.toString());
                    checked++;
                }
            }
        }
        assertTrue(checked > 10);

        // The same world, built on this thread, has the same data.
        MarchingCubeWorld reference = TestWorlds.world(SIZE, 2, 13, true);
        reference.loadArea(3, -1, RADIUS + 1);
        for (int x = 3 - RADIUS; x <= 3 + RADIUS; x++) {
            for (int z = -1 - RADIUS; z <= -1 + RADIUS; z++) {
                for (int s = 0; s < 2; s++) {
                    assertTrue(reference.getSection(x, s, z).getData().contentEquals(
                            world.getSection(x, s, z).getData()), "column " + x + "," + z + " section " + s);
                }
            }
        }

        streamer.shutdown();
        assertTrue(world.getColumns().isEmpty());
        assertTrue(uploader.meshes.isEmpty());
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            assertFalse(thread.isAlive() && thread.getName().startsWith(ChunkJobs.THREAD_PREFIX),
                    "worker still alive: " + thread.getName());
        }
    }
}
