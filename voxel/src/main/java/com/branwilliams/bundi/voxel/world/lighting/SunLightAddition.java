package com.branwilliams.bundi.voxel.world.lighting;

import org.joml.Vector3i;

public class SunLightAddition {

    private Vector3i pos;

    public SunLightAddition(Vector3i pos) {
        this.pos = pos;
    }

    public Vector3i getPos() {
        return pos;
    }

    public void setPos(Vector3i pos) {
        this.pos = pos;
    }
}
