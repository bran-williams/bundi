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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Water flowing over shapes, drawn: down slopes from gentle to nearly vertical, over a ball, and off an overhang.
 * The water is drawn on top of the surface it runs over, all the way along its path, and where it falls free it is
 * drawn all the way down, joined to the water feeding it.
 */
public class WaterFlowShapesTest {

    /**
     * A vertex of a water mesh, in world coordinates: thin water (a sheet or a fall) or not, a fall in the open (a
     * ribbon) or not, and the white water where falling water lands ({@code impact}, 0 to 1).
     * */
    record Vertex(float x, float y, float z, float nx, float ny, float nz, float fallen, float coverage,
                  boolean sheet, boolean ribbon, float impact) {

        /** True for sheets and falls (thin water drawn on or beside the terrain, or in the air). */
        boolean thin() {
            return sheet;
        }

        /** True for a vertex of a fall in the open or a sheet on a wall: its normal is horizontal. */
        boolean upright() {
            return sheet && Math.abs(ny) < 0.05F;
        }
    }

    private static MarchingCubeWorld world(TerrainGenerator generator) {
        MarchingCubeWorld world = new MarchingCubeWorld(new WorldProperties(2, new Vector3i(16), 1F, 0F), generator);
        world.setWater(new WaterSimulation(new WorldWaterAccess(world)));
        world.loadArea(0, 0, 1);
        return world;
    }

    private static NoiseTerrainGenerator generator(Shape shape) {
        return new NoiseTerrainGenerator((x, y, z, iso) -> shape.solid(x, y, z) * 0.5F, 0F,
                new LayeredMaterialRule().layer(1, 2).bottom(2));
    }

    /** Positive inside the ground, roughly a distance in cells. */
    interface Shape {
        float solid(float x, float y, float z);
    }

    /** Meshes every loaded section and returns the vertices in world coordinates. */
    static List<Vertex> mesh(MarchingCubeWorld world) {
        List<Vertex> out = new ArrayList<>();
        for (int sy = 0; sy <= 1; sy++) {
            out.addAll(mesh(world, sy));
        }
        return out;
    }

    /** Meshes the loaded sections at one height (section y) and returns the vertices in world coordinates. */
    static List<Vertex> mesh(MarchingCubeWorld world, int sy) {
        List<Vertex> out = new ArrayList<>();
        WaterMesher mesher = new WaterMesher();
        for (int sx = -1; sx <= 1; sx++) {
            for (int sz = -1; sz <= 1; sz++) {
                TerrainSection section = world.getSection(sx, sy, sz);
                if (section == null) {
                    continue;
                }
                WaterMeshData mesh = mesher.build(SectionField.capture(world, section));
                for (int v = 0; v < mesh.vertexCount(); v++) {
                    out.add(new Vertex(mesh.positions()[v * 3] + sx * 16, mesh.positions()[v * 3 + 1] + sy * 16,
                            mesh.positions()[v * 3 + 2] + sz * 16, mesh.normals()[v * 3],
                            mesh.normals()[v * 3 + 1], mesh.normals()[v * 3 + 2], mesh.streams()[v * 4],
                            mesh.streams()[v * 4 + 2], mesh.streams()[v * 4 + 3] > 0.5F,
                            mesh.streams()[v * 4 + 3] > 1.5F, mesh.flows()[v * 4 + 3]));
                }
            }
        }
        return out;
    }

