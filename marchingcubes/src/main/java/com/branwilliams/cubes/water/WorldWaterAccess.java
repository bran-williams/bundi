package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.MarchingCubeWorld;

/**
 * Water access over a world: points in columns without data, and above or below the world, are walls.
 */
public final class WorldWaterAccess implements WaterAccess {

    private final MarchingCubeWorld world;

    public WorldWaterAccess(MarchingCubeWorld world) {
        this.world = world;
    }

    @Override
    public int getWater(int x, int y, int z) {
        return world.getWater(x, y, z);
    }

    @Override
    public void setWater(int x, int y, int z, int amount) {
        world.setWater(x, y, z, amount);
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return world.isWaterOpen(x, y, z);
    }

    /** How long a section counts as flowing after its water last moved. */
    private static final long FLOWING_NANOS = 250_000_000L;

    @Override
    public void waterMoving(int x, int y, int z) {
        world.markFlowing(x, y, z, System.nanoTime() + FLOWING_NANOS);
    }

    @Override
    public void waterStopped(int x, int y, int z) {
        world.markWaterDirtyAround(x, y, z);
    }

    @Override
    public float groundHeight(int x, int y, int z) {
        if (y < 1 || !world.isInside(x, y - 1, z) || world.isWaterOpen(x, y - 1, z)) {
            return Float.NaN;
        }
        float below = world.getDensity(x, y - 1, z), here = world.getDensity(x, y, z);
        float t = Math.abs(here - below) < 1e-6F ? 0.5F : (world.getIsoLevel() - below) / (here - below);
        return y - 1 + Math.max(0F, Math.min(1F, t));
    }

    @Override
    public boolean isFaceOpen(int x, int y, int z, int dx, int dz) {
        int tx = x + dx, tz = z + dz;
        if (!world.isInside(x, y, z) || !world.isInside(tx, y, tz) || !world.isInside(x, y - 1, z)
                || !world.isInside(tx, y - 1, tz)) {
            return false;
        }
        float mean = (world.getDensity(x, y, z) + world.getDensity(tx, y, tz) + world.getDensity(x, y - 1, z)
                + world.getDensity(tx, y - 1, tz)) * 0.25F;
        return mean < world.getIsoLevel();
    }
}
