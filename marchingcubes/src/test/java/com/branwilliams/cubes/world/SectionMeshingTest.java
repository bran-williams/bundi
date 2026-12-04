package com.branwilliams.cubes.world;

import com.branwilliams.cubes.builder.MarchingCubesMeshBuilder;
import com.branwilliams.cubes.builder.SectionMeshData;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Generation is deterministic across threads, snapshots reproduce the world exactly, and meshes of neighboring
 * sections meet without cracks.
 */
public class SectionMeshingTest {

    private static final int SIZE = 16;

    @Test
    public void testGenerationOnManyThreadsMatchesSerial() throws Exception {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 21, true);
        ColumnGenerator generator = world.getColumnGenerator();
        LightingRules rules = world.getLightingRules();
        ColumnPos pos = new ColumnPos(-3, 5);
        ColumnGenerator.GeneratedColumn serial = generator.generate(pos, rules, 0F);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<ColumnGenerator.GeneratedColumn>> jobs = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                jobs.add(() -> generator.generate(pos, rules, 0F));
            }
            for (Future<ColumnGenerator.GeneratedColumn> future : pool.invokeAll(jobs)) {
                ColumnGenerator.GeneratedColumn parallel = future.get();
                assertArrayEquals(serial.heightmap(), parallel.heightmap());
                for (int s = 0; s < serial.sections().length; s++) {
                    assertTrue(serial.sections()[s].contentEquals(parallel.sections()[s]), "section " + s);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void testSnapshotsMeshExactlyLikeTheLiveWorld() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 4, true);
        world.loadArea(0, 0, 1);
        MarchingCubesMeshBuilder mesher = new MarchingCubesMeshBuilder(NormalMode.GRADIENT);

        int triangles = 0;
        for (TerrainSection section : world.getColumn(0, 0).getSections()) {
            SectionMeshData snapshot = mesher.build(world, section);
            int ox = section.getOriginX(), oy = section.getOriginY(), oz = section.getOriginZ();
            MeshData live = MarchingCubesPolygonizer.polygonize(
                    (x, y, z) -> world.getDensity(ox + x, oy + y, oz + z),
                    (x, y, z) -> world.getSolidMaterial(ox + x, oy + y, oz + z),
                    // Snapshots treat points without data (below the world) as dark air.
                    (x, y, z) -> Math.max(0, world.getLight(ox + x, oy + y, oz + z)),
                    0, section.getSectionY() == 0 ? -1 : 0, 0, SIZE, SIZE, SIZE, 1F, world.getIsoLevel(),
                    NormalMode.GRADIENT, false, null);
            assertArrayEquals(live.copyPositions(), snapshot.positions(), "section " + section);
            assertArrayEquals(live.copyNormals(), snapshot.normals());
            assertArrayEquals(live.copyMaterialIds(), snapshot.materialIds());
            assertArrayEquals(live.copyLights(), snapshot.lights());
            assertArrayEquals(live.copyIndices(), snapshot.indices());
            triangles += snapshot.triangleCount();
        }
        assertTrue(triangles > 100, "the column has a surface");
    }

    @Test
    public void testNeighboringSectionsMeetWithoutCracks() {
        MarchingCubeWorld world = TestWorlds.world(SIZE, 2, 8, true);
        world.loadArea(0, 0, 1);
        MarchingCubesMeshBuilder mesher = new MarchingCubesMeshBuilder(NormalMode.GRADIENT);

        int shared = 0;
        // Across X, across Z and across Y (between the two sections of a column).
        shared += compareBorder(mesher.build(world, world.getSection(0, 0, 0)),
                mesher.build(world, world.getSection(1, 0, 0)), 0);
        shared += compareBorder(mesher.build(world, world.getSection(0, 1, 0)),
                mesher.build(world, world.getSection(0, 1, 1)), 2);
        shared += compareBorder(mesher.build(world, world.getSection(-1, 0, -1)),
                mesher.build(world, world.getSection(-1, 1, -1)), 1);
        assertTrue(shared > 10, "the surface crosses the borders: " + shared + " shared vertices");
    }

    /**
     * Every vertex one section puts on its far face must also be a vertex of the next section's near face, at the
     * same place, with the same normal and light.
     *
     * @return The number of vertices on the border.
     * */
    private static int compareBorder(SectionMeshData low, SectionMeshData high, int axis) {
        Map<String, float[]> lowBorder = border(low, axis, SIZE);
        Map<String, float[]> highBorder = border(high, axis, 0);
        assertEquals(lowBorder.keySet(), highBorder.keySet(), "vertices on the shared face");
        for (Map.Entry<String, float[]> entry : lowBorder.entrySet()) {
            assertArrayEquals(entry.getValue(), highBorder.get(entry.getKey()), 1e-6F, "at " + entry.getKey());
        }
        return lowBorder.size();
    }

    /**
     * @return The vertices on the plane where the axis coordinate is the given value, keyed by their other two
     * coordinates, mapped to their normal and light.
     * */
    private static Map<String, float[]> border(SectionMeshData mesh, int axis, float plane) {
        Map<String, float[]> vertices = new HashMap<>();
        for (int v = 0; v < mesh.vertexCount(); v++) {
            if (mesh.positions()[v * 3 + axis] != plane) {
                continue;
            }
            StringBuilder key = new StringBuilder();
            for (int a = 0; a < 3; a++) {
                if (a != axis) {
                    key.append(mesh.positions()[v * 3 + a]).append(',');
                }
            }
            float[] attributes = new float[7];
            System.arraycopy(mesh.normals(), v * 3, attributes, 0, 3);
            System.arraycopy(mesh.lights(), v * 4, attributes, 3, 4);
            vertices.put(key.toString(), attributes);
        }
        return vertices;
    }
}
