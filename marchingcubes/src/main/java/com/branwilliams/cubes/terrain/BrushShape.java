package com.branwilliams.cubes.terrain;

/**
 * The shape of the terrain brush, and how its effect fades toward its edge. Each fits in a box of the brush's radius
 * around its center.
 */
public enum BrushShape {
    /** A ball; its effect fades smoothly from the center (1 - d² / r²). */
    SPHERE("Sphere"),
    /** An axis-aligned cube; full strength through most of it, fading only near its faces. */
    CUBE("Cube"),
    /** An upright cylinder as tall as it is wide; full strength through most of it, fading near its sides and caps. */
    CYLINDER("Cylinder");

    /** Cubes and cylinders are at full strength up to this fraction of the way to their edge. */
    private static final float PLATEAU = 0.65F;

    private final String label;

    BrushShape(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public BrushShape next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /**
     * @param dx The offset from the brush's center, in world units. Likewise dy and dz.
     * @return The brush's strength at the offset: 1 at its core, fading to 0 at its edge, and negative outside it.
     * */
    public float falloff(float dx, float dy, float dz, float radius) {
        float r2 = radius * radius;
        switch (this) {
            case CUBE: {
                float m = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) / radius;
                return m > 1F ? -1F : plateau(m);
            }
            case CYLINDER: {
                float radial = (float) Math.sqrt(dx * dx + dz * dz) / radius;
                float m = Math.max(radial, Math.abs(dy) / radius);
                return m > 1F ? -1F : plateau(m);
            }
            case SPHERE:
            default: {
                float d2 = dx * dx + dy * dy + dz * dz;
                return d2 > r2 ? -1F : 1F - d2 / r2;
            }
        }
    }

    /**
     * @param m How far toward the edge, 0 at the center to 1 at the edge.
     * */
    private static float plateau(float m) {
        float t = Math.max(0F, Math.min(1F, (m - PLATEAU) / (1F - PLATEAU)));
        return 1F - t * t * (3F - 2F * t);
    }
}
