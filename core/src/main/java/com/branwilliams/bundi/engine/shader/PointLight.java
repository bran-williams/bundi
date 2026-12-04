package com.branwilliams.bundi.engine.shader;

import com.branwilliams.bundi.engine.util.Mathf;
import org.joml.Vector3f;

/**
 * Represents a positional light. <br/>
 * Created by Brandon Williams on 12/27/2017.
 */
public class PointLight {

    private Vector3f position;

    private Vector3f ambient;

    private Vector3f diffuse;

    private Vector3f specular;


    private float ambiance;

    private LinearAttenuation attenuation;

    /** Nullable so lights loaded from json without a color fall back to the diffuse color. */
    private Vector3f color;

    /** Nullable so lights loaded from json without an intensity default to 1. */
    private Float intensity;

    /**
     * @param position The light's position.
     * @param color The light's color.
     * @param intensity Multiplies the color to give the light's radiance.
     * @param attenuation How the light falls off with distance.
     * */
    public PointLight(Vector3f position, Vector3f color, float intensity, LinearAttenuation attenuation) {
        this.position = position;
        this.color = color;
        this.intensity = intensity;
        this.attenuation = attenuation;
    }

    /**
     * A point light with the default attenuation (constant 1, linear 0.09, quadratic 0.032).
     * */
    public PointLight(Vector3f position, Vector3f color, float intensity) {
        this(position, color, intensity, new LinearAttenuation(1.0F, 0.09F, 0.032F));
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public PointLight(Vector3f position, Vector3f ambient, Vector3f diffuse, Vector3f specular, float ambiance,
                      LinearAttenuation attenuation) {
        this.position = position;
        this.ambient = ambient;
        this.diffuse = diffuse;
        this.specular = specular;
        this.ambiance = ambiance;
        this.attenuation = attenuation;
    }


    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public PointLight(Vector3f position, Vector3f ambient, Vector3f diffuse, Vector3f specular, float ambiance) {
        this(position, ambient, diffuse, specular, ambiance, new LinearAttenuation(1.0F, 0.09F, 0.032F));
    }


    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public PointLight(Vector3f position, Vector3f ambient, Vector3f diffuse, Vector3f specular) {
        this(position, ambient, diffuse, specular, 0.0005F);
    }

    /**
     * A white point light with intensity 0.8 and the default attenuation.
     * */
    public PointLight(Vector3f position) {
        this(position, new Vector3f(1F), 0.8F);
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public PointLight(Vector3f ambient, Vector3f diffuse, Vector3f specular, float radius) {
        this(new Vector3f(), ambient, diffuse, specular, 0F, new LinearAttenuation(1.0F, 0.09F, 1.0F / (radius*radius * 0.01F)));
    }

    /**
     * @return The radius this point light will affect.
     * */
    public float getRadius() {
        Vector3f radiance = getRadiance(new Vector3f());
        float maxChannel = Math.max(Math.max(radiance.x, radiance.y), radiance.z);

        return (-attenuation.getLinear() + (float) Math.sqrt(attenuation.getLinear() * attenuation.getLinear() -
                4 * attenuation.getQuadratic() * (attenuation.getConstant() - (256F/5F) * maxChannel)))
                /
                (2 * attenuation.getQuadratic());
    }

//    public float getRadius() {
//        return getRadius(0.005F);
//    }

    /**
     * quadratic = 1.0 / (radius*radius * minLight)
     * */
    public float getRadius(float minLight) {
        return Mathf.sqrt(1 / (attenuation.getQuadratic() * minLight));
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

    public Vector3f getPosition() {
        return position;
    }

    public void setPosition(Vector3f position) {
        this.position = position;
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

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public float getAmbiance() {
        return ambiance;
    }

    /**
     * @deprecated Lights have a color and an intensity (see {@link #getColor()}), and ambient light belongs to
     * the {@link Environment} (see {@link Environment#setAmbient}).
     * */
    @Deprecated
    public void setAmbiance(float ambiance) {
        this.ambiance = ambiance;
    }

    public LinearAttenuation getAttenuation() {
        return attenuation;
    }

    public void setAttenuation(LinearAttenuation attenuation) {
        this.attenuation = attenuation;
    }
}
