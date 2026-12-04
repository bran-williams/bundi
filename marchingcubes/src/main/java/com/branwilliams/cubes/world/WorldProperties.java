package com.branwilliams.cubes.world;

import org.joml.Vector3i;

import static com.branwilliams.bundi.engine.util.Mathf.getTwosPower;
import static com.branwilliams.bundi.engine.util.Mathf.isPowerOfTwo;

/**
 * The shape of a world: an unbounded XZ grid of columns, each a stack of {@link #getHeightInSections()} sections of
 * {@link #getSectionDimensions()} grid points.
 * <br/><br/>
 * Section sizes are powers of two, so grid coordinates convert to section and local coordinates with arithmetic
 * shifts and masks, which are correct for negative coordinates.
 *
 * @author Brandon
 * @since January 26, 2020
 */
public class WorldProperties {

    private final int heightInSections;

    private final Vector3i sectionDimensions;

    private final float cubeSize;

    private float isoLevel;

    private final int shiftX;

    private final int shiftY;

    private final int shiftZ;

    /**
     * @param heightInSections How many sections each column holds.
     * @param sectionDimensions The size of each section in grid points. Each must be a power of two.
     * @param cubeSize The size of a grid cell in world units.
     * @param isoLevel Densities at or above this are solid.
     * */
    public WorldProperties(int heightInSections, Vector3i sectionDimensions, float cubeSize, float isoLevel) {
        if (heightInSections < 1) {
            throw new IllegalArgumentException("A column needs at least one section");
        }
        if (!isPowerOfTwo(sectionDimensions.x) || !isPowerOfTwo(sectionDimensions.y)
                || !isPowerOfTwo(sectionDimensions.z)) {
            throw new IllegalArgumentException("Section dimensions must be powers of two: " + sectionDimensions);
        }
        this.heightInSections = heightInSections;
        this.sectionDimensions = new Vector3i(sectionDimensions);
        this.cubeSize = cubeSize;
        this.isoLevel = isoLevel;
        this.shiftX = getTwosPower(sectionDimensions.x);
        this.shiftY = getTwosPower(sectionDimensions.y);
        this.shiftZ = getTwosPower(sectionDimensions.z);
    }

    public int getHeightInSections() {
        return heightInSections;
    }

    /**
     * @return The size of a section in grid points. Don't modify it.
     * */
    public Vector3i getSectionDimensions() {
        return sectionDimensions;
    }

    /**
     * @return The number of grid points in a column, bottom to top.
     * */
    public int getWorldHeight() {
        return heightInSections * sectionDimensions.y;
    }

    public float getCubeSize() {
        return cubeSize;
    }

    public float getIsoLevel() {
        return isoLevel;
    }

    public void setIsoLevel(float isoLevel) {
        this.isoLevel = isoLevel;
    }

    /** @return The section (or column) containing a grid X coordinate. */
    public int sectionX(int gridX) {
        return gridX >> shiftX;
    }

    public int sectionY(int gridY) {
        return gridY >> shiftY;
    }

    public int sectionZ(int gridZ) {
        return gridZ >> shiftZ;
    }

    /** @return A grid X coordinate within its section, 0 to the section width - 1. */
    public int localX(int gridX) {
        return gridX & (sectionDimensions.x - 1);
    }

    public int localY(int gridY) {
        return gridY & (sectionDimensions.y - 1);
    }

    public int localZ(int gridZ) {
        return gridZ & (sectionDimensions.z - 1);
    }

    public int getShiftX() {
        return shiftX;
    }

    public int getShiftY() {
        return shiftY;
    }

    public int getShiftZ() {
        return shiftZ;
    }

    @Override
    public String toString() {
        return "WorldProperties{" +
                "heightInSections=" + heightInSections +
                ", sectionDimensions=" + sectionDimensions +
                ", cubeSize=" + cubeSize +
                ", isoLevel=" + isoLevel +
                '}';
    }
}
