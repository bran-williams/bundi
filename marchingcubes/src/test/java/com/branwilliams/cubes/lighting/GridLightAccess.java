package com.branwilliams.cubes.lighting;

import com.branwilliams.bundi.engine.util.PackedLight;

/**
 * A box of grid points for testing the light engine: each point is solid or empty, may emit, and has a light. Points
 * above the box are open sky if {@code openSky}, otherwise absent; points beside or below it are absent.
 */
final class GridLightAccess implements LightAccess {

    final int sizeX;

    final int sizeY;

    final int sizeZ;

    final int originX;

    final int originZ;

    final boolean openSky;

    final boolean[] solid;

    final int[] emission;

    final int[] light;

    GridLightAccess(int sizeX, int sizeY, int sizeZ, boolean openSky) {
        this(sizeX, sizeY, sizeZ, 0, 0, openSky);
    }

    GridLightAccess(int sizeX, int sizeY, int sizeZ, int originX, int originZ, boolean openSky) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.originX = originX;
        this.originZ = originZ;
        this.openSky = openSky;
        this.solid = new boolean[sizeX * sizeY * sizeZ];
        this.emission = new int[sizeX * sizeY * sizeZ];
        this.light = new int[sizeX * sizeY * sizeZ];
    }

    int index(int x, int y, int z) {
        return ((x - originX) * sizeY + y) * sizeZ + (z - originZ);
    }

    boolean inside(int x, int y, int z) {
        int lx = x - originX, lz = z - originZ;
        return lx >= 0 && lx < sizeX && y >= 0 && y < sizeY && lz >= 0 && lz < sizeZ;
    }

    private boolean aboveSky(int x, int y, int z) {
        int lx = x - originX, lz = z - originZ;
        return openSky && y >= sizeY && lx >= 0 && lx < sizeX && lz >= 0 && lz < sizeZ;
    }

    @Override
    public int getLight(int x, int y, int z) {
        if (aboveSky(x, y, z)) {
            return PackedLight.FULL_SKY;
        }
        return inside(x, y, z) ? light[index(x, y, z)] : ABSENT;
    }

    @Override
    public void setLight(int x, int y, int z, int packedLight) {
        if (inside(x, y, z)) {
            light[index(x, y, z)] = packedLight;
        }
    }

    @Override
    public boolean isTransparent(int x, int y, int z) {
        if (aboveSky(x, y, z)) {
            return true;
        }
        return inside(x, y, z) && !solid[index(x, y, z)];
    }

    @Override
    public int getEmission(int x, int y, int z) {
        return inside(x, y, z) && solid[index(x, y, z)] ? emission[index(x, y, z)] : 0;
    }

    int level(int x, int y, int z, int channel) {
        return PackedLight.get(light[index(x, y, z)], channel);
    }

    /**
     * Lights the whole box from scratch: emitters at their emission, sky from the top down to the first solid point,
     * then a flood fill.
     * */
    void relightFromScratch() {
        java.util.Arrays.fill(light, 0);
        LightEngine engine = new LightEngine(this);
        for (int x = originX; x < originX + sizeX; x++) {
            for (int z = originZ; z < originZ + sizeZ; z++) {
                for (int y = 0; y < sizeY; y++) {
                    int i = index(x, y, z);
                    if (solid[i] && emission[i] != 0) {
                        light[i] = emission[i];
                        engine.enqueueAddition(x, y, z);
                    }
                }
                if (openSky) {
                    for (int y = sizeY - 1; y >= 0 && !solid[index(x, y, z)]; y--) {
                        light[index(x, y, z)] = PackedLight.with(light[index(x, y, z)], PackedLight.SKY,
                                PackedLight.MAX);
                        engine.enqueueAddition(x, y, z, PackedLight.SKY);
                    }
                }
            }
        }
        engine.runToCompletion();
    }
}
