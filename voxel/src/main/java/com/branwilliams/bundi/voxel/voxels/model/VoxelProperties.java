package com.branwilliams.bundi.voxel.voxels.model;

import com.branwilliams.bundi.voxel.voxels.VoxelFace;

import java.util.Map;


/**
 * @author Brandon
 * @since July 21, 2019
 */
public class VoxelProperties {

    private Map<VoxelFace, VoxelFaceTexture> faces;

    private boolean opaque;

    private int light;

    private int renderMode;

    private boolean collideable;

    public VoxelProperties(Map<VoxelFace, VoxelFaceTexture> faces, boolean opaque, int light, int renderMode,
                           boolean collideable) {
        this.faces = faces;
        this.opaque = opaque;
        this.light = light;
        this.renderMode = renderMode;
        this.collideable = collideable;
    }

    public Map<VoxelFace, VoxelFaceTexture> getFaces() {
        return faces;
    }

    public boolean isOpaque() {
        return opaque;
    }

    public int getLight() {
        return light;
    }

    public int getRenderMode() {
        return renderMode;
    }

    public boolean isCollideable() {
        return collideable;
    }

    public VoxelFaceTexture getTexturePath(VoxelFace voxelFace) {
        return faces.get(voxelFace);
    }

    @Override
    public String toString() {
        return "VoxelProperties{" +
                "faces=" + faces +
                ", opaque=" + opaque +
                ", light=" + light +
                ", renderMode=" + renderMode +
                ", collideable=" + collideable +
                '}';
    }
}
