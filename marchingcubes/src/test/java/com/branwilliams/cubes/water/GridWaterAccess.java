package com.branwilliams.cubes.water;

/**
 * A box of points for testing the water simulation: each point is solid or open and holds some water. Points
 * outside the box are absent (walls).
 */
final class GridWaterAccess implements WaterAccess {

    final int sizeX;

    final int sizeY;

    final int sizeZ;

    final boolean[] solid;

    final int[] water;

    /** Densities, for diagonal steps through faces: null until set, and then solid is density >= 0. */
    float[] density;

    GridWaterAccess(int sizeX, int sizeY, int sizeZ) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.solid = new boolean[sizeX * sizeY * sizeZ];
        this.water = new int[sizeX * sizeY * sizeZ];
    }

    int index(int x, int y, int z) {
        return (x * sizeY + y) * sizeZ + z;
    }

    boolean inside(int x, int y, int z) {
        return x >= 0 && x < sizeX && y >= 0 && y < sizeY && z >= 0 && z < sizeZ;
    }

    @Override
    public int getWater(int x, int y, int z) {
        return inside(x, y, z) ? water[index(x, y, z)] : ABSENT;
    }

    @Override
    public void setWater(int x, int y, int z, int amount) {
        if (inside(x, y, z)) {
            water[index(x, y, z)] = amount;
        }
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return inside(x, y, z) && !solid[index(x, y, z)];
    }

    @Override
    public boolean isFaceOpen(int x, int y, int z, int dx, int dz) {
        int tx = x + dx, tz = z + dz;
        if (!inside(x, y, z) || !inside(tx, y, tz) || !inside(x, y - 1, z) || !inside(tx, y - 1, tz)) {
            return false;
        }
        return (density(x, y, z) + density(tx, y, tz) + density(x, y - 1, z) + density(tx, y - 1, tz)) * 0.25F < 0F;
    }

    @Override
    public float groundHeight(int x, int y, int z) {
        if (y < 1 || !inside(x, y - 1, z) || !solid[index(x, y - 1, z)] || !inside(x, y, z)) {
            return Float.NaN;
        }
        float below = density(x, y - 1, z), here = density(x, y, z);
        float t = Math.abs(here - below) < 1e-6F ? 0.5F : -below / (here - below);
        return y - 1 + Math.max(0F, Math.min(1F, t));
    }

    float density(int x, int y, int z) {
        return density != null ? density[index(x, y, z)] : solid[index(x, y, z)] ? 1F : -1F;
    }

    /**
     * Sets a point's density; it is solid where the density is 0 or more.
     * */
    void setDensity(int x, int y, int z, float value) {
        if (density == null) {
            density = new float[solid.length];
            for (int i = 0; i < solid.length; i++) {
                density[i] = solid[i] ? 1F : -1F;
            }
        }
        density[index(x, y, z)] = value;
        solid[index(x, y, z)] = value >= 0F;
    }

    void fillSolid(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    solid[index(x, y, z)] = true;
                }
            }
        }
    }

    long total() {
        long total = 0;
        for (int amount : water) {
            total += amount;
        }
        return total;
    }

    /**
     * @return The water in the column at x/z, in full cells.
     * */
    double columnCells(int x, int z) {
        long total = 0;
        for (int y = 0; y < sizeY; y++) {
            total += water[index(x, y, z)];
        }
        return total / (double) com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
    }
}
