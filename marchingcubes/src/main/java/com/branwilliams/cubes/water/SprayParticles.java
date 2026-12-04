package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.GridKey;
import com.branwilliams.cubes.world.MarchingCubeWorld;

import java.util.Random;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * Spray where falling water lands, and a little over fast water: up to {@link #MAX_PARTICLES} small droplets thrown
 * up and out, falling back under gravity with some drag, fading over their short life. Simulated on the CPU; drawn
 * by {@link SprayRenderPass}.
 */
public final class SprayParticles {

    public static final int MAX_PARTICLES = 2_000;

    private static final float GRAVITY = 9.8F;

    private static final float DRAG = 1.5F;

    /** Floats per particle: x, y, z, vx, vy, vz, age, life, size. */
    private static final int STRIDE = 9;

    private final float[] particles = new float[MAX_PARTICLES * STRIDE];

    private int count;

    private final Random random = new Random(7);

    private long lastTick = -1;

    /**
     * Spawns spray for the simulation's latest tick (once per tick), and moves the droplets.
     * */
    public void update(MarchingCubeWorld world, WaterSimulation simulation, double deltaSeconds) {
        if (simulation != null && simulation.getTicks() != lastTick) {
            lastTick = simulation.getTicks();
            spawnForTick(world, simulation);
        }
        step((float) deltaSeconds);
    }

    private void spawnForTick(MarchingCubeWorld world, WaterSimulation simulation) {
        float cube = world.getCubeSize();
        for (int i = 0; i < simulation.getSplashCount(); i++) {
            long key = simulation.getSplashKey(i);
            float strength = Math.min(1F, simulation.getSplashFlow(i) / (float) WATER_FULL * 2F);
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            float surface = (y - 0.5F + world.getWaterFraction(x, y, z)) * cube;
            int droplets = 1 + Math.round(strength * 5F);
            for (int d = 0; d < droplets; d++) {
                spawn(x * cube, surface, z * cube, 1.2F + 2.8F * strength, 0.35F * cube);
            }
        }
        // A droplet now and then over fast water.
        int[] budget = {6};
        simulation.getMotion().forEachVelocity((key, packed) -> {
            if (budget[0] <= 0) {
                return;
            }
            float speed = (float) Math.hypot(WaterMotion.x(packed), WaterMotion.z(packed));
            if (speed > 1.2F && random.nextFloat() < 0.02F) {
                budget[0]--;
                spawn(GridKey.x(key) * cube, GridKey.y(key) * cube, GridKey.z(key) * cube, 0.8F, 0.25F * cube);
            }
        });
    }

    /**
     * Adds a droplet thrown up and outward from a point.
     * */
    public void spawn(float x, float y, float z, float speed, float spread) {
        if (count == MAX_PARTICLES) {
            return;
        }
        double angle = random.nextDouble() * Math.PI * 2;
        float out = speed * (0.2F + 0.4F * random.nextFloat());
        int p = count * STRIDE;
        particles[p] = x + (random.nextFloat() - 0.5F) * spread;
        particles[p + 1] = y;
        particles[p + 2] = z + (random.nextFloat() - 0.5F) * spread;
        particles[p + 3] = (float) Math.cos(angle) * out;
        particles[p + 4] = speed * (0.6F + 0.4F * random.nextFloat());
        particles[p + 5] = (float) Math.sin(angle) * out;
        particles[p + 6] = 0F;
        particles[p + 7] = 0.5F + 0.6F * random.nextFloat();
        particles[p + 8] = 0.04F + 0.05F * random.nextFloat();
        count++;
    }

    private void step(float dt) {
        float keep = (float) Math.exp(-DRAG * dt);
        for (int i = 0; i < count; ) {
            int p = i * STRIDE;
            particles[p + 6] += dt;
            if (particles[p + 6] >= particles[p + 7]) {
                // Swap the last one in.
                count--;
                System.arraycopy(particles, count * STRIDE, particles, p, STRIDE);
                continue;
            }
            particles[p + 3] *= keep;
            particles[p + 5] *= keep;
            particles[p + 4] = particles[p + 4] * keep - GRAVITY * dt;
            particles[p] += particles[p + 3] * dt;
            particles[p + 1] += particles[p + 4] * dt;
            particles[p + 2] += particles[p + 5] * dt;
            i++;
        }
    }

    /**
     * Writes the droplets for drawing: x, y, z, how far through its life (0 to 1), size; five floats each.
     *
     * @return The number written.
     * */
    public int write(float[] out) {
        for (int i = 0; i < count; i++) {
            int p = i * STRIDE, o = i * 5;
            out[o] = particles[p];
            out[o + 1] = particles[p + 1];
            out[o + 2] = particles[p + 2];
            out[o + 3] = particles[p + 6] / particles[p + 7];
            out[o + 4] = particles[p + 8];
        }
        return count;
    }

    public int getCount() {
        return count;
    }
}
