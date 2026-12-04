package com.branwilliams.bundi.engine.shader;

import org.joml.Vector3f;

/**
 * Represents a directional light. It has no position, just a direction.
 * <br/><br/>
 * The modular shading system uses {@link #getColor()} and {@link #getIntensity()}; their product is the light's
 * radiance. The ambient/diffuse/specular values are kept for hand-written shaders. A light built with them uses its
 * diffuse color as its color, and its ambient color contributes to {@link Environment#getAmbient()}.
 * <br/>
 * Created by Brandon Williams on 12/27/2017.
 */
public class DirectionalLight {

    private Vector3f direction;

    private Vector3f ambient;

    private Vector3f diffuse;

    private Vector3f specular;

    /** Nullable so lights loaded from json without a color fall back to the diffuse color. */
    private Vector3f color;

    /** Nullable so lights loaded from json without an intensity default to 1. */
    private Float intensity;

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public DirectionalLight(Vector3f direction, Vector3f ambient, Vector3f diffuse, Vector3f specular) {
        this.direction = direction;
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;
    }

    /**
     * @param direction The direction the light travels.
     * @param color The light's color.
     * @param intensity Multiplies the color to give the light's radiance.
     * */
    public DirectionalLight(Vector3f direction, Vector3f color, float intensity) {
        this.direction = direction;
        this.color = color;
        this.intensity = intensity;
    }

    /**
     * @return The light's color, or its diffuse color if no color was set.
     * */
    public Vector3f getColor() {
        return color != null ? color : diffuse;
    }

    public void setColor(Vector3f color) {
        this.color = color;
    }

    /**
     * @return The intensity, 1 if none was set.
     * */
    public float getIntensity() {
        return intensity != null ? intensity : 1F;
    }

    public void setIntensity(float intensity) {
        this.intensity = intensity;
    }

    /**
     * @return color * intensity, written into the destination.
     * */
    public Vector3f getRadiance(Vector3f dest) {
        return getColor().mul(getIntensity(), dest);
    }

    public Vector3f getDirection() {
        return direction;
    }

    public void setDirection(Vector3f direction) {
        this.direction = direction;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public Vector3f getAmbient() {
        return ambient;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public void setAmbient(Vector3f ambient) {
        this.ambient = ambient;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public Vector3f getDiffuse() {
        return diffuse;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public void setDiffuse(Vector3f diffuse) {
        this.diffuse = diffuse;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public Vector3f getSpecular() {
        return specular;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public void setSpecular(Vector3f specular) {
        this.specular = specular;
    }
}
