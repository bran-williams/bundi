package com.branwilliams.cubes.terrain;

import java.util.Arrays;

/**
 * The grid points of one section: a density, a material and a light level per point.
 * <br/><br/>
 * <b>Density</b> decides the shape: the surface lies where density crosses the world's iso level, and points at or
 * above it are solid. It is stored as a 16-bit fixed-point value over [-{@link #MAX_DENSITY}, {@link #MAX_DENSITY}],
 * fine enough that normals computed from density differences stay smooth.
 * <br/><br/>
 * <b>Material</b> decides what the solid is made of: an id from 1 to 255 into the
 * {@link TerrainMaterialRegistry}, with {@link #AIR} (0) for nothing. A point keeps its material while it is empty, so
 * changing the iso level or refilling a hole brings back what was there.
 * <br/><br/>
 * <b>Water</b> is the amount of water held by an empty point: {@link #WATER_FULL} is a full cell. Water under other
 * water may hold a little more (it is compressed), which is what lets pressure push water up the far side of a bend.
 * Only empty points hold water.
 * <br/><br/>
 * <b>Light</b> is a {@link com.branwilliams.bundi.engine.util.PackedLight} value: sky light and red, green and blue
 * block light, 0 to 15 each.
 * <br/><br/>
 * Material and light are stored as one value until a point differs from the rest (a section high in the sky is all
 * air with full sky light; one deep in rock is all rock with none). {@link #compact()} returns arrays whose points
 * have all become equal to that form. Density always has an array.
 * <br/><br/>
 * Not thread safe. Data is written by a worker only before it is published to the world, and after that only by the
 * main thread.
 */
public class TerrainChunkData {

    /** The material id of empty space. */
    public static final int AIR = 0;

    /** Densities are clamped to this magnitude; values far from the iso level do not affect the surface. */
    public static final float MAX_DENSITY = 8F;

    private static final float DENSITY_SCALE = Short.MAX_VALUE / MAX_DENSITY;

    private final int sizeX;

    private final int sizeY;

    private final int sizeZ;

    private final short[] density;

    /** Null while every point has {@link #uniformMaterial}. */
    private byte[] material;

    private int uniformMaterial = AIR;

    /** Null while every point has {@link #uniformLight}. */
    private short[] light;

    private int uniformLight;

    /** The amount of water in a full cell. */
    public static final int WATER_FULL = 4096;

    /** Null while every point has {@link #uniformWater}. */
    private short[] water;

    private int uniformWater;

    /** Points that are springs (a source refilled every tick), as local indices; empty for most sections. */
    private int[] springs = new int[0];

    public TerrainChunkData(int sizeX, int sizeY, int sizeZ) {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.density = new short[sizeX * sizeY * sizeZ];
    }

    /**
     * @return The array index of local grid coordinates. Z is the fastest-changing axis, so a run along Z is
     * contiguous.
     * */
    public int index(int x, int y, int z) {
        return (x * sizeY + y) * sizeZ + z;
    }

    /**
     * @return The density at local grid coordinates.
     * */
    public float getDensity(int x, int y, int z) {
        return decodeDensity(density[index(x, y, z)]);
    }

    public void setDensity(int x, int y, int z, float value) {
        density[index(x, y, z)] = encodeDensity(value);
    }

    /**
     * @return The material id at local grid coordinates, 0 to 255.
     * */
    public int getMaterial(int x, int y, int z) {
        return material == null ? uniformMaterial : material[index(x, y, z)] & 0xFF;
    }

    public void setMaterial(int x, int y, int z, int materialId) {
        if (materialId < 0 || materialId > 255) {
            throw new IllegalArgumentException("Material ids are 0 to 255: " + materialId);
        }
        if (material == null) {
            if (materialId == uniformMaterial) {
                return;
            }
            material = new byte[density.length];
            Arrays.fill(material, (byte) uniformMaterial);
        }
        material[index(x, y, z)] = (byte) materialId;
    }

    /**
     * @return The packed light at local grid coordinates.
     * */
    public int getLight(int x, int y, int z) {
        return light == null ? uniformLight : light[index(x, y, z)] & 0xFFFF;
    }

