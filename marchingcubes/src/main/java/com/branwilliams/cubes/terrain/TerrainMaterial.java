package com.branwilliams.cubes.terrain;

/**
 * A type of terrain, e.g. grass or rock: how it looks and how it responds to editing. Loaded from json by
 * {@link TerrainMaterialRegistry}.
 * <pre>
 * {
 *   "id": 1,
 *   "name": "grass",
 *   "top":  { "albedo": "...", "normal": "...", "roughness": "...", "ao": "...",
 *             "displacement": "...", "displacementScale": 0.25, "displacementMidLevel": 0.5 },
 *   "side": { "albedo": "...", "normal": "..." },
 *   "tile": 0.25,
 *   "editStrength": 1.0,
 *   "light": [15, 10, 4],
 *   "grass": 1.0,
 *   "grassType": "meadow"
 * }
 * </pre>
 * {@code light} is optional: the red, green and blue block light (0 to 15 each) that solid points of the material
 * emit into the empty space around them.
 * <br/><br/>
 * {@code grass} is optional: how densely grass blades grow on the material's gentle, sky-lit slopes, from 0 (none, the
 * default) to 1 (a full meadow). {@code grassType} names the kind of grass, from {@code cubes/grass_types.json}
 * (see {@link com.branwilliams.cubes.grass.GrassType}); without it, the first type there grows.
 */
public class TerrainMaterial {

    private int id;

    private String name;

    /** Textures on surfaces facing up. */
    private TextureSet top;

    /** Textures on steep and downward-facing surfaces. Optional; defaults to the top set. */
    private TextureSet side;

    /** Texture repeats per world unit. */
    private float tile = 0.25F;

    /**
     * Multiplies the sculpting rate on this material: lower values make it harder to dig into or build up, in
     * smaller steps (e.g. rock), higher values in larger steps (e.g. sand).
     * */
    private float editStrength = 1F;

    /** Emitted red, green and blue block light, 0 to 15 each. Optional. */
    private int[] light;

    /** How densely grass grows on the material, 0 (none) to 1. */
    private float grass;

    /** The name of the grass type that grows on it, or null for the first. */
    private String grassType;

    public TerrainMaterial() {
    }

    public TerrainMaterial(int id, String name, TextureSet top, TextureSet side, float tile, float editStrength) {
        this.id = id;
        this.name = name;
        this.top = top;
        this.side = side;
        this.tile = tile;
        this.editStrength = editStrength;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public TextureSet getTop() {
        return top;
    }

    /**
     * @return The side textures, or the top textures if none were given.
     * */
    public TextureSet getSide() {
        return side != null ? side : top;
    }

    public float getTile() {
        return tile;
    }

    public float getEditStrength() {
        return editStrength;
    }

    /**
     * @return The red, green and blue light the material emits, or null if it emits none.
     * */
    public int[] getLight() {
        return light;
    }

    /**
     * @return How densely grass grows on the material: 0 for none, 1 for a full meadow.
     * */
    public float getGrass() {
        return grass;
    }

    /**
     * @return The name of the grass type that grows on the material, or null for the first one there is.
     * */
    public String getGrassType() {
        return grassType;
    }

    /**
     * @return The emitted light as packed block light (no sky), 0 if the material emits none.
     * */
    public int getEmission() {
        return light == null ? 0 : com.branwilliams.bundi.engine.util.PackedLight.pack(0, light[0], light[1],
                light[2]);
    }

    @Override
    public String toString() {
        return "TerrainMaterial{" + id + ":" + name + '}';
    }

    /**
     * The maps of one surface. Only the albedo is required; missing maps fall back to the values.
     * <br/><br/>
     * A displacement (height) map moves the surface along its normal where the terrain is tessellated, and sharpens
     * the blend between materials: higher parts of one material show through lower parts of its neighbor. The
     * displacement properties belong to the map, so they are set per texture set:
     * <ul>
     *     <li>{@code displacementScale}: the world-space distance between the map's black and white. Defaults to
     *     {@link #DEFAULT_DISPLACEMENT_SCALE} when there is a map, 0 without one.</li>
     *     <li>{@code displacementMidLevel}: the height value that stays on the original surface, so the displaced
     *     surface stays centered on the mesh (which editing and raycasts use). Defaults to 0.5.</li>
     * </ul>
     */
    public static class TextureSet {

        /** The displacement scale of maps without one, in world units. */
        public static final float DEFAULT_DISPLACEMENT_SCALE = 0.1F;

        private String albedo;

        private String normal;

        private String roughness;

        private String ao;

        private String metallic;

        private String displacement;

        /** Null means the default; see {@link #getDisplacementScale()}. */
        private Float displacementScale;

        private float displacementMidLevel = 0.5F;

        /** Used when there is no roughness map. */
        private float roughnessValue = 0.8F;

        /** Used when there is no metallic map. */
        private float metallicValue = 0F;

        public TextureSet() {
        }

        public TextureSet(String albedo, String normal, String roughness, String ao) {
            this.albedo = albedo;
            this.normal = normal;
            this.roughness = roughness;
            this.ao = ao;
        }

        public String getAlbedo() {
            return albedo;
        }

        public String getNormal() {
            return normal;
        }

        public String getRoughness() {
            return roughness;
        }

        public String getAo() {
            return ao;
        }

        public String getMetallic() {
            return metallic;
        }

        /**
         * @return The path of the height map, or null.
         * */
        public String getDisplacement() {
            return displacement;
        }

        /**
         * @return How far the height map's range spans in world units: 0 without a map.
         * */
        public float getDisplacementScale() {
            if (displacement == null) {
                return 0F;
            }
            return displacementScale != null ? displacementScale : DEFAULT_DISPLACEMENT_SCALE;
        }

        public float getDisplacementMidLevel() {
            return displacementMidLevel;
        }

        /**
         * Sets the height map and its properties.
         * */
        public TextureSet displacement(String path, float scale, float midLevel) {
            this.displacement = path;
            this.displacementScale = scale;
            this.displacementMidLevel = midLevel;
            return this;
        }

        public float getRoughnessValue() {
            return roughnessValue;
        }

        public float getMetallicValue() {
            return metallicValue;
        }

        /**
         * @return A key identifying the textures, so materials sharing a set share array layers. The displacement
         * scale and mid level are not part of it: they are passed per material, not stored in the layers.
         * */
        public String key() {
            return albedo + "|" + normal + "|" + roughness + "|" + ao + "|" + metallic + "|" + displacement + "|"
                    + roughnessValue + "|" + metallicValue;
        }
    }
}
