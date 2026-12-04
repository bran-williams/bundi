package com.branwilliams.cubes.lighting;

import com.branwilliams.cubes.terrain.TerrainMaterial;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;

import java.util.Arrays;

/**
 * What blocks and emits light: a point is transparent if its density is below the iso level, and a solid point emits
 * its material's light. Immutable, so workers can share it.
 */
public final class LightingRules {

    private final float isoLevel;

    /** Packed block light (no sky) per material id. */
    private final int[] emission;

    private final boolean anyEmission;

    public LightingRules(float isoLevel, int[] emissionByMaterial) {
        this.isoLevel = isoLevel;
        this.emission = Arrays.copyOf(emissionByMaterial, 256);
        boolean any = false;
        for (int value : emission) {
            any |= value != 0;
        }
        this.anyEmission = any;
    }

    /**
     * @return Rules where nothing emits light.
     * */
    public static LightingRules withoutEmission(float isoLevel) {
        return new LightingRules(isoLevel, new int[256]);
    }

    /**
     * @return Rules with the emission of each material in the registry.
     * */
    public static LightingRules from(TerrainMaterialRegistry registry, float isoLevel) {
        int[] emission = new int[256];
        if (registry != null) {
            for (TerrainMaterial material : registry.all()) {
                emission[material.getId()] = material.getEmission();
            }
        }
        return new LightingRules(isoLevel, emission);
    }

    /**
     * @return The same emission with another iso level.
     * */
    public LightingRules withIsoLevel(float isoLevel) {
        return isoLevel == this.isoLevel ? this : new LightingRules(isoLevel, emission);
    }

    public float getIsoLevel() {
        return isoLevel;
    }

    public boolean isTransparent(float density) {
        return density < isoLevel;
    }

    /**
     * @return The packed block light a solid point of the material emits.
     * */
    public int emission(int materialId) {
        return emission[materialId & 0xFF];
    }

    /**
     * @return True if some material emits light.
     * */
    public boolean hasEmission() {
        return anyEmission;
    }
}