    public void setLight(int x, int y, int z, int packedLight) {
        if (light == null) {
            if (packedLight == uniformLight) {
                return;
            }
            light = new short[density.length];
            Arrays.fill(light, (short) uniformLight);
        }
        light[index(x, y, z)] = (short) packedLight;
    }

    /**
     * Gives every point the same light, dropping the array.
     * */
    public void fillLight(int packedLight) {
        light = null;
        uniformLight = packedLight & 0xFFFF;
    }

    /**
     * Gives every point the same material, dropping the array.
     * */
    public void fillMaterial(int materialId) {
        material = null;
        uniformMaterial = materialId;
    }

    /**
     * @return The water at local grid coordinates, 0 to (a little over) {@link #WATER_FULL}.
     * */
    public int getWater(int x, int y, int z) {
        return water == null ? uniformWater : water[index(x, y, z)];
    }

    public void setWater(int x, int y, int z, int amount) {
        if (amount < 0 || amount > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Water amounts are 0 to " + Short.MAX_VALUE + ": " + amount);
        }
        if (water == null) {
            if (amount == uniformWater) {
                return;
            }
            water = new short[density.length];
            Arrays.fill(water, (short) uniformWater);
        }
        water[index(x, y, z)] = (short) amount;
    }

    public int getWaterAt(int index) {
        return water == null ? uniformWater : water[index];
    }

    public void setWaterAt(int index, int amount) {
        if (water == null) {
            if (amount == uniformWater) {
                return;
            }
            water = new short[density.length];
            Arrays.fill(water, (short) uniformWater);
        }
        water[index] = (short) amount;
    }

    /**
     * Gives every point the same amount of water, dropping the array.
     * */
    public void fillWater(int amount) {
        water = null;
        uniformWater = amount;
    }

    public boolean isUniformWater() {
        return water == null;
    }

    /**
     * @return True if no point holds water.
     * */
    public boolean isDry() {
        return water == null && uniformWater == 0;
    }

    /**
     * Makes a point a spring (see {@link com.branwilliams.cubes.water.WaterSimulation#addSpring}).
     *
     * @return False if it already was one.
     * */
    public boolean addSpring(int x, int y, int z) {
        int index = index(x, y, z);
        for (int spring : springs) {
            if (spring == index) {
                return false;
            }
        }
        springs = java.util.Arrays.copyOf(springs, springs.length + 1);
        springs[springs.length - 1] = index;
        return true;
    }

    /**
     * @return False if the point wasn't a spring.
     * */
    public boolean removeSpring(int x, int y, int z) {
        int index = index(x, y, z);
        for (int i = 0; i < springs.length; i++) {
            if (springs[i] == index) {
                springs[i] = springs[springs.length - 1];
                springs = java.util.Arrays.copyOf(springs, springs.length - 1);
                return true;
            }
        }
        return false;
    }

    /**
     * @return The springs, as local indices (x, y, z order of {@link #volume}).
     * */
    public int[] getSprings() {
        return springs;
    }

    /**
     * Replaces the springs (local indices).
     * */
    public void setSprings(int[] springs) {
        this.springs = springs.clone();
    }

    /** @return The local x of a point index. */
    public int indexX(int index) {
        return index / (sizeY * sizeZ);
    }

    /** @return The local y of a point index. */
    public int indexY(int index) {
        return (index / sizeZ) % sizeY;
    }

    /** @return The local z of a point index. */
    public int indexZ(int index) {
        return index % sizeZ;
    }

    /**
     * Copies a run of water along Z, starting at local (x, y, z).
     * */
    public void copyWater(int x, int y, int z, int count, short[] destination, int offset) {
        if (water == null) {
            Arrays.fill(destination, offset, offset + count, (short) uniformWater);
        } else {
            System.arraycopy(water, index(x, y, z), destination, offset, count);
        }
    }

    /**
     * Drops the material, light and water arrays if all their points are equal.
     * */
    public void compact() {
        if (material != null && allEqual(material)) {
            uniformMaterial = material[0] & 0xFF;
            material = null;
        }
        if (water != null && allEqual(water)) {
            uniformWater = water[0];
            water = null;
        }
        if (light != null && allEqual(light)) {
            uniformLight = light[0] & 0xFFFF;
            light = null;
        }
    }

