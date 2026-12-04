package com.branwilliams.cubes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Renderer;
import com.branwilliams.bundi.engine.core.screenshot.ScreenshotCapturer;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.player.CameraMode;
import com.branwilliams.cubes.save.WorldHeader;
import com.branwilliams.cubes.save.WorldSave;
import com.branwilliams.cubes.water.WaterDebugMode;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * Development harness, not a test: plays the real cubes scene, sets up a scenario, saves screenshots from fixed
 * cameras at fixed times, then quits. Launched with the launch configuration as its first argument.
 * <br/><br/>
 * System properties:
 * <ul>
 *     <li>{@code waterShot.scenario}: {@code channel} (a lake on a plateau spilling down a sloping channel and over a
 *     cliff into a pool), {@code slopes} (ramps at 15 to 75 degrees and a staircase, a spring at the top of each),
 *     {@code sphere} (a spring pouring onto a ball on a pillar), {@code falls} (an undercut diagonal cliff, a cascade
 *     of basins, a wide river over a cliff and a spout off a ledge), or {@code copy:<world>} (a copy of a saved world, seen
 *     from its saved camera and from around what that camera looks at; the original is never opened), or
 *     {@code meadow} (grassy hills without water, for the grass).</li>
 *     <li>{@code waterShot.out}: the folder for the screenshots.</li>
 *     <li>{@code waterShot.times}: when to shoot, in seconds after the scenario starts, comma separated.</li>
 *     <li>{@code waterShot.stopSprings}: when to remove the scenario's springs, or never if negative.</li>
 * </ul>
 */
public class WaterShotScene extends CubesScene {

    private static final String WORLD = "watershot";

    private static final long SEED = 20261203L;

    /** The scenario's corner (x, z) and the height everything is built from. */
    static final int OX = 24, OZ = 0, B = 48;

    private record Shot(float time, String name, float[] eye, float[] target, WaterDebugMode debug) {}

    private final List<Shot> shots = new ArrayList<>();

    private final Path out = Paths.get(System.getProperty("waterShot.out", "watershots"));

    private final String scenario = System.getProperty("waterShot.scenario", "channel");

    private final float[] times;

    /** When the scenario's springs are removed (seconds after it starts), or never if negative. */
    private final float stopSprings = Float.parseFloat(System.getProperty("waterShot.stopSprings", "-1"));

    private final List<int[]> springs = new ArrayList<>();

    private boolean started, stopped;

    private float elapsed;

    private int next;

    private String pending;

