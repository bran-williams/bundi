package com.branwilliams.cubes.world;

import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.terrain.TerrainGenerator;
import com.branwilliams.cubes.water.WaterMeshData;
import com.branwilliams.cubes.water.WaterMesher;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.water.WorldWaterAccess;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The shape of the water mesh: levels, shorelines on the smooth terrain, thin sheets, streams and separate pools.
 */
public class WaterMeshShapeTest {

    private static final int SIZE = 16;

    private static MarchingCubeWorld world(TerrainGenerator generator, int seaLevel) {
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(SIZE), 1F, 0F), generator);
        world.getColumnGenerator().setSeaLevel(seaLevel);
        world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
        world.loadArea(0, 0, 1);
        return world;
    }

    /** Ground rising 0.3 cells per cell along x: a gentle beach. The surface is at y = 8 + 0.3x. */
    private static float beach(float x) {
        return 8F + 0.3F * x;
    }

    private static NoiseTerrainGenerator beachGenerator() {
        return new NoiseTerrainGenerator((x, y, z, iso) -> (beach(x) - y) * 0.5F, 0F,
                new LayeredMaterialRule().layer(1, 2).bottom(2));
    }

    private static NoiseTerrainGenerator flatGenerator() {
        return new NoiseTerrainGenerator((x, y, z, iso) -> (9.5F - y) * 0.5F, 0F,
                new LayeredMaterialRule().layer(1, 2).bottom(2));
    }

    private static WaterMeshData mesh(MarchingCubeWorld world, int sx, int sy, int sz) {
        return new WaterMesher().build(SectionField.capture(world, world.getSection(sx, sy, sz)));
    }

    @Test
    public void testTheWaterlineLiesOnAGentleBeach() {
        // Sea level 14: the top layer (y = 13) is full, so the level is 13.5; the shore is near x = 18.3.
        MarchingCubeWorld world = world(beachGenerator(), 14);
        WaterMeshData mesh = mesh(world, 1, 0, 0);
        assertFalse(mesh.isEmpty());
        float level = 13.5F;
        float shoreX = -Float.MAX_VALUE;
        for (int v = 0; v < mesh.vertexCount(); v++) {
            float x = mesh.positions()[v * 3] + SIZE, y = mesh.positions()[v * 3 + 1];
            assertTrue(y <= level + 0.01F, "nothing rises above the level: " + y + " at x " + x);
            boolean top = mesh.normals()[v * 3 + 1] > 0.9F && Math.abs(y - level) < 0.01F;
            if (top) {
                shoreX = Math.max(shoreX, x);
            } else {
                // Everything that isn't the surface is hidden in the ground: no shelves or walls in the open.
                assertTrue(y <= beach(x) + 0.25F, "a hidden face at x " + x + ", y " + y + " (ground "
                        + beach(x) + ")");
            }
        }
        // The top surface ends on a grid edge, so the last level vertex can stop short of where the ground rises
        // through the level (x = 18.33), by up to a cell's worth of the slope.
        float rise = beach(shoreX) - level;
        assertTrue(rise >= -0.15F && rise <= 0.3F, "the waterline meets the ground: at x " + shoreX
                + " the ground is " + rise + " above the level");
    }

    @Test
    public void testAThinSheetSitsOnItsSlope() {
        MarchingCubeWorld world = world(beachGenerator(), ColumnGenerator.NO_SEA);
        // A third of a cell of water on the ground at x = 20 (the ground is at 14; the open point above it is y = 14).
        for (int z = 4; z < 10; z++) {
            for (int x = 19; x <= 21; x++) {
                int y = (int) Math.ceil(beach(x));
                world.setWater(x, y, z, WATER_FULL / 3);
            }
        }
        WaterMeshData mesh = mesh(world, 1, 0, 0);
        assertFalse(mesh.isEmpty(), "a third of a cell is drawn");
        boolean visible = false;
        for (int v = 0; v < mesh.vertexCount(); v++) {
            float x = mesh.positions()[v * 3] + SIZE, y = mesh.positions()[v * 3 + 1];
            float above = y - beach(x);
            assertTrue(above <= 0.6F, "the sheet hugs the ground: " + above + " above it at x " + x);
            visible |= above > 0.05F;
        }
        assertTrue(visible, "and shows above it");
    }

    /** The widest a mesh gets around a vertical line, between two heights. */
    private static float width(WaterMeshData mesh, float cx, float cz, float minY, float maxY) {
        float widest = 0F;
        for (int v = 0; v < mesh.vertexCount(); v++) {
            float x = mesh.positions()[v * 3], y = mesh.positions()[v * 3 + 1], z = mesh.positions()[v * 3 + 2];
            if (y >= minY && y <= maxY) {
                widest = Math.max(widest, (float) Math.hypot(x - cx, z - cz));
            }
        }
        return widest;
    }

    private static MarchingCubeWorld stream(int amount, int seaLevel) {
        MarchingCubeWorld world = world(flatGenerator(), seaLevel);
        for (int y = 12; y <= 22; y++) {
            world.setWater(8, y, 8, amount);
        }
        return world;
    }

    @Test
    public void testStreamsWidenWithTheirWaterAndTricklesStillShow() {
        float trickle = width(mesh(stream(WATER_FULL / 64, ColumnGenerator.NO_SEA), 0, 0, 0), 8, 8, 14, 15);
        float thin = width(mesh(stream(WATER_FULL / 8, ColumnGenerator.NO_SEA), 0, 0, 0), 8, 8, 14, 15);
        float thick = width(mesh(stream(WATER_FULL * 3 / 8, ColumnGenerator.NO_SEA), 0, 0, 0), 8, 8, 14, 15);
        assertTrue(trickle > 0.05F, "a trickle is drawn: " + trickle);
        assertTrue(trickle < thin && thin < thick, "wider with more water: " + trickle + ", " + thin + ", "
                + thick);
        assertTrue(thick < 0.5F, "a stream under half a cell per point stays inside its column: " + thick);
    }

    @Test
    public void testAStreamMeetsThePoolBelow() {
        // The sea's surface is at 11.5; a stream falls into it from y = 22.
        WaterMeshData mesh = mesh(stream(WATER_FULL / 5, 12), 0, 0, 0);
        for (int y = 12; y <= 15; y++) {
            assertTrue(width(mesh, 8, 8, y - 0.5F, y + 0.5F) > 0.05F, "the stream is drawn around y = " + y);
        }
        // Between the surface and the first stream point, the mesh is continuous: no band without vertices.
        assertTrue(width(mesh, 8, 8, 11.4F, 12.1F) > 0.05F, "it joins the surface");
    }

    @Test
    public void testFilmsAreNotDrawn() {
        MarchingCubeWorld world = world(flatGenerator(), ColumnGenerator.NO_SEA);
        for (int x = 2; x < 12; x++) {
            for (int z = 2; z < 12; z++) {
                world.setWater(x, 10, z, WATER_FULL / 40);
            }
        }
        assertTrue(mesh(world, 0, 0, 0).isEmpty(), "a film of 1/40 cell draws nothing");
    }

    @Test
    public void testACavePoolUnderTheSeaKeepsItsOwnLevel() {
        MarchingCubeWorld world = world(flatGenerator(), 14);
        // A sealed cave under the sea floor (y 3-6), half filled: two full layers and a half one, level 5.0.
        for (int x = 4; x <= 9; x++) {
            for (int z = 4; z <= 9; z++) {
                for (int y = 3; y <= 6; y++) {
                    world.setDensity(x, y, z, -1F);
                }
                world.setWater(x, 3, z, WATER_FULL);
                world.setWater(x, 4, z, WATER_FULL);
                world.setWater(x, 5, z, WATER_FULL / 2);
            }
        }
        WaterMeshData mesh = mesh(world, 0, 0, 0);
        boolean cave = false, sea = false;
        for (int v = 0; v < mesh.vertexCount(); v++) {
            if (mesh.normals()[v * 3 + 1] < 0.9F) {
                continue;
            }
            float y = mesh.positions()[v * 3 + 1];
            cave |= Math.abs(y - 5F) < 0.01F;
            sea |= Math.abs(y - 13.5F) < 0.01F;
            assertTrue(Math.abs(y - 5F) < 0.01F || Math.abs(y - 13.5F) < 0.01F || y < 10F,
                    "level surfaces only at 5 and 13.5: " + y);
        }
        assertTrue(cave && sea, "both surfaces: cave " + cave + ", sea " + sea);
    }
}
