package com.branwilliams.cubes.world;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.terrain.TerrainChunkData;

import com.branwilliams.cubes.water.WaterMotion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A snapshot of the grid points a section's mesh reads: density, material and light, copied out of the section and
 * its neighbors. Captured on the main thread ({@link #capture}); polygonized on a worker, which needs nothing else.
 * <br/><br/>
 * A section's cells are [0, size) on each axis, plus one layer below the bottom section so the surface closes at the
 * world's floor. Cell i reads points i and i + 1, and gradients one point further on each side, so the snapshot
 * holds points from -1 to size + 1: 35 per axis for 32-point sections, about 43,000 in all.
 * <br/><br/>
 * Points without data (in columns that aren't loaded, or below the world) are empty air with no light; points above
 * the world are air with full sky light.
 */
public final class SectionField {

    private final TerrainSection section;

    private final int editVersion;

    private final int minCellY;

    private final int cellsX;

    private final int cellsY;

    private final int cellsZ;

    /** The section-local coordinates of sample (0, 0, 0). */
    private final int startX;

    private final int startY;

    private final int startZ;

    private final int sizeX;

    private final int sizeY;

    private final int sizeZ;

    private final short[] density;

    private final byte[] material;

    private final short[] light;

    private final short[] water;

    private final int waterVersion;

    /** True if any copied point holds water. */
    private boolean hasWater;

    /** Packed velocities of moving points (see {@link WaterMotion}); null if nothing in the snapshot moves. */
    private int[] velocity;

    /** Recent impacts in the snapshot: section-local x, y, z and strength (0 to 255), four ints each. */
    private int[] impacts = new int[0];

    /**
     * Drawing states with hysteresis (see {@link WaterMotion#stateAt}) for the points near a threshold, by sample
     * index; 0 elsewhere. Null if none.
     * */
    private byte[] states;

    /**
     * Per sample column (x, z): the level of a water run that continues above the snapshot's top row, read from the
     * world, or NaN where the top row's point isn't the bottom of such a run.
     * */
    private float[] levelsAbove;

    /**
     * Per sample column (x, z): how many cells water falling through the snapshot's top row has already fallen
     * above it, read from the world, so a stream's aeration carries on across sections. 0 where it doesn't fall.
     * */
    private byte[] fallAbove;

    /** The farthest fall counted above a snapshot, in cells. */
    public static final int MAX_FALL_ABOVE = 64;

    /**
     * Per sample column (x, z), read from the world: whether the snapshot's bottom row falls ({@link #FALLS_UNDER}:
     * the snapshot alone can't tell, with nothing under it), and whether water falling through its top row
     * ({@link #HANGS_ABOVE}) or bottom row ({@link #HANGS_BELOW}) carries on outside it to somewhere it hangs in the
     * open, away from any wall. Null if none of these.
     * */
    private byte[] hangsOutside;

    public static final int HANGS_ABOVE = 1, HANGS_BELOW = 2, FALLS_UNDER = 4;

    private final float isoLevel;

    private final float cubeSize;

    private final int defaultMaterial;

    private SectionField(TerrainSection section, int minCellY, int cellsX, int cellsY, int cellsZ, float isoLevel,
                         float cubeSize, int defaultMaterial) {
        this.section = section;
        this.editVersion = section.getEditVersion();
        this.waterVersion = section.getWaterVersion();
        this.minCellY = minCellY;
        this.cellsX = cellsX;
        this.cellsY = cellsY;
        this.cellsZ = cellsZ;
        this.startX = -1;
        this.startY = minCellY - 1;
        this.startZ = -1;
        this.sizeX = cellsX + 3;
        this.sizeY = cellsY - minCellY + 3;
        this.sizeZ = cellsZ + 3;
        int volume = sizeX * sizeY * sizeZ;
        this.density = new short[volume];
        this.material = new byte[volume];
        this.light = new short[volume];
        this.water = new short[volume];
        this.isoLevel = isoLevel;
        this.cubeSize = cubeSize;
        this.defaultMaterial = defaultMaterial;
    }

    /**
     * Copies the points the section's mesh reads, array to array from the section and its up to 26 neighbors.
     * */
    public static SectionField capture(MarchingCubeWorld world, TerrainSection section) {
        WorldProperties properties = world.getWorldProperties();
        int cellsX = properties.getSectionDimensions().x;
        int cellsY = properties.getSectionDimensions().y;
        int cellsZ = properties.getSectionDimensions().z;
        int minCellY = section.getSectionY() == 0 ? -1 : 0;
        SectionField field = new SectionField(section, minCellY, cellsX, cellsY, cellsZ, world.getIsoLevel(),
                world.getCubeSize(), world.getDefaultMaterial());
        field.fillOutside(world);

        int columnX = section.getColumn().getPos().x();
        int columnZ = section.getColumn().getPos().z();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkColumn column = world.getColumn(columnX + dx, columnZ + dz);
                if (column == null || !column.hasData()) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    TerrainSection source = column.getSection(section.getSectionY() + dy);
                    if (source != null) {
                        field.copyFrom(source.getData(), dx * cellsX, dy * cellsY, dz * cellsZ);
                    }
                }
            }
        }
        if (world.getWater() != null && field.hasWater) {
            field.copyMotion(world.getWater().getMotion());
        }
        if (field.hasWater) {
            field.readLevelsAbove(world);
            field.readFallAbove(world);
        }
        return field;
    }

    /**
     * For each sample column whose top point holds still water, follows the run up through the world to its top, so
     * the mesher knows its level even when the top is in another section.
     * */
    private void readLevelsAbove(MarchingCubeWorld world) {
        levelsAbove = new float[sizeX * sizeZ];
        Arrays.fill(levelsAbove, Float.NaN);
        int topY = startY + sizeY - 1;
        int originX = section.getOriginX(), originY = section.getOriginY(), originZ = section.getOriginZ();
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int lx = startX + x, lz = startZ + z;
                if (!isPool(lx, topY, lz)) {
                    continue;
                }
                int gx = originX + lx, gz = originZ + lz;
                int gy = originY + topY;
                int top = gy;
                // The run goes on while the next point up is wet and still: it isn't still if this point holds less
                // than half a cell (water above it would be falling).
                while (top + 1 < world.getWorldProperties().getWorldHeight() && world.isWaterOpen(gx, top + 1, gz)
                        && world.getWater(gx, top + 1, gz) > 0
                        && world.getWater(gx, top, gz) >= TerrainChunkData.WATER_FULL / 2) {
                    // Water where a fall lands isn't part of the pool (see the mesher's landing test).
                    if (fallsInWorld(world, gx, top + 2, gz) && hangsInWorld(world, gx, top + 2, gz)
                            && (world.getWater(gx, top + 1, gz) < TerrainChunkData.WATER_FULL / 2
                            || lowerAround(world, gx, top + 1, gz) >= 3)) {
                        break;
                    }
                    top++;
                }
                int amount = world.getWater(gx, top, gz);
                levelsAbove[x * sizeZ + z] = (top - originY) - 0.5F + Math.min(1F, amount / (float) TerrainChunkData.WATER_FULL);
            }
        }
    }

    /**
     * For each sample column whose top point is falling, counts the falling points above it in the world (up to
     * {@link #MAX_FALL_ABOVE}): how far the stream has already fallen when it enters the snapshot.
     * */
    private void readFallAbove(MarchingCubeWorld world) {
        int topY = startY + sizeY - 1;
        int originX = section.getOriginX(), originY = section.getOriginY(), originZ = section.getOriginZ();
        int worldHeight = world.getWorldProperties().getWorldHeight();
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int lx = startX + x, lz = startZ + z;
                if (!isFalling(lx, topY, lz)) {
                    continue;
                }
                int gx = originX + lx, gz = originZ + lz;
                int count = 0;
                // (Not counting the run's top, where it comes off the ground: see the mesher.)
                boolean hangs = false, pending = false;
                for (int gy = originY + topY + 1; gy < worldHeight && count < MAX_FALL_ABOVE; gy++) {
                    if (!fallsInWorld(world, gx, gy, gz)) {
                        break;
                    }
                    hangs |= pending;
                    pending = hangsInWorld(world, gx, gy, gz);
                    count++;
                }
                if (count > 0) {
                    if (fallAbove == null) {
                        fallAbove = new byte[sizeX * sizeZ];
                    }
                    fallAbove[x * sizeZ + z] = (byte) count;
                }
                if (hangs) {
                    markHangs(x, z, HANGS_ABOVE);
                }
            }
        }
        // And down from the bottom row, which the snapshot can't tell falls (it has nothing under it): from the world.
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int lx = startX + x, lz = startZ + z;
                int gx = originX + lx, gz = originZ + lz, bottom = originY + startY;
                if (!fallsInWorld(world, gx, bottom, gz) || !world.isWaterOpen(gx, bottom - 2, gz)) {
                    continue;
                }
                markHangs(x, z, FALLS_UNDER);
                for (int gy = bottom, count = 0; gy > 0 && count < MAX_FALL_ABOVE; gy--, count++) {
                    if (!fallsInWorld(world, gx, gy, gz)) {
                        // Where it lands: water clear of the walls counts too (see the mesher).
                        if (world.isWaterOpen(gx, gy, gz) && world.getWater(gx, gy, gz) > 0
                                && hangsInWorld(world, gx, gy, gz)) {
                            markHangs(x, z, HANGS_BELOW);
                        }
                        break;
                    }
                    if (hangsInWorld(world, gx, gy, gz)) {
                        markHangs(x, z, HANGS_BELOW);
                        break;
                    }
                }
            }
        }
    }

    /** @return How many of a world point's four sides are open and hold less than half a cell. */
    private static int lowerAround(MarchingCubeWorld world, int gx, int gy, int gz) {
        int lower = 0;
        for (int side = 0; side < 4; side++) {
            int x = gx + (side == 0 ? 1 : side == 1 ? -1 : 0), z = gz + (side == 2 ? 1 : side == 3 ? -1 : 0);
            if (world.isWaterOpen(x, gy, z) && world.getWater(x, gy, z) < TerrainChunkData.WATER_FULL / 2) {
                lower++;
            }
        }
        return lower;
    }

    private void markHangs(int x, int z, int flag) {
        if (hangsOutside == null) {
            hangsOutside = new byte[sizeX * sizeZ];
        }
        hangsOutside[x * sizeZ + z] |= (byte) flag;
    }

    /** @return True if a world point is falling: open and wet, over open space holding less than half a cell. */
    private static boolean fallsInWorld(MarchingCubeWorld world, int gx, int gy, int gz) {
        return world.isWaterOpen(gx, gy, gz) && world.getWater(gx, gy, gz) > 0 && world.isWaterOpen(gx, gy - 1, gz)
                && world.getWater(gx, gy - 1, gz) < TerrainChunkData.WATER_FULL / 2;
    }

    /**
     * @return True if a world point hangs in the open: no ground beside it, level with it or a cell lower (the
     * mesher's test for water falling clear of any wall).
     * */
    private static boolean hangsInWorld(MarchingCubeWorld world, int gx, int gy, int gz) {
        for (int dy = -1; dy <= 0; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && !world.isWaterOpen(gx + dx, gy + dy, gz + dz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * @return Whether the snapshot's bottom row falls in this column ({@link #FALLS_UNDER}), and whether water
     * falling through it carries on outside the snapshot to where it hangs in the open ({@link #HANGS_ABOVE},
     * {@link #HANGS_BELOW}); 0 if none.
     * */
    public int hangsOutside(int localX, int localZ) {
        return hangsOutside == null ? 0 : hangsOutside[(localX - startX) * sizeZ + (localZ - startZ)];
    }

    /**
     * Copies the velocities of moving points in the snapshot, and the impacts within reach of it. Both are sparse, so
     * this walks them rather than the snapshot.
     * */
    private void copyMotion(WaterMotion motion) {
        int originX = section.getOriginX(), originY = section.getOriginY(), originZ = section.getOriginZ();
        // The amounts the mesh shows, easing toward the real ones.
        motion.forEachShown((key, amount) -> {
            int lx = GridKey.x(key) - originX, ly = GridKey.y(key) - originY, lz = GridKey.z(key) - originZ;
            if (contains(lx, ly, lz)) {
                water[sampleIndex(lx, ly, lz)] = (short) Math.max(0, Math.min(Short.MAX_VALUE, amount));
            }
        });
        // States for the points near a threshold: thin water on the ground, and water over half-full water.
        for (int x = 0; x < sizeX; x++) {
            for (int y = 1; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    int i = index(x, y, z);
                    int amount = water[i];
                    if (amount <= 0) {
                        continue;
                    }
                    int below = water[index(x, y - 1, z)];
                    boolean thin = amount < TerrainChunkData.WATER_FULL / 2;
                    boolean nearFalling = below >= WaterMotion.START_FALLING && below <= WaterMotion.STOP_FALLING;
                    if (!thin && !nearFalling) {
                        continue;
                    }
                    int state = motion.stateAt(originX + startX + x, originY + startY + y, originZ + startZ + z);
                    if (state != 0) {
                        if (states == null) {
                            states = new byte[water.length];
                        }
                        states[i] = (byte) state;
                    }
                }
            }
        }
        motion.forEachVelocity((key, packed) -> {
            int lx = GridKey.x(key) - originX, ly = GridKey.y(key) - originY, lz = GridKey.z(key) - originZ;
            if (contains(lx, ly, lz)) {
                if (velocity == null) {
                    velocity = new int[water.length];
                }
                velocity[sampleIndex(lx, ly, lz)] = packed;
            }
        });
        List<Integer> found = new ArrayList<>();
        motion.forEachImpact((key, strength) -> {
            int lx = GridKey.x(key) - originX, ly = GridKey.y(key) - originY, lz = GridKey.z(key) - originZ;
            int reach = IMPACT_REACH + 1;
            if (lx >= startX - reach && lx < startX + sizeX + reach && ly >= startY - reach
                    && ly < startY + sizeY + reach && lz >= startZ - reach && lz < startZ + sizeZ + reach) {
                found.add(lx);
                found.add(ly);
                found.add(lz);
                found.add(strength);
            }
        });
        impacts = found.stream().mapToInt(Integer::intValue).toArray();
    }

    /** How far an impact's foam reaches, in cells. */
    public static final int IMPACT_REACH = 2;

    /**
     * Fills every sample as if it had no data: air, dark inside the world and full sky above it.
     * */
    private void fillOutside(MarchingCubeWorld world) {
        Arrays.fill(density, TerrainChunkData.encodeDensity(MarchingCubeWorld.outsideDensity(isoLevel)));
        int worldHeight = world.getWorldProperties().getWorldHeight();
        int originY = section.getOriginY();
        for (int y = 0; y < sizeY; y++) {
            if (originY + startY + y >= worldHeight) {
                for (int x = 0; x < sizeX; x++) {
                    int row = index(x, y, 0);
                    Arrays.fill(light, row, row + sizeZ, (short) PackedLight.FULL_SKY);
                }
            }
        }
    }

    /**
     * Copies the overlap with a neighboring section whose first point is at the given section-local coordinates.
     * */
    private void copyFrom(TerrainChunkData data, int offsetX, int offsetY, int offsetZ) {
        int loX = Math.max(startX, offsetX), hiX = Math.min(startX + sizeX, offsetX + data.getSizeX());
        int loY = Math.max(startY, offsetY), hiY = Math.min(startY + sizeY, offsetY + data.getSizeY());
        int loZ = Math.max(startZ, offsetZ), hiZ = Math.min(startZ + sizeZ, offsetZ + data.getSizeZ());
        if (loX >= hiX || loY >= hiY || loZ >= hiZ) {
            return;
        }
        int count = hiZ - loZ;
        hasWater |= !data.isDry();
        for (int x = loX; x < hiX; x++) {
            for (int y = loY; y < hiY; y++) {
                int target = index(x - startX, y - startY, loZ - startZ);
                int sourceX = x - offsetX, sourceY = y - offsetY, sourceZ = loZ - offsetZ;
                data.copyDensity(sourceX, sourceY, sourceZ, count, density, target);
                data.copyMaterial(sourceX, sourceY, sourceZ, count, material, target);
                data.copyLight(sourceX, sourceY, sourceZ, count, light, target);
                data.copyWater(sourceX, sourceY, sourceZ, count, water, target);
            }
        }
    }

    private int index(int sampleX, int sampleY, int sampleZ) {
        return (sampleX * sizeY + sampleY) * sizeZ + sampleZ;
    }

    private int sampleIndex(int localX, int localY, int localZ) {
        return index(localX - startX, localY - startY, localZ - startZ);
    }

    /**
     * @return The density at section-local grid coordinates, from -1 to size + 1 (and one lower for the bottom
     * section).
     * */
    public float density(int localX, int localY, int localZ) {
        return TerrainChunkData.decodeDensity(density[sampleIndex(localX, localY, localZ)]);
    }

    /**
     * @return The material of a solid point, falling back to the world's default material if it has none.
     * */
    public int solidMaterial(int localX, int localY, int localZ) {
        int id = material[sampleIndex(localX, localY, localZ)] & 0xFF;
        return id == TerrainChunkData.AIR ? defaultMaterial : id;
    }

    /**
     * @return The packed light at section-local grid coordinates.
     * */
    public int light(int localX, int localY, int localZ) {
        return light[sampleIndex(localX, localY, localZ)] & 0xFFFF;
    }

    /**
     * @return The water at section-local grid coordinates.
     * */
    public int water(int localX, int localY, int localZ) {
        return water[sampleIndex(localX, localY, localZ)];
    }

    /**
     * @return The packed velocity at section-local grid coordinates (see {@link WaterMotion}), 0 if still.
     * */
    public int velocity(int localX, int localY, int localZ) {
        return velocity == null ? 0 : velocity[sampleIndex(localX, localY, localZ)];
    }

    /**
     * @return Recent impacts near the snapshot: section-local x, y, z and strength (0 to 255), four ints each.
     * */
    public int[] getImpacts() {
        return impacts;
    }

    /**
     * @return True if the point holds still water: it is open and wet, and not falling (the point below isn't open
     * space holding less than half a cell). Points on the bottom row, whose point below isn't in the snapshot, count
     * as not falling.
     * */
    public boolean isPool(int localX, int localY, int localZ) {
        if (!isOpen(localX, localY, localZ) || water(localX, localY, localZ) <= 0) {
            return false;
        }
        return !contains(localX, localY - 1, localZ) || !fallingAt(localX, localY, localZ);
    }

    /**
     * @return True if a wet open point (with the point below in the snapshot) counts as falling: from its drawing
     * state if it has one (with hysteresis), else from the water below.
     * */
    private boolean fallingAt(int localX, int localY, int localZ) {
        int state = state(localX, localY, localZ);
        if ((state & WaterMotion.KNOWN) != 0) {
            return (state & WaterMotion.FALLING) != 0 && isOpen(localX, localY - 1, localZ);
        }
        return isFallingOnto(localX, localY - 1, localZ);
    }

    /**
     * @return The point's drawing state (see {@link WaterMotion#stateAt}), 0 if none.
     * */
    public int state(int localX, int localY, int localZ) {
        return states == null || !contains(localX, localY, localZ) ? 0
                : states[sampleIndex(localX, localY, localZ)];
    }

    /**
     * @return True if the point holds water and is falling: open, wet, with open space below holding less than half
     * a cell.
     * */
    public boolean isFalling(int localX, int localY, int localZ) {
        return isOpen(localX, localY, localZ) && water(localX, localY, localZ) > 0
                && contains(localX, localY - 1, localZ) && fallingAt(localX, localY, localZ);
    }

    private boolean isFallingOnto(int localX, int belowY, int localZ) {
        return isOpen(localX, belowY, localZ) && water(localX, belowY, localZ) < TerrainChunkData.WATER_FULL / 2;
    }

    /**
     * @return The level (section-local y) of a still-water run that continues above the snapshot's top row, or NaN.
     * */
    public float levelAbove(int localX, int localZ) {
        return levelsAbove == null ? Float.NaN : levelsAbove[(localX - startX) * sizeZ + (localZ - startZ)];
    }

    /**
     * @return How many cells water falling through the snapshot's top row at this column has fallen above it, 0 if
     * none.
     * */
    public int fallAbove(int localX, int localZ) {
        return fallAbove == null ? 0 : fallAbove[(localX - startX) * sizeZ + (localZ - startZ)];
    }

    /** @return The first sample's section-local x (the snapshot runs from here for {@link #getSampleSizeX()}). */
    public int getStartX() {
        return startX;
    }

    public int getStartY() {
        return startY;
    }

    public int getStartZ() {
        return startZ;
    }

    public int getSampleSizeX() {
        return sizeX;
    }

    public int getSampleSizeY() {
        return sizeY;
    }

    public int getSampleSizeZ() {
        return sizeZ;
    }

    /**
     * @return True if the point is empty (can hold water).
     * */
    public boolean isOpen(int localX, int localY, int localZ) {
        return density(localX, localY, localZ) < isoLevel;
    }

    /**
     * @return True if the coordinates are inside the snapshot.
     * */
    public boolean contains(int localX, int localY, int localZ) {
        return localX >= startX && localX < startX + sizeX && localY >= startY && localY < startY + sizeY
                && localZ >= startZ && localZ < startZ + sizeZ;
    }

    /**
     * @return True if any point in the snapshot holds water.
     * */
    public boolean hasWater() {
        return hasWater;
    }

    /**
     * @return The section's water version when the snapshot was taken.
     * */
    public int getWaterVersion() {
        return waterVersion;
    }

    /**
     * @return The section the snapshot was taken of. Workers don't touch it; it identifies where the result goes.
     * */
    public TerrainSection getSection() {
        return section;
    }

    /**
     * @return The section's edit version when the snapshot was taken.
     * */
    public int getEditVersion() {
        return editVersion;
    }

    /**
     * @return The first cell on the Y axis: -1 for the bottom section, which closes the world's floor, else 0.
     * */
    public int getMinCellY() {
        return minCellY;
    }

    public int getCellsX() {
        return cellsX;
    }

    public int getCellsY() {
        return cellsY;
    }

    public int getCellsZ() {
        return cellsZ;
    }

    public float getIsoLevel() {
        return isoLevel;
    }

    public float getCubeSize() {
        return cubeSize;
    }

    /**
     * @return The bytes the snapshot holds.
     * */
    public int estimatedBytes() {
        return density.length * 7;
    }
}