    public WaterShotScene() {
        super(WORLD);
        String[] parts = System.getProperty("waterShot.times", "4,8,14,24").split(",");
        times = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            times[i] = Float.parseFloat(parts[i].trim());
        }
    }

    private void shot(float time, String name, float ex, float ey, float ez, float tx, float ty, float tz,
                      WaterDebugMode debug) {
        shots.add(new Shot(time, name, new float[]{ex, ey, ez}, new float[]{tx, ty, tz}, debug));
    }

    /** Adds a shot at every time, and one more with the amount debug view after the last. */
    private void shotAlways(String name, float ex, float ey, float ez, float tx, float ty, float tz, boolean amount) {
        for (float t : times) {
            shot(t, name, ex, ey, ez, tx, ty, tz, WaterDebugMode.OFF);
        }
        if (amount) {
            shot(times[times.length - 1] + 1, name + "-amount", ex, ey, ez, tx, ty, tz, WaterDebugMode.AMOUNT);
        }
    }

    public static void main(String[] args) {
        com.branwilliams.bundi.engine.core.launcher.EngineLauncher.main(args);
    }

    @Override
    public void init(Engine engine, Window window) throws Exception {
        super.init(engine, window);
        Renderer inner = getRenderer();
        setRenderer(new Renderer() {
            @Override
            public void init(Engine engine, Window window) throws Exception {
                inner.init(engine, window);
            }

            @Override
            public void render(Engine engine, Window window, double deltaTime) {
                inner.render(engine, window, deltaTime);
                if (pending != null) {
                    File file = out.resolve(pending + ".png").toFile();
                    ScreenshotCapturer.screenshot(file);
                    System.out.println("WATERSHOT saved " + file);
                    pending = null;
                }
            }

            @Override
            public String getName() {
                return inner.getName();
            }

            @Override
            public void destroy() {
                inner.destroy();
            }
        });
    }

    @Override
    public void play(Engine engine) {
        Path saves = engine.getContext().getAssetDirectory().resolve(SAVES_DIRECTORY);
        try {
            Files.createDirectories(out);
            Path folder = saves.resolve(WORLD);
            if (Files.exists(folder)) {
                try (Stream<Path> walk = Files.walk(folder)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
                }
            }
            if (scenario.startsWith("copy:")) {
                copyWorld(saves.resolve(scenario.substring("copy:".length())), folder);
            } else {
                Files.createDirectories(folder.resolve(WorldSave.REGIONS));
                WorldHeader header = newWorldHeader(WORLD, SEED);
                header.writeAtomically(folder.resolve(WorldHeader.FILE_NAME));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        super.play(engine);
    }

    /** Copies a saved world, all but its lock, so the original is never opened. */
    private static void copyWorld(Path from, Path to) throws IOException {
        if (!Files.isRegularFile(from.resolve(WorldHeader.FILE_NAME))) {
            throw new IOException("No world at " + from);
        }
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path source : walk.toList()) {
                Path target = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else if (!source.getFileName().toString().equals("session.lock")) {
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        System.out.println("WATERSHOT copied " + from + " to " + to);
    }

    @Override
    public void update(Engine engine, double deltaTime) {
        super.update(engine, deltaTime);
        if (isPaused()) {
            return;
        }
        if (!started) {
            start();
            started = true;
            if (getCameraMode() != CameraMode.DEBUG) {
                toggleCameraMode();
            }
            return;
        }
        elapsed += (float) deltaTime;
        if (!stopped && stopSprings >= 0F && elapsed >= stopSprings) {
            for (int[] spring : springs) {
                getWorld().getWater().removeSpring(spring[0], spring[1], spring[2]);
            }
            stopped = true;
            System.out.println("WATERSHOT springs stopped");
        }
        if (pending != null) {
            return;
        }
        if (next >= shots.size()) {
            System.out.println("WATERSHOT done");
            engine.stop();
            return;
        }
        Shot shot = shots.get(next);
        if (elapsed >= shot.time) {
            String box = System.getProperty("waterShot.dumpBox", "");
            if (next == 0 && !box.isEmpty()) {
                int[] b = java.util.Arrays.stream(box.split(",")).mapToInt(v -> Integer.parseInt(v.trim())).toArray();
                System.out.print(com.branwilliams.cubes.water.WaterProbe.dump(getWorld(), OX + b[0], OX + b[1], b[2],
                        b[3], OZ + b[4], OZ + b[5]));
                System.out.print(com.branwilliams.cubes.water.WaterProbe.wallSheets(getWorld(), OX + b[0], OX + b[1],
                        b[2], b[3], OZ + b[4], OZ + b[5]));
            }
            Camera camera = getDebugCamera();
            camera.setPosition(shot.eye[0], shot.eye[1], shot.eye[2]);
            camera.lookAt(shot.target[0], shot.target[1], shot.target[2]);
            setDebugMode(shot.debug);
            pending = String.format("%05.1f-%s", shot.time, shot.name);
            WaterSimulation water = getWorld().getWater();
            System.out.printf("WATERSHOT t %.1f %s: %d active, %.1f ticks/s%n", elapsed, pending,
                    water.getActiveCount(), (float) water.getTicksPerSecond());
            next++;
        }
    }

    private void setDebugMode(WaterDebugMode mode) {
        try {
            Field field = CubesScene.class.getDeclaredField("waterDebugMode");
            field.setAccessible(true);
            field.set(this, mode);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- Scenarios

    /** The solid side of a scenario: positive is solid, in cells (roughly a distance), at local x, world y, local z. */
    private interface Shape {
        float solid(float lx, float y, float lz);
    }

    private void start() {
        switch (scenario) {
            case "channel" -> channel();
            case "slopes" -> slopes();
            case "sphere" -> sphere();
            case "falls" -> falls();
            case "meadow" -> meadow();
            default -> {
                if (scenario.startsWith("copy:")) {
                    copied();
                } else {
                    throw new IllegalArgumentException("Unknown scenario " + scenario);
                }
            }
        }
        shots.sort(Comparator.comparingDouble(Shot::time));
        System.out.println("WATERSHOT started " + scenario);
    }

    /** Writes a shape's density over a region of the world (local x and z, world y), and remeshes it. */
    private void sculpt(Shape shape, int x0, int x1, int z0, int z1, int y0, int y1) {
        MarchingCubeWorld world = getWorld();
        float iso = world.getIsoLevel();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int y = y0; y <= y1; y++) {
                    float density = iso + Math.max(-2F, Math.min(2F, shape.solid(lx, y, lz) * 0.5F));
                    world.setDensity(OX + lx, y, OZ + lz, density);
                }
            }
        }
        for (int lx = x0; lx <= x1; lx += 3) {
            for (int lz = z0; lz <= z1; lz += 3) {
                for (int y = y0; y <= y1; y += 3) {
                    world.markDirtyAround(OX + lx, y, OZ + lz);
                }
            }
        }
    }

    private void spring(int lx, int y, int lz) {
        getWorld().getWater().addSpring(OX + lx, y, OZ + lz);
        springs.add(new int[]{OX + lx, y, OZ + lz});
    }

    /** A lake on a plateau that spills down a sloping channel and over a cliff into a pool. */
    private void channel() {
        sculpt((lx, y, lz) -> channelHeight(lx, lz) - y, -2, 50, -2, 50, B - 20, B + 40);
        MarchingCubeWorld world = getWorld();
        for (int lx = 3; lx <= 16; lx++) {
            for (int lz = 14; lz <= 34; lz++) {
                for (int y = B + 7; y <= B + 11; y++) {
                    if (world.isWaterOpen(OX + lx, y, OZ + lz)) {
                        world.getWater().pour(OX + lx, y, OZ + lz, WATER_FULL);
                    }
                }
            }
        }
        for (int lz = 18; lz <= 30; lz += 4) {
            spring(4, B + 11, lz);
        }
        shotAlways("overview", OX + 25, B + 24, OZ - 8, OX + 25, B + 2, OZ + 24, false);
        shotAlways("lip", OX + 22, B + 17, OZ + 13, OX + 19, B + 10, OZ + 24, true);
        shotAlways("channel", OX + 30, B + 13, OZ + 15, OX + 27, B + 6, OZ + 24, true);
        shotAlways("fall", OX + 45, B + 6, OZ + 16, OX + 34, B + 1, OZ + 24, false);
    }

    static float channelHeight(float lx, float lz) {
        float h;
        if (lx < 20F) {
            h = B + 12F;
        } else if (lx < 34.5F) {
            h = channelFloor(lx) + 3F;
        } else {
            h = B;
        }
        if (lx >= 15F && lx <= 34.5F && Math.abs(lz - 24F) < 3.5F) {
            h = Math.min(h, channelFloor(lx));
        }
        if (lx >= 3F && lx <= 16F && lz >= 14F && lz <= 34F) {
            h = B + 7F;
        }
        if (lx >= 35.5F && lx <= 46F && lz >= 12F && lz <= 36F) {
            h = B - 6F;
        }
        return h;
    }

    static float channelFloor(float lx) {
        if (lx < 18F) {
            return B + 10.5F;
        }
        return B + 10.5F - 7.5F * Math.min(1F, (lx - 18F) / 16.5F);
    }

    /** The ramps' angles, in degrees; the last lane is a staircase. */
    static final float[] SLOPE_ANGLES = {15F, 30F, 45F, 60F, 75F};

    static final int LANE_WIDTH = 7, LANE_PITCH = 10, SLOPE_TOP = B + 12, SLOPE_FLOOR = B + 2;

    /** Ramps side by side, each in its own lane, running down along x from a plateau onto a shared floor. */
    /**
     * Gentle grassy hills, no water: for looking at the grass from a goose's eye up to an overview.
     */
    private void meadow() {
        sculpt((lx, y, lz) -> meadowHeight(lx, lz) - y, -2, 62, -2, 62, B - 8, B + 14);
        float g = meadowHeight(30F, 30F);
        shotAlways("goose", OX + 26, meadowHeight(26F, 26F) + 0.9F, OZ + 26, OX + 34, g + 0.3F, OZ + 34, false);
        shotAlways("near", OX + 22, meadowHeight(22F, 22F) + 2.2F, OZ + 22, OX + 32, g, OZ + 32, false);
        shotAlways("field", OX + 14, meadowHeight(14F, 14F) + 5F, OZ + 12, OX + 36, g, OZ + 38, false);
        shotAlways("overview", OX - 6, B + 22, OZ - 6, OX + 34, B, OZ + 34, false);
    }

    static float meadowHeight(float lx, float lz) {
        return B + 2.5F * (float) Math.sin(lx * 0.11F) * (float) Math.cos(lz * 0.09F)
                + 1.2F * (float) Math.sin((lx + lz) * 0.21F);
    }

    private void slopes() {
        int lanes = SLOPE_ANGLES.length + 1;
        sculpt((lx, y, lz) -> slopeHeight(lx, lz) - y, -2, 58, -2, lanes * LANE_PITCH + 2, B - 6, B + 30);
        for (int lane = 0; lane < lanes; lane++) {
            spring(2, SLOPE_TOP + 1, lane * LANE_PITCH + 2 + LANE_WIDTH / 2);
        }
        float midZ = lanes * LANE_PITCH / 2F;
        shotAlways("overview", OX + 30, B + 30, OZ - 14, OX + 22, B + 4, OZ + midZ, false);
        shotAlways("uphill", OX + 52, B + 16, OZ + midZ, OX + 8, B + 7, OZ + midZ, true);
        shotAlways("steep", OX + 22, B + 15, OZ + 3.5F * LANE_PITCH, OX + 6, B + 7, OZ + 4.5F * LANE_PITCH, false);
        shotAlways("gentle", OX + 30, B + 12, OZ - 4, OX + 18, B + 6, OZ + LANE_PITCH, false);
        shotAlways("stairs", OX + 18, B + 16, OZ + lanes * LANE_PITCH + 6, OX + 8, B + 7,
                OZ + (lanes - 1) * LANE_PITCH + 5, false);
    }

    static float slopeHeight(float lx, float lz) {
        int lanes = SLOPE_ANGLES.length + 1;
        if (lx > 56F || lz < 1F || lz > lanes * LANE_PITCH + 1) {
            return SLOPE_TOP + 6F;
        }
        float inLane = lz - 2F;
        int lane = (int) Math.floor(inLane / LANE_PITCH);
        float across = inLane - lane * LANE_PITCH;
        if (lane < 0 || lane >= lanes || across < 0F || across > LANE_WIDTH) {
            // A thin wall between lanes, a little higher than the higher lane beside it.
            float left = laneHeight(Math.max(0, lane), lx), right = laneHeight(Math.min(lanes - 1, lane + 1), lx);
            return Math.max(left, right) + 2F;
        }
        return laneHeight(lane, lx);
    }

    static float laneHeight(int lane, float lx) {
        if (lx < 5F) {
            return SLOPE_TOP;
        }
        float run = lx - 5F;
        float h;
        if (lane < SLOPE_ANGLES.length) {
            h = SLOPE_TOP - (float) Math.tan(Math.toRadians(SLOPE_ANGLES[lane])) * run;
        } else {
            // Steps 1.5 high and 2 deep.
            h = SLOPE_TOP - 1.5F * (float) Math.floor(run / 2F + 1F);
        }
        return Math.max(SLOPE_FLOOR, h);
    }

    /** The sphere's center (local x and z, world y) and radius. */
    static final float SPHERE_X = 20F, SPHERE_Y = B + 9F, SPHERE_Z = 20F, SPHERE_R = 5.5F;

    /** A spring pouring onto a ball that stands on a thin pillar in a shallow basin. */
    private void sphere() {
        sculpt(WaterShotScene::sphereSolid, -2, 42, -2, 42, B - 6, B + 30);
        spring(Math.round(SPHERE_X) + 1, Math.round(SPHERE_Y + SPHERE_R) + 2, Math.round(SPHERE_Z));
        float cx = OX + SPHERE_X, cy = SPHERE_Y, cz = OZ + SPHERE_Z;
        shotAlways("side", cx + 15, cy + 3, cz, cx, cy - 1, cz, true);
        shotAlways("front", cx, cy + 4, cz - 15, cx, cy - 1, cz, false);
        shotAlways("above", cx + 8, cy + 13, cz - 8, cx, cy, cz, false);
        shotAlways("below", cx + 10, cy - 5, cz - 7, cx, cy - 2, cz, false);
    }

    /** The width of each scene in the {@code falls} scenario, along z. */
    static final int STRIP = 24;

    /**
     * Four kinds of fall side by side along z: a diagonal cliff that cuts back under its lip (water leaves the rock
     * as it falls, as in a natural waterfall), a cascade down three tiers of basins, a wide river over a straight
     * cliff (a fall several cells thick), and a spout off the end of a thin ledge onto dry ground.
     * */
    private void falls() {
        sculpt(WaterShotScene::fallsSolid, -2, 50, -2, 4 * STRIP + 2, B - 8, B + 24);
        // Undercut: a channel along the diagonal x = z leads to the lip.
        spring(5, B + 12, 5);
        spring(6, B + 12, 5);
        // Tiers: into the top basin.
        spring(3, B + 13, STRIP + 12);
        // Wide: along the river's head.
        for (int z = 7; z <= 17; z += 2) {
            spring(2, B + 12, 2 * STRIP + z);
        }
        // Spout: at the ledge's tip.
        spring(14, B + 15, 3 * STRIP + 12);
        shotAlways("undercut", 34, B + 8, 2, 14, B + 5, 14, true);
        shotAlways("undercut-side", 24, B + 6, 22, 15, B + 5, 12, false);
        shotAlways("tiers", 44, B + 12, STRIP + 12, 10, B + 6, STRIP + 12, false);
        shotAlways("tiers-above", 20, B + 24, STRIP + 2, 13, B + 6, STRIP + 12, false);
        shotAlways("tiers-side", 12, B + 12, STRIP + 4, 12, B + 6, STRIP + 12, false);
        shotAlways("wide", 40, B + 10, 2 * STRIP + 12, 20, B + 4, 2 * STRIP + 12, true);
        shotAlways("wide-side", 30, B + 7, 2 * STRIP + 2, 20, B + 4, 2 * STRIP + 10, false);
        shotAlways("wide-close", 27, B + 3, 2 * STRIP + 12, 20, B + 4, 2 * STRIP + 12, false);
        shotAlways("spout", 30, B + 8, 3 * STRIP + 3, 15, B + 6, 3 * STRIP + 12, false);
        shotAlways("spout-tip", 21, B + 15, 3 * STRIP + 7, 14, B + 13, 3 * STRIP + 12, false);
        for (int i = 0; i < shots.size(); i++) {
            Shot shot = shots.get(i);
            shots.set(i, new Shot(shot.time, shot.name, new float[]{OX + shot.eye[0], shot.eye[1], OZ + shot.eye[2]},
                    new float[]{OX + shot.target[0], shot.target[1], OZ + shot.target[2]}, shot.debug));
        }
    }

    static float fallsSolid(float lx, float y, float lz) {
        int strip = (int) Math.floor(lz / STRIP);
        float zz = lz - strip * STRIP;
        if (strip < 0 || strip > 3 || zz < 1F || zz > STRIP - 1F || lx < 0F || lx > 48F) {
            // Walls between the scenes, higher than anything in them.
            return B + 16F - y;
        }
        float rootTwo = (float) Math.sqrt(2);
        switch (strip) {
            case 0 -> {
                // Undercut: the plateau ends at a cliff across the diagonal (u, along x = z), its face cutting back
                // 0.45 cells for every cell down. A channel along the diagonal leads to the lip; a pit below.
                float u = (lx + zz) / rootTwo, v = (lx - zz) / rootTwo;
                float face = 22F - Math.max(0F, B + 12F - y) * 0.45F;
                float top = Math.abs(v) < 2.5F && u > 5F ? B + 10.5F : B + 12F;
                float plateau = Math.min(top - y, face - u);
                float floor = (u > 17F && u < 31F ? B - 3F : B) - y;
                return Math.max(floor, plateau);
            }
            case 1 -> {
                // Tiers: three steps down along x, each a basin 2 deep behind a lip with a notch in its middle.
                int tier = (int) Math.floor(lx / 8F);
                if (tier >= 3) {
                    return B - 2F - y;
                }
                float top = B + 12F - 4F * tier, in = lx - tier * 8F;
                float h = top;
                if (in > 1F && in < 6.5F && Math.abs(zz - 12F) < 5F) {
                    h = top - 2F;
                } else if (in >= 6.5F && Math.abs(zz - 12F) < 2F) {
                    h = top - 1F;
                }
                return h - y;
            }
            case 2 -> {
                // Wide: a river 12 wide on a plateau, over a straight cliff at x = 20 into a pool.
                float h = lx < 20F ? (Math.abs(zz - 12F) < 6F ? B + 10F : B + 12F) : lx < 40F ? B - 3F : B;
                return h - y;
            }
            default -> {
                // Spout: a high bank, and a thin ledge sticking out from it over dry, flat ground, a groove along
                // its top to its tip.
                if (lx < 8F) {
                    return B + 14F - y;
                }
                float ground = B - y;
                if (lx < 15F && Math.abs(zz - 12F) < 2F) {
                    float slabTop = Math.abs(zz - 12F) < 0.8F ? B + 13.5F : B + 14F;
                    return Math.max(ground, Math.min(slabTop - y, y - (B + 12F)));
                }
                return ground;
            }
        }
    }

    static float sphereSolid(float lx, float y, float lz) {
        // A basin: flat floor at B, walls rising outside 16 cells from the center.
        float dx = lx - SPHERE_X, dz = lz - SPHERE_Z;
        float flat = (float) Math.sqrt(dx * dx + dz * dz);
        float ground = (flat > 16F ? B + 4F : B) - y;
        float dy = y - SPHERE_Y;
        float ball = SPHERE_R - (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float pillar = y < SPHERE_Y ? 1.3F - flat : -10F;
        return Math.max(ground, Math.max(ball, pillar));
    }

    /**
     * A copied world: shoots from the saved camera, then around the largest fall near it (or, without one, around
     * the point the camera looks at), from close and further out.
     * */
    private void copied() {
        Camera saved = getPlayer().getFollowCamera().getCamera();
        Vector3f eye = new Vector3f(saved.getPosition());
        Vector3f facing = new Vector3f(saved.getFacingDirection()).normalize();
        RaycastResult hit = getWorld().raycast(eye, facing, 200F);
        Vector3f target = hit != null ? new Vector3f(hit.position) : new Vector3f(facing).mul(20F).add(eye);
        System.out.printf("WATERSHOT saved camera at %s looking at %s%n", eye, target);
        shotAlways("saved", eye.x, eye.y, eye.z, target.x, target.y, target.z, true);
        float[] fall = largestFall(eye, 64);
        float radius = 10F;
        if (fall != null) {
            target.set(fall[0], fall[1], fall[2]);
            radius = Math.max(8F, fall[3] + 6F);
        }
        for (int around = 0; around < 4; around++) {
            double angle = Math.toRadians(45 + around * 90);
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            Vector3f far = clearEye(target, cos, radius * 0.33F, sin, radius * 1.9F);
            Vector3f near = clearEye(target, cos, 0.1F, sin, radius);
            shotAlways("around" + around, far.x, far.y, far.z, target.x, target.y, target.z, around == 0);
            shotAlways("close" + around, near.x, near.y, near.z, target.x, target.y, target.z, false);
        }
    }

    /**
     * @return A camera position a distance from the target along a direction, brought in to a cell short of any
     * terrain in between, so it sees the target.
     * */
    private Vector3f clearEye(Vector3f target, float dx, float dy, float dz, float distance) {
        Vector3f direction = new Vector3f(dx, dy, dz).normalize();
        RaycastResult hit = getWorld().raycast(target, direction, distance);
        float reach = hit == null ? distance : Math.max(2F, hit.distance - 1F);
        return new Vector3f(direction).mul(reach).add(target);
    }

    /**
     * Finds water falling with open space below it near a point, groups it, and returns the largest group's center
     * and half its height (x, y, z, half height), or null if nothing falls.
     * */
    private float[] largestFall(Vector3f center, int reach) {
        MarchingCubeWorld world = getWorld();
        int height = world.getWorldProperties().getWorldHeight();
        java.util.Set<Long> falling = new java.util.HashSet<>();
        int cx = Math.round(center.x), cz = Math.round(center.z);
        for (int x = cx - reach; x <= cx + reach; x++) {
            for (int z = cz - reach; z <= cz + reach; z++) {
                for (int y = 2; y < height - 1; y++) {
                    if (world.getWater(x, y, z) > 0 && world.isWaterOpen(x, y, z) && world.isWaterOpen(x, y - 1, z)
                            && world.getWater(x, y - 1, z) < WATER_FULL / 2 && world.isWaterOpen(x, y - 2, z)) {
                        falling.add(key(x, y, z));
                    }
                }
            }
        }
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<long[]> best = null;
        for (long start : falling) {
            if (!seen.add(start)) {
                continue;
            }
            List<long[]> group = new ArrayList<>();
            java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>(List.of(start));
            while (!queue.isEmpty()) {
                long k = queue.poll();
                int x = (int) (k >> 40), y = (int) ((k >> 20) & 0xFFFFF) - 1000, z = (int) (k & 0xFFFFF) - 500000;
                group.add(new long[]{x, y, z});
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            long n = key(x + dx, y + dy, z + dz);
                            if (falling.contains(n) && seen.add(n)) {
                                queue.add(n);
                            }
                        }
                    }
                }
            }
            if (best == null || group.size() > best.size()) {
                best = group;
            }
        }
        if (best == null) {
            System.out.println("WATERSHOT no falling water found");
            return null;
        }
        float sx = 0, sy = 0, sz = 0, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (long[] p : best) {
            sx += p[0];
            sy += p[1];
            sz += p[2];
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        float[] fall = {sx / best.size(), sy / best.size(), sz / best.size(), (maxY - minY) / 2F};
        System.out.printf("WATERSHOT largest fall: %d points around (%.1f, %.1f, %.1f), y %.0f to %.0f (%d falls)%n",
                best.size(), fall[0], fall[1], fall[2], minY, maxY, falling.size());
        if (Boolean.getBoolean("waterShot.dump")) {
            int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
            for (long[] p : best) {
                x0 = Math.min(x0, (int) p[0]);
                x1 = Math.max(x1, (int) p[0]);
                z0 = Math.min(z0, (int) p[2]);
                z1 = Math.max(z1, (int) p[2]);
            }
            dump(x0 - 5, x1 + 5, (int) minY - 3, (int) maxY + 5, z0 - 5, z1 + 5);
        }
        return fall;
    }

    /**
     * Prints the water in a box, layer by layer from the top: '#' solid, '.' open and dry, '1' to '9' tenths of a
     * cell, '+' full; rows are z, columns x.
     * */
    private void dump(int x0, int x1, int y0, int y1, int z0, int z1) {
        MarchingCubeWorld world = getWorld();
        StringBuilder out = new StringBuilder();
        out.append(String.format("WATERDUMP x %d..%d, z %d..%d%n", x0, x1, z0, z1));
        for (int y = y1; y >= y0; y--) {
            out.append("WATERDUMP y ").append(y).append('\n');
            for (int z = z0; z <= z1; z++) {
                out.append(String.format("WATERDUMP %4d ", z));
                for (int x = x0; x <= x1; x++) {
                    int water = world.getWater(x, y, z);
                    char c;
                    if (!world.isWaterOpen(x, y, z)) {
                        c = '#';
                    } else if (water <= 0) {
                        c = '.';
                    } else if (water >= WATER_FULL) {
                        c = '+';
                    } else {
                        c = (char) ('0' + Math.max(1, Math.min(9, water * 10 / WATER_FULL)));
                    }
                    out.append(c);
                }
                out.append('\n');
            }
        }
        System.out.print(out);
    }

    private static long key(int x, int y, int z) {
        return ((long) x << 40) | ((long) (y + 1000) << 20) | (z + 500000L);
    }
}
