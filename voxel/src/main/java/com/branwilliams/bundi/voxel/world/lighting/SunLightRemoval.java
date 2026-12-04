package com.branwilliams.bundi.voxel.world.lighting;

import org.joml.Vector3i;

public class SunLightRemoval {

    private Vector3i pos;

    private int value;

    public SunLightRemoval(Vector3i pos, int value) {
        this.pos = pos;
        this.value = value;
    }

    public Vector3i getPos() {
        return pos;
    }

    public void setPos(Vector3i pos) {
        this.pos = pos;
    }

    public int getValue() {
        return value;
    }

    public void setValue(int value) {
        this.value = value;
    }
}
