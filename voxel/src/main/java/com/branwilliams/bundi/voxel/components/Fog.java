package com.branwilliams.bundi.voxel.components;

import org.joml.Vector4f;

public class Fog {

    private float heightFactor;

    private float density;

    private Vector4f color;

    public Fog(float density) {
        this(density, new Vector4f(1), 0.5F);
    }

    public Fog(float density, Vector4f color, float heightFactor) {
        this.density = density;
        this.color = color;
        this.heightFactor = heightFactor;
    }

    public float getHeightFactor() {
        return heightFactor;
    }

    public void setHeightFactor(float heightFactor) {
        this.heightFactor = heightFactor;
    }

    public float getDensity() {
        return density;
    }

    public void setDensity(float density) {
        this.density = density;
    }

    public Vector4f getColor() {
        return color;
    }

    public void setColor(Vector4f color) {
        this.color = color;
    }

}