    /**
     * Asserts that upright geometry (falls are built a cell high at a time, from vertex rows on the half cells) spans
     * the heights from low to high with no gap: its vertex rows are never more than two cells apart (a fall's last
     * cell reaches a cell further down), and it reaches both ends.
     * */
    private static void assertContinuous(List<Vertex> upright, float low, float high, String what) {
        float[] rows = new float[upright.size()];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = upright.get(i).y();
        }
        java.util.Arrays.sort(rows);
        assertTrue(rows.length > 0 && rows[0] <= low && rows[rows.length - 1] >= high, what + " reaches from "
                + low + " to " + high + ": it spans " + (rows.length == 0 ? "nothing" : rows[0] + " to "
                + rows[rows.length - 1]));
        for (int i = 1; i < rows.length; i++) {
            // (The last cell of a fall reaches on down to the ground or pool below it, up to a few cells.)
            float allowed = rows[i - 1] == rows[0] ? 1F + FallRibbonsAccess.MAX_REACH : 2.01F;
            if (rows[i] > low && rows[i - 1] < high) {
                assertTrue(rows[i] - rows[i - 1] <= allowed, what + " has a gap from " + rows[i - 1] + " to "
                        + rows[i]);
            }
        }
    }

    // --- Slopes

    /** The floor at the bottom of the slopes. */
    private static final float FLOOR = 4F;

    @ParameterizedTest(name = "{0} degrees")
    @ValueSource(ints = {15, 30, 45, 60, 75})
    public void testATrickleDownASlopeIsDrawnOnItAllTheWay(int degrees) {
        float g = (float) Math.tan(Math.toRadians(degrees));
        float cos = (float) Math.cos(Math.toRadians(degrees));
        MarchingCubeWorld world = world(generator((x, y, z) -> Math.max(FLOOR, 28F - g * x) - y));
        for (int tick = 0; tick < 200; tick++) {
            world.getWater().pour(1, 28, 8, WATER_FULL / 4);
            world.getWater().tick();
        }
        // Where the slope meets the floor (or the loaded area ends), and the heights the water runs down between.
        float corner = Math.min(30F, (28F - FLOOR) / g);
        float bottom = Math.max(FLOOR, 28F - g * corner);
        List<Vertex> vertices = mesh(world);

        // On the slope: off the ground along its normal by the sheet's lift and depth (or a fall's standoff). Not
        // where it is poured, from a little above the slope at x = 1: that water falls onto the slope.
        for (Vertex v : vertices) {
            if (!v.thin() || v.coverage() < 0.05F || v.x() < 3F || v.x() > corner - 1F || v.y() > 27F) {
                continue;
            }
            float off = (v.y() - (28F - g * v.x())) * cos;
            assertTrue(off > -0.05F && off < 0.75F, degrees + " degrees: the water lies on the slope, but is " + off
                    + " off it at " + v);
        }

        // Along the trickle's middle, at every height from just below where it is poured to the floor: water is
        // drawn, and it isn't banded (gaps where a cell's water doesn't reach the next).
        int thin = 0, total = 0;
        // (The trickle's middle is at x >= 1.5: on steep slopes the highest heights there are a little lower.)
        int highest = (int) Math.min(26F, 28F - 1.5F * g - 0.5F);
        for (int height = (int) Math.ceil(bottom + 1.5F); height < highest; height++) {
            final int from = height;
            // (Sheets on the slope: not a stream falling in the open, whose start fades in by design.)
            List<Vertex> band = vertices.stream().filter(v -> v.thin() && !v.upright()
                    && Math.abs(v.z() - 8F) < 0.6F && v.y() >= from && v.y() < from + 1 && v.x() >= 1.5F).toList();
            assertTrue(band.stream().anyMatch(v -> v.coverage() >= 0.5F), degrees
                    + " degrees: the running water is drawn at height " + from);
            thin += (int) band.stream().filter(v -> v.coverage() < 0.5F).count();
            total += band.size();
        }
        assertTrue(thin <= total / 8, degrees + " degrees: " + thin + " of " + total
                + " vertices along the middle are faded: the sheet is banded");

        // And the water reaches the bottom of the slope.
        int below = 0;
        for (int x = (int) corner - 2; x < 32; x++) {
            for (int y = 0; y < (int) bottom + 3; y++) {
                below += Math.max(0, world.getWater(x, y, 8));
            }
        }
        assertTrue(below > WATER_FULL, degrees + " degrees: the water reaches the bottom of the slope");
    }

    // --- A ball

    private static final float BALL_X = 8F, BALL_Y = 18F, BALL_Z = 8F, BALL_R = 5F;

    /** A ball on a thin pillar, over flat ground at {@link #FLOOR}. */
    private static float ball(float x, float y, float z) {
        float dx = x - BALL_X, dy = y - BALL_Y, dz = z - BALL_Z;
        float flat = (float) Math.sqrt(dx * dx + dz * dz);
        float ball = BALL_R - (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float pillar = y < BALL_Y ? 1.3F - flat : -10F;
        return Math.max(FLOOR - y, Math.max(ball, pillar));
    }

    private static MarchingCubeWorld pouredOnABall() {
        MarchingCubeWorld world = world(generator(WaterFlowShapesTest::ball));
        for (int tick = 0; tick < 200; tick++) {
            world.getWater().pour((int) BALL_X + 1, (int) (BALL_Y + BALL_R) + 2, (int) BALL_Z, WATER_FULL / 3);
            world.getWater().tick();
        }
        return world;
    }

    private static float fromCenter(Vertex v) {
        float dx = v.x() - BALL_X, dy = v.y() - BALL_Y, dz = v.z() - BALL_Z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Test
    public void testWaterPouredOnABallIsDrawnOverItAndFallsOffItsSides() {
        List<Vertex> vertices = mesh(pouredOnABall());
        // Over the upper half: on the ball, never inside it, and all the way from the top to its widest.
        // (Not the stream poured onto it, which reaches down into the ball where it lands, out of sight.)
        List<Vertex> over = vertices.stream().filter(v -> v.thin() && !v.upright() && v.coverage() >= 0.05F
                && v.y() > BALL_Y && fromCenter(v) < BALL_R + 1.2F).toList();
        for (Vertex v : over) {
            assertTrue(fromCenter(v) > BALL_R - 0.15F && fromCenter(v) < BALL_R + 0.9F,
                    "the water lies on the ball: " + (fromCenter(v) - BALL_R) + " off its surface at " + v);
        }
        // Water is drawn at every height of the upper half, as a sheet (or, at the top where it lands, a pool).
        for (int height = (int) BALL_Y; height < (int) (BALL_Y + BALL_R); height++) {
            final int from = height;
            assertTrue(vertices.stream().anyMatch(v -> v.y() >= from && v.y() < from + 1
                            && fromCenter(v) < BALL_R + 1.2F && (!v.thin() || v.coverage() >= 0.5F)),
                    "the water is drawn on the ball at height " + from);
        }
        // Below its widest, the water falls free: drawn all the way down to the ground, outside the ball.
        List<Vertex> falls = vertices.stream().filter(v -> v.upright() && v.y() < BALL_Y
                && Math.hypot(v.x() - BALL_X, v.z() - BALL_Z) > 2F).toList();
        // (Just below its widest, the water still runs on the ball's underside, as a sheet.)
        assertContinuous(falls, FLOOR + 1.5F, BALL_Y - 2.5F, "the water falling off the ball");
        // And the fall starts in the water on the ball: its top is close to water drawn on the ball's surface.
        Vertex top = falls.stream().max((a, b) -> Float.compare(a.y(), b.y())).orElseThrow();
        double nearest = over.stream().mapToDouble(v -> Math.sqrt((v.x() - top.x()) * (v.x() - top.x())
                + (v.y() - top.y()) * (v.y() - top.y()) + (v.z() - top.z()) * (v.z() - top.z())))
                .min().orElse(Double.MAX_VALUE);
        // The water on the lower half of the ball counts too (its widest is at BALL_Y).
        double nearestBelow = vertices.stream().filter(v -> v.thin() && !v.upright()
                        && fromCenter(v) < BALL_R + 1.2F)
                .mapToDouble(v -> Math.sqrt((v.x() - top.x()) * (v.x() - top.x()) + (v.y() - top.y())
                        * (v.y() - top.y()) + (v.z() - top.z()) * (v.z() - top.z()))).min().orElse(Double.MAX_VALUE);
        assertTrue(Math.min(nearest, nearestBelow) < 1.6, "the fall starts in the water on the ball: its top " + top
                + " is " + Math.min(nearest, nearestBelow) + " from it");
        // Where it comes over the ball's shoulder, the fall hugs it rather than standing off it in a ring.
        // (Not the stream poured onto its top.)
        List<Vertex> shoulder = vertices.stream().filter(v -> v.ribbon() && v.coverage() > 0F
                && v.y() > BALL_Y - 0.5F && Math.hypot(v.x() - BALL_X, v.z() - BALL_Z) > 3F).toList();
        assertFalse(shoulder.isEmpty(), "the fall starts over the ball's shoulder");
        for (Vertex v : shoulder) {
            assertTrue(fromCenter(v) < BALL_R + 0.75F, "the fall hugs the ball's shoulder, but is "
                    + (fromCenter(v) - BALL_R) + " off it at " + v);
        }
    }

    @Test
    public void testWaterRunsOffABallOncePouringStops() {
        MarchingCubeWorld world = pouredOnABall();
        WaterSimulation water = world.getWater();
        water.runUntilSettled(20_000);
        assertTrue(water.isSettled());
        int onTop = 0;
        for (int x = (int) (BALL_X - BALL_R - 2); x <= BALL_X + BALL_R + 2; x++) {
            for (int z = (int) (BALL_Z - BALL_R - 2); z <= BALL_Z + BALL_R + 2; z++) {
                for (int y = (int) BALL_Y; y < 32; y++) {
                    onTop += Math.max(0, world.getWater(x, y, z));
                }
            }
        }
        assertTrue(onTop < WATER_FULL / 4, "the upper half of the ball drains: " + onTop / (float) WATER_FULL
                + " cells are left on it");
    }

    // --- An overhang

    /** Ground at {@link #FLOOR}, a cliff (x < 6) up to y = 20, and a shelf at its top reaching out to x = 11.5. */
    private static float overhang(float x, float y, float z) {
        float cliff = Math.min(6F - x, 20F - y);
        float shelf = Math.min(Math.min(11.5F - x, 20.5F - y), y - 17.5F);
        return Math.max(FLOOR - y, Math.max(cliff, shelf));
    }

    @Test
    public void testWaterFallingOffAnOverhangIsDrawnAllTheWayDownWithoutCaps() {
        MarchingCubeWorld world = world(generator(WaterFlowShapesTest::overhang));
        for (int tick = 0; tick < 200; tick++) {
            world.getWater().pour(9, 21, 8, WATER_FULL / 3);
            world.getWater().tick();
        }
        List<Vertex> vertices = mesh(world);
        // The fall, beyond the shelf's edge and clear of the cliff.
        List<Vertex> fall = vertices.stream().filter(v -> v.upright() && v.x() > 11F && v.x() < 14F
                && Math.abs(v.z() - 8F) < 3F).toList();
        assertContinuous(fall, FLOOR + 1.5F, 17F, "the fall");
        // Its top rises up the shelf's edge (17.5 to 20.5), to the water running over the shelf's top to its edge;
        // its bottom reaches into what it lands in.
        float top = (float) fall.stream().mapToDouble(Vertex::y).max().orElseThrow();
        float lowest = (float) fall.stream().mapToDouble(Vertex::y).min().orElseThrow();
        assertTrue(top > 18.9F, "the fall starts up the shelf's edge: its top is at " + top);
        assertTrue(vertices.stream().anyMatch(v -> v.x() > 10.5F && v.x() < 12F && v.y() > 20.4F
                        && Math.abs(v.z() - 8F) < 2F && (!v.thin() || v.coverage() >= 0.5F)),
                "water is drawn over the shelf's top out to its edge");
        assertTrue(lowest < FLOOR + 1F, "the fall reaches what it lands in: its bottom is at " + lowest);
        // Nothing falling in the open is drawn with a flat top or bottom (a cap): falls are upright throughout.
        assertTrue(vertices.stream().noneMatch(v -> v.thin() && v.x() > 11.8F && v.x() < 14F && v.y() > 6F
                        && v.y() < 17F && Math.abs(v.ny()) > 0.5F),
                "no flat caps on the fall");
    }

    // --- A cliff that cuts back under its lip, over a pool

    /** The pool's floor under an undercut cliff, and the water it is filled to. */
    private static final float BASIN = 4F, POOL_TOP = 7F;

    /** The lake's channel floor on the plateau, and the plateau's top. */
    private static final float CHANNEL = 25F, PLATEAU = 26F;

    /**
     * Distance along and across an undercut cliff turned by an angle about (8, 8): u runs out from the cliff, v along
     * it.
     * */
    private static float[] cliffFrame(float x, float z, float degrees) {
        double a = Math.toRadians(degrees);
        float dx = x - 8F, dz = z - 8F;
        return new float[]{(float) (dx * Math.cos(a) + dz * Math.sin(a)), (float) (-dx * Math.sin(a) + dz * Math.cos(a))};
    }

    /** The cliff's face (u) at a height: at the lip (u = -1, y = 26) and cutting back 0.45 for every cell down. */
    private static float face(float y) {
        return -1F - Math.max(0F, PLATEAU - y) * 0.45F;
    }

    /**
     * A plateau ending at a cliff that cuts back under its lip (an undercut, like the cliff in a natural waterfall),
     * a channel along its middle leading to the lip, and a basin under it, walled in.
     * */
    private static Shape undercut(float degrees) {
        return (x, y, z) -> {
            float[] uv = cliffFrame(x, z, degrees);
            float u = uv[0], v = uv[1];
            float top = Math.abs(v) < 2.5F ? CHANNEL : PLATEAU;
            float plateau = Math.min(top - y, face(y) - u);
            float walls = Math.min(30F - y, Math.max(Math.abs(v) - 6F, Math.max(u - 10F, -12F - u)));
            return Math.max(BASIN - y, Math.max(plateau, walls));
        };
    }

    /** The undercut world, its basin filled to {@link #POOL_TOP} and water pouring along the channel to the lip. */
    static MarchingCubeWorld pouredOverAnUndercut(float degrees) {
        MarchingCubeWorld world = world(generator(undercut(degrees)));
        for (int x = -8; x <= 24; x++) {
            for (int z = -8; z <= 24; z++) {
                for (int y = (int) BASIN + 1; y <= POOL_TOP; y++) {
                    if (world.isWaterOpen(x, y, z) && cliffFrame(x, z, degrees)[0] > face(y)) {
                        world.getWater().pour(x, y, z, WATER_FULL);
                    }
                }
            }
        }
        double a = Math.toRadians(degrees);
        int px = Math.round(8F + (float) (-9 * Math.cos(a))), pz = Math.round(8F + (float) (-9 * Math.sin(a)));
        for (int tick = 0; tick < 240; tick++) {
            world.getWater().pour(px, (int) CHANNEL + 1, pz, WATER_FULL / 3);
            world.getWater().tick();
        }
        return world;
    }

    @ParameterizedTest(name = "cliff turned {0} degrees")
    @ValueSource(ints = {0, 45})
    public void testAFallOffAnUndercutIsOneCurtainFromTheLipIntoThePool(int degrees) {
        MarchingCubeWorld world = pouredOverAnUndercut(degrees);
        List<Vertex> vertices = mesh(world);
        // The pool's surface, away from the fall.
        float pool = (float) vertices.stream().filter(v -> !v.sheet() && v.ny() > 0.5F && u(v, degrees) > 4F
                && u(v, degrees) < 8F).mapToDouble(Vertex::y).average().orElseThrow(
                () -> new AssertionError("the pool is drawn"));
        // In front of the lip, down the middle: where the water falls.
        List<Vertex> fall = vertices.stream().filter(v -> v.ribbon() && Math.abs(along(v, degrees)) < 3F).toList();
        // One curtain all the way: drawn at every height from the lip down into the pool, as a fall in the open
        // (not a sheet on the face for a few cells, then a fall: the face cuts back, but the water at its top
        // touches the lip).
        assertContinuous(fall, pool + 0.5F, CHANNEL - 2F, degrees + " degrees: the fall");
        assertTrue(vertices.stream().noneMatch(v -> v.sheet() && !v.ribbon() && Math.abs(v.ny()) < 0.5F
                        && v.y() > pool + 1F && v.y() < CHANNEL - 2F && Math.abs(along(v, degrees)) < 3F
                        && u(v, degrees) > face(v.y()) - 0.5F),
                degrees + " degrees: no part of the fall is drawn as a sheet on the face");
        // Falling clear of the face as it cuts back, not following it in under the lip: below its top (which leans
        // back into the water feeding it), it hangs straight down through its points, at whole cells (but for the
        // tips of its ends, faded out, and the thin streams where it breaks up over the pool).
        for (Vertex v : fall) {
            if (v.y() < CHANNEL - 0.4F && v.y() > pool + 1F && v.coverage() > 0F) {
                assertTrue(Math.abs(v.x() - Math.round(v.x())) < 0.01F && Math.abs(v.z() - Math.round(v.z())) < 0.01F,
                        degrees + " degrees: the fall hangs straight down, clear of the face, but is pulled to "
                                + v);
            }
        }
        // The pool's surface under the fall is no higher than around it (no bump of the water landing on it: the
        // pool is still filling, so it is higher near the fall than far from it), and white there.
        List<Vertex> under = vertices.stream().filter(v -> !v.sheet() && v.ny() > 0.5F
                && Math.abs(u(v, degrees)) < 1.5F && Math.abs(along(v, degrees)) < 3F).toList();
        assertFalse(under.isEmpty(), degrees + " degrees: the pool is drawn under the fall");
        float around = (float) vertices.stream().filter(v -> !v.sheet() && v.ny() > 0.5F && u(v, degrees) > 2F
                && u(v, degrees) < 3.5F && Math.abs(along(v, degrees)) < 3F).mapToDouble(Vertex::y).average()
                .orElseThrow();
        // Into the pool: reaching a little under its surface there (the water piles up a little where it lands).
        float lowest = (float) fall.stream().mapToDouble(Vertex::y).min().orElseThrow();
        float surface = (float) under.stream().mapToDouble(Vertex::y).max().orElseThrow();
        assertTrue(lowest < surface && lowest > pool - 0.8F, degrees + " degrees: the fall's bottom (" + lowest
                + ") is just under the pool's surface (" + surface + " there, " + pool + " away from it)");
        for (Vertex v : under) {
            assertTrue(v.y() < around + 0.25F, degrees + " degrees: the pool's surface under the fall is at "
                    + v.y() + ", above the pool around it at " + around);
        }
        assertTrue(under.stream().anyMatch(v -> v.impact() > 0.5F), degrees
                + " degrees: white water where the fall lands");
    }

    @Test
    public void testAFallAcrossASectionBorderIsDrawnOnceThere() {
        // The fall crosses y = 16, between sections 0 and 1. Each section draws its own part of it: the upper one
        // down to the border, the lower one up to it, without both drawing the cells around it.
        MarchingCubeWorld world = pouredOverAnUndercut(0F);
        float border = 15.5F;
        List<Vertex> upper = mesh(world, 1).stream().filter(v -> v.ribbon() && Math.abs(v.z() - 8F) < 3F).toList();
        List<Vertex> lower = mesh(world, 0).stream().filter(v -> v.ribbon() && Math.abs(v.z() - 8F) < 3F).toList();
        assertFalse(upper.isEmpty() || lower.isEmpty(), "both sections draw the fall");
        assertTrue(upper.stream().allMatch(v -> v.y() >= border - 0.01F), "the upper section's fall stops at the "
                + "border, but reaches " + upper.stream().mapToDouble(Vertex::y).min().orElseThrow());
        assertTrue(lower.stream().allMatch(v -> v.y() <= border + 0.01F), "the lower section's fall stops at the "
                + "border, but reaches " + lower.stream().mapToDouble(Vertex::y).max().orElseThrow());
    }

    private static float u(Vertex v, float degrees) {
        return cliffFrame(v.x(), v.z(), degrees)[0];
    }

    private static float along(Vertex v, float degrees) {
        return cliffFrame(v.x(), v.z(), degrees)[1];
    }
}
