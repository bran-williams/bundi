package com.branwilliams.bundi.voxel.voxels;

import com.branwilliams.bundi.voxel.math.AABB;
import org.joml.Vector3f;

import static com.branwilliams.bundi.voxel.VoxelConstants.*;

/**
 * @author Brandon
 * @since July 21, 2019
 */
public class Voxel {

    public final VoxelIdentifier id;

    private boolean opaque;

    private int light;

    private int renderMode;

    private boolean collideable;

    public Voxel(VoxelIdentifier id) {
        this(id, true);
    }

    public Voxel(VoxelIdentifier id, boolean opaque) {
        this(id, opaque, ZERO_LIGHT, RENDER_MODE_CUBE, true);
    }

    public Voxel(VoxelIdentifier id, boolean opaque, int light, int renderMode, boolean collideable) {
        this.id = id;
        this.opaque = opaque;
        this.light = light;
        this.renderMode = renderMode;
        this.collideable = collideable;
    }

    public AABB getBoundingBox(Vector3f position) {
        return new AABB(position.x, position.y, position.z, position.x + CUBE_SIZE,
                position.y + CUBE_SIZE,
                position. z + CUBE_SIZE);
    }

    public AABB getBoundingBox(int x, int y, int z) {
        return new AABB(x, y, z, x + CUBE_SIZE,
                y + CUBE_SIZE,
                z + CUBE_SIZE);
    }

    /**
     * @return True if this voxel should render the provided face, given the adjacent voxel.
     * */
    public boolean shouldRenderFace(Voxel adjacentVoxel, VoxelFace face) {
        return Voxel.isAir(adjacentVoxel) || !adjacentVoxel.isOpaque();
    }

    /**
     * @return True if this voxel should allow collisions.
     * */
    public boolean isCollideable() {
        return collideable;
    }

    /**
     * @return True if this voxel's light value is greater than zero.
     * */
    public boolean emitsLight() {
        return getLight() > ZERO_LIGHT;
    }

    /**
     * This is the light value emitted by this voxel in the following format:
     * <pre>
     *     int color = 0x00SRGB;
     * </pre>
     *
     *
     * where the 4-bit nibbles r, g, and b are the red, green, and blue color channels with range 0 ~ 15.
     *
     * @return The light value emitted by this voxel.
     * */
    public int getLight() {
        return light;
    }

    /**
     * @return True if this voxel is considered opaque and light should not propagate through.
     * */
    public boolean isOpaque() {
        return opaque;
    }

    /**
     * The way each face is created for this voxel.
     *
     * See:
     * {@link com.branwilliams.bundi.voxel.VoxelConstants#RENDER_MODE_CUBE}
     * {@link com.branwilliams.bundi.voxel.VoxelConstants#RENDER_MODE_FLOWER}
     * */
    public int getRenderMode() {
        return renderMode;
    }

    /**
     * @return True if this voxel represents air.
     * */
    public boolean isAir() {
        return isAir(this);
    }

    /**
     * @return True if a voxel represents air.
     * */
    public static boolean isAir(Voxel voxel) {
        return voxel == null || voxel.id.equals(VoxelIdentifiers.AIR);
    }

    @Override
    public String toString() {
        return "Voxel{" +
                "id=" + id +
                ", opaque=" + opaque +
                '}';
    }
}
