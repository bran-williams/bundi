package com.branwilliams.cubes.world;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.bundi.engine.util.noise.OpenSimplexNoise;
import com.branwilliams.cubes.builder.evaluators.IsoEvaluator;
import com.branwilliams.cubes.lighting.LightingRules;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.terrain.MaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.terrain.TerrainGenerator;
import org.joml.Vector3i;

/**
 * Small worlds for tests: noisy ground around y = 20 with tunnels and overhangs, and a scattering of glowing points.
 */
public final class TestWorlds {

    public static final int GROUND = 1;

    public static final int GLOW = 3;

    public static final int GLOW_LIGHT = PackedLight.pack(0, 12, 6, 2);

    private TestWorlds() {}

    public static LightingRules rules() {
        int[] emission = new int[256];
        emission[GLOW] = GLOW_LIGHT;
        return new LightingRules(0F, emission);
    }

    /**
     * Ground with caves, made from seeded noise. About one solid point in 40 glows.
     * */
    public static TerrainGenerator caves(long seed) {
        OpenSimplexNoise noise = new OpenSimplexNoise(seed);
        OpenSimplexNoise tunnels = new OpenSimplexNoise(seed + 1);
        // Rolling ground with overhangs, carved by tunnels deep enough that some are out of the sky's reach.
        IsoEvaluator density = (x, y, z, iso) -> {
            float ground = (float) noise.noise(x * 0.09, y * 0.09, z * 0.09) * 1.6F + (20F - y) / 7F;
            float tunnel = (float) tunnels.noise(x * 0.12, y * 0.12, z * 0.12) - 0.35F;
            return ground - Math.max(0F, tunnel) * 25F;
        };
        MaterialRule materials = (x, y, z, d, depth, upness) -> {
            int hash = Math.floorMod((int) x * 73856093 ^ (int) y * 19349663 ^ (int) z * 83492791, 40);
            return hash == 0 ? GLOW : GROUND;
        };
        return new NoiseTerrainGenerator(density, 0F, materials);
    }

    /**
     * @param lit True to give the world lighting with {@link #rules()}.
     * */
    public static MarchingCubeWorld world(int sectionSize, int heightInSections, long seed, boolean lit) {
        WorldProperties properties = new WorldProperties(heightInSections,
                new Vector3i(sectionSize, sectionSize, sectionSize), 1F, 0F);
        MarchingCubeWorld world = new MarchingCubeWorld(properties, caves(seed));
        world.setDefaultMaterial(GROUND);
        if (lit) {
            world.setLighting(new WorldLighting(world, rules()));
        }
        return world;
    }
}
