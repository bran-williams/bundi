package com.branwilliams.cubes.player;

/**
 * What the view follows.
 */
public enum CameraMode {
    /** A third person camera behind the player, who is controlled with the keyboard and mouse. */
    FOLLOW("Follow"),
    /** A free flying camera; the player stands still (but still falls and floats). */
    DEBUG("Debug");

    private final String label;

    CameraMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public CameraMode next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
