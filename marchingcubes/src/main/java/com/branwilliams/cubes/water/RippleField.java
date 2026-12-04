package com.branwilliams.cubes.water;

import org.joml.Vector4f;

/**
 * Rings that spread across the water and fade, evaluated in the water shader from small arrays: up to
 * {@link #MAX_RIPPLES} at once, the oldest replaced first. Each ripple has a height, and shows only on water within
 * about a cell of it, so a ripple on the sea doesn't show on a cave pool below.
 */
public final class RippleField {

    public static final int MAX_RIPPLES = 32;

    /** How long a ripple lasts, in seconds. */
    public static final float LIFETIME = 4F;

    /** Per ripple: x, y, z, start time. */
    private final Vector4f[] ripples = new Vector4f[MAX_RIPPLES];

    private final float[] strengths = new float[MAX_RIPPLES];

    private int next;

    public RippleField() {
        for (int i = 0; i < MAX_RIPPLES; i++) {
            // Started long ago: invisible.
            ripples[i] = new Vector4f(0F, -1000F, 0F, -1000F);
        }
    }

    /**
     * Starts a ripple.
     *
     * @param y The height of the water surface it is on.
     * @param time The current time, in the same clock the shader gets.
     * @param strength About 0.2 for a drop, 1 for a big splash.
     * */
    public void add(float x, float y, float z, float time, float strength) {
        ripples[next].set(x, y, z, time);
        strengths[next] = strength;
        next = (next + 1) % MAX_RIPPLES;
    }

    /**
     * @return Per ripple: x, y, z, start time.
     * */
    public Vector4f[] getRipples() {
        return ripples;
    }

    public float[] getStrengths() {
        return strengths;
    }
}
