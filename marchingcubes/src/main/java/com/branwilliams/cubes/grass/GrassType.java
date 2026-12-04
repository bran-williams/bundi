package com.branwilliams.cubes.grass;

import java.util.ArrayList;
import java.util.List;

/**
 * A kind of grass as configured in {@code cubes/grass_types.json}: what its blades look like, how big they grow and
 * how they gather. Terrain materials choose one with {@code "grassType"} (see
 * {@link com.branwilliams.cubes.terrain.TerrainMaterial}).
 * <pre>
 * {
 *   "name": "meadow",
 *   "variants": [
 *     { "model": "cubes/models/single_grass_blade.glb", "weight": 1.0 },
 *     { "model": "procedural", "weight": 0.5 },
 *     { "model": "cubes/models/grasses/SM_Grass01.glb", "mesh": "Grass01_LOD0", "lodMesh": "Grass01_LOD1",
 *       "rootAtOrigin": true, "weight": 0.3, "height": [0.5, 0.65], "bladesPerClump": 1 }
 *   ],
 *   "clustering": 0.6,
 *   "density": 1.0,
 *   "height": [0.3, 0.6],
 *   "width": [0.8, 1.2],
 *   "bladesPerClump": 6,
 *   "clumpRadius": 0.2,
 *   "lean": 0.2,
 *   "thicken": 0.35,
 *   "rootColor": "#38571f", "bodyColor": "#5d9131", "tipColor": "#89ad47", "dryColor": "#9d995e",
 *   "dryness": 0.75,
 *   "groundColor": 0.8,
 *   "modelColor": 0.0,
 *   "textureColor": 1.0
 * }
 * </pre>
 * <ul>
 *     <li>{@code variants}: the shapes to pick from, by weight. {@code model} is a .glb resource, or
 *     {@code "procedural"} for a flat blade made in code; {@code mesh} picks one node or mesh out of the file (its
 *     children included), otherwise the whole scene is used. {@code lodMesh} picks the node or mesh drawn at the
 *     lower levels of detail instead, e.g. the file's own LOD1. Without it, {@code simplify} (default true) builds
 *     the lower levels as flat strips along the model's spine: right for single blades, wrong for clumps.
 *     {@code rootAtOrigin} says the model's origin is where it meets the ground, so what reaches below it stays
 *     buried; otherwise the model's lowest point stands on the ground.<br/>
 *     A variant can set its own {@code height}, {@code width}, {@code bladesPerClump}, {@code clumpRadius} and
 *     {@code lean}; otherwise it takes the type's.</li>
 *     <li>{@code clustering}: 0 (default) picks each clump's variant on its own; towards 1, the clumps of a patch
 *     ({@link GrassSettings#PATCH_SIZE}) tend to grow the same variant, e.g. drifts of flowers. The weights hold
 *     either way.</li>
 *     <li>{@code density}: scales how many clumps grow, e.g. low for big clump models.</li>
 *     <li>{@code height}, {@code width}: the range of heights in world units, and of width multipliers.</li>
 *     <li>{@code bladesPerClump}, {@code clumpRadius}: each scattered point grows this many copies of the variant
 *     around it, within the radius (world units). 1 for clump models, which are clumps already.</li>
 *     <li>{@code lean}: how far blades lean forward, as a fraction of their height. {@code thicken}: how much flat
 *     blades turn toward the camera when seen edge-on.</li>
 *     <li>Colors (sRGB hex) from root to tip; {@code dryColor} tints drier patches by up to {@code dryness}.</li>
 *     <li>{@code groundColor}: how much the root takes the color of the terrain under it, so blades grow out of the
 *     ground rather than sit on it. {@code modelColor}: how much the model's vertex colors tint the blade.
 *     {@code textureColor}: how much a textured model's own colors replace the configured ones.</li>
 * </ul>
 */
public class GrassType {

    /** The model name of the built-in procedural blade. */
    public static final String PROCEDURAL = "procedural";

    private String name;

    private List<Variant> variants = new ArrayList<>();

    private float density = 1F;

    private float[] height = {0.3F, 0.6F};

    private float[] width = {0.8F, 1.2F};

    private int bladesPerClump = 6;

    private float clumpRadius = 0.2F;

    private float lean = 0.2F;

    private float thicken = 0.35F;

    private String rootColor = "#38571f";

    private String bodyColor = "#5d9131";

    private String tipColor = "#89ad47";

    private String dryColor = "#9d995e";

    private float dryness = 0.75F;

    private float groundColor = 0.8F;

