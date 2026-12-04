package com.branwilliams.cubes.grass;

/**
 * How grass is placed and levelled out with distance. Distances are in world units. What each kind of grass looks
 * like is configured in {@link GrassType}.
 * <br/><br/>
 * <b>Clumps.</b> The scatter stores clumps, not blades: each clump grows its type's {@code bladesPerClump} copies of
 * its model around it, made in the vertex shader. So the stored data is a fraction of what is drawn.
 * <br/><br/>
 * <b>Level of detail.</b> Grass is drawn in tiles of {@link #TILE_CELLS} x {@link #TILE_CELLS} cells, and each
 * tile picks, by its distance from the camera:
 * <ol>
 *     <li><b>Blades per clump.</b> All of them up to {@link #CLUMP_FULL_DISTANCE}, falling to one at
 *     {@link #CLUMP_SINGLE_DISTANCE}. Thinning clumps first keeps the clumps themselves spread evenly.</li>
 *     <li><b>Clumps.</b> Every clump has a random rank in [0, 1), and a tile's clumps are stored by rank, so drawing
 *     the first n is an even thinning. All are drawn up to {@link #DENSITY_FULL_DISTANCE}; the fraction then falls
 *     to {@link #MIN_DENSITY} at {@link #DENSITY_MIN_DISTANCE}, and out to nothing between
 *     {@link #FADE_START_DISTANCE} and {@link #FADE_END_DISTANCE}.</li>
 *     <li><b>Geometry.</b> Each kind has a model per level ({@link #LOD_SEGMENTS}), switching at
 *     {@link #LOD_DISTANCES}.</li>
 * </ol>
 * The vertex shader applies the same curves per blade, shrinking blades about to be dropped so they fade rather than
 * pop, and widening the ones left (up to {@link #MAX_WIDENING} times) so the ground stays covered.
 */
public final class GrassSettings {

    private GrassSettings() {}

    /** Clumps per square world unit where a material's grass is 1, the ground is flat and open to the sky. */
    public static final float CLUMPS_PER_SQUARE_UNIT = 8F;

    /** The side of a tile, in cells: the unit of culling and level of detail. */
    public static final int TILE_CELLS = 8;

    /** Grass needs the surface's normal at least this upright (its y), and grows fully from {@link #FULL_UPNESS}. */
    public static final float MIN_UPNESS = 0.55F;

    public static final float FULL_UPNESS = 0.8F;

    /** Grass needs at least this much sky light (0..1), and grows fully from {@link #FULL_SKY_LIGHT}. Caves stay bare. */
    public static final float MIN_SKY_LIGHT = 0.45F;

    public static final float FULL_SKY_LIGHT = 0.8F;

    /** The size of a tuft: neighboring clumps in one share a direction and a height, as real grass grows. */
    public static final float TUFT_SIZE = 1.1F;

    /**
     * The size of a patch: a type's {@code clustering} makes the clumps of one tend to grow the same variant, e.g. a
     * drift of flowers in a meadow.
     */
    public static final float PATCH_SIZE = 3.5F;

    /** The procedural blade's root width over its height. */
    public static final float PROCEDURAL_WIDTH_RATIO = 0.075F;

    /** The most blades widen to cover for the ones dropped with distance. */
    public static final float MAX_WIDENING = 3.5F;

    /** Every blade of a clump is drawn up to this distance... */
    public static final float CLUMP_FULL_DISTANCE = 8F;

    /** ...falling to one blade per clump at this distance. */
    public static final float CLUMP_SINGLE_DISTANCE = 30F;

    /**
     * Every clump is drawn up to this distance... Far clumps are single triangles, so drawing many is cheap; they
     * thin mostly so distant grass doesn't shimmer.
     */
    public static final float DENSITY_FULL_DISTANCE = 26F;

    /** ...thinning out to {@link #MIN_DENSITY} at this distance. */
    public static final float DENSITY_MIN_DISTANCE = 62F;

    public static final float MIN_DENSITY = 0.55F;

    /** Grass fades out between these distances. */
    public static final float FADE_START_DISTANCE = 66F;

    public static final float FADE_END_DISTANCE = 78F;

    /** Segments of the procedural and simplified models by level of detail. */
    public static final int[] LOD_SEGMENTS = {6, 3, 1};

    /** Tiles nearer than these distances use the matching level: closer than the first uses level 0, and so on. */
    public static final float[] LOD_DISTANCES = {10F, 26F};

    /** How far ranks fade before the density cut, in rank units: matches the vertex shader. */
    public static final float RANK_FADE = 0.06F;

    /** Sections within this distance get grass built. */
    public static final float BUILD_DISTANCE = FADE_END_DISTANCE + 8F;

    /** Sections further than this lose their grass (more than {@link #BUILD_DISTANCE}, so it doesn't flicker). */
    public static final float RELEASE_DISTANCE = FADE_END_DISTANCE + 32F;

    /**
     * @return The fraction of clumps drawn at a distance from the camera, 0..1. The vertex shader's
     * {@code densityAt} is the same curve.
     * */
    public static float densityAt(float distance) {
        float thin = smoothstep(DENSITY_FULL_DISTANCE, DENSITY_MIN_DISTANCE, distance);
        float density = 1F + (MIN_DENSITY - 1F) * thin;
        return density * (1F - smoothstep(FADE_START_DISTANCE, FADE_END_DISTANCE, distance));
    }

    /**
     * @return How many blades of a clump of {@code blades} are drawn at a distance: from all of them down to one,
     * as a fraction so it can fade. The vertex shader's {@code bladesAt} is the same curve.
     * */
    public static float bladesAt(float distance, int blades) {
        return blades + (1 - blades) * smoothstep(CLUMP_FULL_DISTANCE, CLUMP_SINGLE_DISTANCE, distance);
    }

    /**
     * @return The blades per clump to draw for a tile whose nearest point is at the distance.
     * */
    public static int drawnBlades(float distance, int blades) {
        return Math.max(1, Math.min(blades, (int) Math.ceil(bladesAt(distance, blades) - 1e-4F)));
    }

    /**
     * @return The level of detail (index into {@link #LOD_SEGMENTS}) for a tile at a distance.
     * */
    public static int lodAt(float distance) {
        for (int level = 0; level < LOD_DISTANCES.length; level++) {
            if (distance < LOD_DISTANCES[level]) {
                return level;
            }
        }
        return LOD_DISTANCES.length;
    }

    static float smoothstep(float edge0, float edge1, float x) {
        float t = Math.max(0F, Math.min(1F, (x - edge0) / (edge1 - edge0)));
        return t * t * (3F - 2F * t);
    }
}