    private static boolean allEqual(byte[] values) {
        byte first = values[0];
        for (byte value : values) {
            if (value != first) {
                return false;
            }
        }
        return true;
    }

    private static boolean allEqual(short[] values) {
        short first = values[0];
        for (short value : values) {
            if (value != first) {
                return false;
            }
        }
        return true;
    }

    public boolean isUniformMaterial() {
        return material == null;
    }

    public boolean isUniformLight() {
        return light == null;
    }

    /**
     * Copies a run of raw (encoded) densities along Z, starting at local (x, y, z).
     * */
    public void copyDensity(int x, int y, int z, int count, short[] destination, int offset) {
        System.arraycopy(density, index(x, y, z), destination, offset, count);
    }

    /**
     * Copies a run of material ids along Z, starting at local (x, y, z).
     * */
    public void copyMaterial(int x, int y, int z, int count, byte[] destination, int offset) {
        if (material == null) {
            Arrays.fill(destination, offset, offset + count, (byte) uniformMaterial);
        } else {
            System.arraycopy(material, index(x, y, z), destination, offset, count);
        }
    }

    /**
     * Copies a run of packed light along Z, starting at local (x, y, z).
     * */
    public void copyLight(int x, int y, int z, int count, short[] destination, int offset) {
        if (light == null) {
            Arrays.fill(destination, offset, offset + count, (short) uniformLight);
        } else {
            System.arraycopy(light, index(x, y, z), destination, offset, count);
        }
    }

    // --- Raw access by array index (see index(x, y, z)), for serialization

    /**
     * @return The number of points.
     * */
    public int volume() {
        return density.length;
    }

    public short getRawDensity(int index) {
        return density[index];
    }

    public void setRawDensity(int index, short value) {
        density[index] = value;
    }

    public int getMaterialAt(int index) {
        return material == null ? uniformMaterial : material[index] & 0xFF;
    }

    /**
     * @return The material every point has, or -1 if they differ (the section stores an array).
     * */
    public int getUniformMaterial() {
        return material == null ? uniformMaterial : -1;
    }

    /**
     * Replaces every material with an array (one id per point, by index), taking ownership of it.
     * */
    public void setMaterials(byte[] materials) {
        if (materials.length != density.length) {
            throw new IllegalArgumentException("Expected " + density.length + " materials, got " + materials.length);
        }
        this.material = materials;
    }

    /**
     * @return A deep copy: densities, materials and light.
     * */
    public TerrainChunkData copy() {
        TerrainChunkData copy = new TerrainChunkData(sizeX, sizeY, sizeZ);
        System.arraycopy(density, 0, copy.density, 0, density.length);
        copy.material = material == null ? null : material.clone();
        copy.uniformMaterial = uniformMaterial;
        copy.light = light == null ? null : light.clone();
        copy.uniformLight = uniformLight;
        copy.water = water == null ? null : water.clone();
        copy.uniformWater = uniformWater;
        copy.springs = springs.clone();
        return copy;
    }

    /**
     * @return True if every raw density equals the other's, and every material and light.
     * */
    public boolean contentEquals(TerrainChunkData other) {
        if (sizeX != other.sizeX || sizeY != other.sizeY || sizeZ != other.sizeZ
                || !Arrays.equals(density, other.density) || !Arrays.equals(springs, other.springs)) {
            return false;
        }
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    if (getMaterial(x, y, z) != other.getMaterial(x, y, z)
                            || getLight(x, y, z) != other.getLight(x, y, z)
                            || getWater(x, y, z) != other.getWater(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * @return The bytes held by this section's arrays.
     * */
    public long estimatedBytes() {
        return density.length * 2L + (material == null ? 0 : material.length) + (light == null ? 0 : light.length * 2L)
                + (water == null ? 0 : water.length * 2L) + springs.length * 4L;
    }

    public static short encodeDensity(float value) {
        float clamped = Math.max(-MAX_DENSITY, Math.min(MAX_DENSITY, value));
        return (short) Math.round(clamped * DENSITY_SCALE);
    }

    public static float decodeDensity(short value) {
        return value / DENSITY_SCALE;
    }

    public int getSizeX() {
        return sizeX;
    }

    public int getSizeY() {
        return sizeY;
    }

    public int getSizeZ() {
        return sizeZ;
    }
}