    private float modelColor = 0F;

    private float textureColor = 1F;

    private float clustering = 0F;

    public GrassType() {
    }

    /**
     * @return A type made of procedural blades only, with the defaults.
     * */
    public static GrassType procedural(String name) {
        GrassType type = new GrassType();
        type.name = name;
        Variant variant = new Variant();
        variant.model = PROCEDURAL;
        type.variants.add(variant);
        return type;
    }

    public String getName() {
        return name;
    }

    public List<Variant> getVariants() {
        return variants;
    }

    public float getDensity() {
        return density;
    }

    public float[] getHeight() {
        return height;
    }

    public float[] getWidth() {
        return width;
    }

    public int getBladesPerClump() {
        return Math.max(1, bladesPerClump);
    }

    public float getClumpRadius() {
        return clumpRadius;
    }

    public float getLean() {
        return lean;
    }

    public float getThicken() {
        return thicken;
    }

    public String getRootColor() {
        return rootColor;
    }

    public String getBodyColor() {
        return bodyColor;
    }

    public String getTipColor() {
        return tipColor;
    }

    public String getDryColor() {
        return dryColor;
    }

    public float getDryness() {
        return dryness;
    }

    public float getGroundColor() {
        return groundColor;
    }

    public float getModelColor() {
        return modelColor;
    }

    public float getTextureColor() {
        return textureColor;
    }

    /**
     * @return How strongly the clumps of a patch grow the same variant, 0..1.
     * */
    public float getClustering() {
        return Math.max(0F, Math.min(1F, clustering));
    }

    /**
     * Checks the values, saying which is wrong.
     * */
    void validate() {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Grass types need a name");
        }
        if (variants == null || variants.isEmpty()) {
            throw new IllegalArgumentException("Grass type '" + name + "' needs at least one variant");
        }
        for (Variant variant : variants) {
            if (variant.model == null || variant.weight <= 0F) {
                throw new IllegalArgumentException("Grass type '" + name + "' has a variant without a model or "
                        + "with a weight of 0 or less");
            }
            if (variant.height != null && !isRange(variant.height) || variant.width != null && !isRange(variant.width)
                    || variant.bladesPerClump != null && variant.bladesPerClump < 1
                    || variant.clumpRadius != null && variant.clumpRadius < 0F) {
                throw new IllegalArgumentException("Grass type '" + name + "' has a variant (" + variant.model
                        + ") with a bad height, width, bladesPerClump or clumpRadius");
            }
        }
        if (!isRange(height) || !isRange(width)) {
            throw new IllegalArgumentException("Grass type '" + name + "' needs height and width as [min, max], "
                    + "both above 0");
        }
        if (density < 0F || clumpRadius < 0F) {
            throw new IllegalArgumentException("Grass type '" + name + "' needs a density and clump radius of at "
                    + "least 0");
        }
    }

    private static boolean isRange(float[] range) {
        return range != null && range.length == 2 && range[0] > 0F && range[1] >= range[0];
    }

    @Override
    public String toString() {
        return "GrassType{" + name + '}';
    }

    /**
     * One shape a grass type grows.
     */
    public static class Variant {

        private String model;

        private String mesh;

        private float weight = 1F;

        private boolean simplify = true;

        private String lodMesh;

        private boolean rootAtOrigin;

        /** Overrides of the type's values, or null to take the type's. */
        private float[] height, width;

        private Integer bladesPerClump;

        private Float clumpRadius, lean;

        public String getModel() {
            return model;
        }

        /**
         * @return The node or mesh to use from the model, or null for all of it.
         * */
        public String getMesh() {
            return mesh;
        }

        public float getWeight() {
            return weight;
        }

        public boolean isSimplify() {
            return simplify;
        }

        /**
         * @return The node or mesh to draw at the lower levels of detail, or null to simplify the main one (or not).
         * */
        public String getLodMesh() {
            return lodMesh;
        }

        /**
         * @return True if the model's origin is the ground, false to stand its lowest point on the ground.
         * */
        public boolean isRootAtOrigin() {
            return rootAtOrigin;
        }

        /**
         * @return The variant's own height range, or null for the type's. Likewise the others.
         * */
        public float[] getHeight() {
            return height;
        }

        public float[] getWidth() {
            return width;
        }

        public Integer getBladesPerClump() {
            return bladesPerClump;
        }

        public Float getClumpRadius() {
            return clumpRadius;
        }

        public Float getLean() {
            return lean;
        }

        public boolean isProcedural() {
            return PROCEDURAL.equals(model);
        }
    }
}
