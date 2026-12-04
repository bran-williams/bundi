package com.branwilliams.cubes.water;

/**
 * What the water debug view shows (B cycles through them).
 */
public enum WaterDebugMode {

    OFF("off", false),

    /** Markers at wet points near the camera, from dark blue (a film) to bright cyan (a full cell). */
    AMOUNT("amount", true),

    /** Markers at wet points near the camera: gray when uncompressed, yellow to red as compression deepens. */
    COMPRESSION("compression", true),

    /** Lines along moving points' velocities: blue across, orange falling. */
    VELOCITY("velocity", true),

    /** Markers at the points waiting for the next tick. */
    ACTIVE("active points", true),

    /** The simulation's counters on the HUD. */
    STATS("stats", false);

    private final String label;

    private final boolean drawsMarkers;

    WaterDebugMode(String label, boolean drawsMarkers) {
        this.label = label;
        this.drawsMarkers = drawsMarkers;
    }

    public WaterDebugMode next() {
        WaterDebugMode[] modes = values();
        return modes[(ordinal() + 1) % modes.length];
    }

    public String getLabel() {
        return label;
    }

    public boolean drawsMarkers() {
        return drawsMarkers;
    }
}
