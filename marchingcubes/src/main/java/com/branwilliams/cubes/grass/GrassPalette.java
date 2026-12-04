package com.branwilliams.cubes.grass;

/**
 * What grows on each terrain material, as the scatter needs it: plain arrays, safe to share with worker threads.
 *
 * @param density Per material id: how many clumps grow, relative to {@link GrassSettings#CLUMPS_PER_SQUARE_UNIT}
 *                (the material's grass times its type's density). 0 where nothing grows.
 * @param kinds Per material id: the kinds (indices into the catalog's kinds) its type grows, or null.
 * @param cumulativeWeights Per material id: the running total of the kinds' weights, ending at 1.
 * @param clustering Per material id: how strongly a patch's clumps grow the same kind, 0..1 (its type's
 *                   {@link GrassType#getClustering()}).
 * @param kindCount How many kinds there are in all.
 */
public record GrassPalette(float[] density, int[][] kinds, float[][] cumulativeWeights, float[] clustering,
                           int kindCount) {

    public GrassPalette(float[] density, int[][] kinds, float[][] cumulativeWeights, int kindCount) {
        this(density, kinds, cumulativeWeights, new float[density.length], kindCount);
    }

    /**
     * @return The kind growing at a point of a material, picked by a random number in [0, 1); -1 if none grows.
     * */
    public int pick(int material, float random) {
        if (material < 0 || material >= kinds.length || kinds[material] == null) {
            return -1;
        }
        float[] weights = cumulativeWeights[material];
        for (int i = 0; i < weights.length; i++) {
            if (random < weights[i]) {
                return kinds[material][i];
            }
        }
        return kinds[material][weights.length - 1];
    }

    public float clusteringOf(int material) {
        return material >= 0 && material < clustering.length ? clustering[material] : 0F;
    }

    public float densityOf(int material) {
        return material >= 0 && material < density.length ? density[material] : 0F;
    }

    /**
     * @return A palette with one kind (0) growing on each material at the given density, for tests.
     * */
    public static GrassPalette single(float[] densityByMaterial) {
        int[][] kinds = new int[densityByMaterial.length][];
        float[][] weights = new float[densityByMaterial.length][];
        for (int material = 0; material < densityByMaterial.length; material++) {
            if (densityByMaterial[material] > 0F) {
                kinds[material] = new int[] {0};
                weights[material] = new float[] {1F};
            }
        }
        return new GrassPalette(densityByMaterial, kinds, weights, 1);
    }
}
