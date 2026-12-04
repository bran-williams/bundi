package com.branwilliams.cubes.terrain;

/**
 * How {@link TerrainMaterialFeature} tessellates and displaces the terrain. How far each material moves is set per
 * texture set (see {@link TerrainMaterial.TextureSet}); these settings control the level of detail.
 * <br/><br/>
 * Edges are subdivided until each segment covers about {@code targetEdgePixels} on screen, up to
 * {@code maxTessellationLevel} segments, so the triangle count follows the screen rather than the world. Displacement
 * fades out between {@code fadeStart} and {@code fadeEnd}; beyond it, triangles are not subdivided and the normal maps
 * carry the detail alone.
 *
 * @param targetEdgePixels The on-screen length to aim for per tessellated edge, in pixels. Smaller is more detailed.
 * @param maxTessellationLevel The most segments an edge is split into, from 1 to 64 (the OpenGL minimum maximum).
 * @param fadeStart The view distance where displacement starts fading, in world units.
 * @param fadeEnd The view distance where displacement is gone, in world units.
 * @param cellSize The size of a terrain cell, which is about the length of the mesh's edges, in world units.
 */
public record TerrainDisplacementSettings(float targetEdgePixels, float maxTessellationLevel, float fadeStart,
                                          float fadeEnd, float cellSize) {

    public TerrainDisplacementSettings {
        if (targetEdgePixels <= 0F || cellSize <= 0F) {
            throw new IllegalArgumentException("The target edge length and cell size must be positive");
        }
        if (maxTessellationLevel < 1F || maxTessellationLevel > 64F) {
            throw new IllegalArgumentException("The maximum tessellation level must be between 1 and 64");
        }
        if (fadeStart < 0F || fadeEnd <= fadeStart) {
            throw new IllegalArgumentException("The displacement must fade out after it starts fading");
        }
    }

    /**
     * @return Settings for a terrain with cells of the given size: 8 pixel edges, up to 16 segments each, fading out
     * between 24 and 48 cells away.
     * */
    public static TerrainDisplacementSettings defaults(float cellSize) {
        return new TerrainDisplacementSettings(8F, 16F, 24F * cellSize, 48F * cellSize, cellSize);
    }

    /**
     * @return The closest generated vertices get, in world units.
     * */
    public float minSampleSpacing() {
        return cellSize / maxTessellationLevel;
    }
}
