package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.cubes.player.model.Glb;
import com.branwilliams.cubes.terrain.TerrainMaterial;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every kind of grass there is, and which grows on which terrain material. A kind is one variant of one
 * {@link GrassType}, with its models for each level of detail; the scatter assigns each clump a kind, and the render
 * pass draws each kind with its own model and settings.
 * <br/><br/>
 * CPU only: the render pass uploads the models.
 */
public final class GrassCatalog {

    private static final Logger log = LoggerFactory.getLogger(GrassCatalog.class);

    private final List<GrassType> types;

    private final List<Kind> kinds;

    private final GrassPalette palette;

    private GrassCatalog(List<GrassType> types, List<Kind> kinds, GrassPalette palette) {
        this.types = types;
        this.kinds = kinds;
        this.palette = palette;
    }

    /**
     * Loads the grass types from a json resource (an array of {@link GrassType}) and matches them to the materials.
     * A model that can't be loaded is replaced by procedural blades, so the world stays playable.
     * */
    public static GrassCatalog load(String resource, TerrainMaterialRegistry materials) {
        String json = IOUtils.readResource(resource, null);
        List<GrassType> types;
        if (json == null) {
            log.warn("No grass types at {}; using procedural blades", resource);
            types = List.of(GrassType.procedural("default"));
        } else {
            types = new Gson().fromJson(json, new TypeToken<List<GrassType>>() {}.getType());
        }
        // Files are read once, however many meshes are taken from them.
        Map<String, Glb> files = new HashMap<>();
        return create(types, materials, (model, mesh, rootAtOrigin) -> {
            Glb glb = files.get(model);
            if (glb == null) {
                glb = GrassModel.read(model);
                files.put(model, glb);
            }
            return GrassModel.load(glb, model, mesh, rootAtOrigin);
        });
    }

    /**
     * Loads a mesh of a model resource (see {@link GrassModel#load(String, String, boolean)}).
     */
    @FunctionalInterface
    interface ModelSource {
        GrassModel load(String resource, String mesh, boolean rootAtOrigin) throws IOException;
    }

    static GrassCatalog create(List<GrassType> types, TerrainMaterialRegistry materials, ModelSource models) {
        if (types == null || types.isEmpty()) {
            types = List.of(GrassType.procedural("default"));
        }
        Map<String, GrassType> byName = new LinkedHashMap<>();
        for (GrassType type : types) {
            type.validate();
            if (byName.put(type.getName(), type) != null) {
                throw new IllegalArgumentException("Duplicate grass type '" + type.getName() + "'");
            }
        }

        List<Kind> kinds = new ArrayList<>();
        Map<GrassType, int[]> kindsByType = new HashMap<>();
        Map<String, GrassModel> loaded = new HashMap<>();
        float[] clustering = new float[TerrainMaterialRegistry.MAX_MATERIALS];
        for (GrassType type : byName.values()) {
            int[] typeKinds = new int[type.getVariants().size()];
            for (int v = 0; v < typeKinds.length; v++) {
                GrassType.Variant variant = type.getVariants().get(v);
                GrassModel[] lods = lods(variant, models, loaded);
                typeKinds[v] = kinds.size();
                kinds.add(new Kind(kinds.size(), type, variant, lods));
            }
            kindsByType.put(type, typeKinds);
        }

        GrassType fallback = byName.values().iterator().next();
        float[] density = new float[TerrainMaterialRegistry.MAX_MATERIALS];
        int[][] materialKinds = new int[TerrainMaterialRegistry.MAX_MATERIALS][];
        float[][] weights = new float[TerrainMaterialRegistry.MAX_MATERIALS][];
        for (TerrainMaterial material : materials.all()) {
            if (material.getGrass() <= 0F) {
                continue;
            }
            GrassType type = material.getGrassType() == null ? fallback : byName.get(material.getGrassType());
            if (type == null) {
                throw new IllegalArgumentException("Terrain material " + material + " grows grass type '"
                        + material.getGrassType() + "', which isn't in " + byName.keySet());
            }
            int id = material.getId();
            density[id] = material.getGrass() * type.getDensity();
            clustering[id] = type.getClustering();
            materialKinds[id] = kindsByType.get(type);
            float total = 0F;
            for (GrassType.Variant variant : type.getVariants()) {
                total += variant.getWeight();
            }
            weights[id] = new float[type.getVariants().size()];
            float running = 0F;
            for (int v = 0; v < weights[id].length; v++) {
                running += type.getVariants().get(v).getWeight() / total;
                weights[id][v] = running;
            }
            weights[id][weights[id].length - 1] = 1F;
        }
        for (Kind kind : kinds) {
            log.info("Grass kind {}: {} / {}, levels {}", kind.index(), kind.type().getName(),
                    kind.variant().getModel() + (kind.variant().getMesh() == null ? "" : "#" + kind.variant().getMesh()),
                    java.util.Arrays.toString(kind.lods()));
        }
        return new GrassCatalog(List.copyOf(byName.values()), Collections.unmodifiableList(kinds),
                new GrassPalette(density, materialKinds, weights, clustering, kinds.size()));
    }

    /**
     * @return The variant's model at each level of detail: its mesh up close, then its {@code lodMesh}, a
     * simplified strip or the same mesh again.
     * */
    private static GrassModel[] lods(GrassType.Variant variant, ModelSource models, Map<String, GrassModel> loaded) {
        int levels = GrassSettings.LOD_SEGMENTS.length;
        GrassModel[] lods = new GrassModel[levels];
        GrassModel model = null, lodModel = null;
        if (!variant.isProcedural()) {
            model = model(variant, variant.getMesh(), models, loaded);
            if (model != null && variant.getLodMesh() != null) {
                lodModel = model(variant, variant.getLodMesh(), models, loaded);
            }
        }
        for (int level = 0; level < levels; level++) {
            int segments = GrassSettings.LOD_SEGMENTS[level];
            if (model == null) {
                lods[level] = GrassModel.blade(segments, GrassSettings.PROCEDURAL_WIDTH_RATIO);
            } else if (level == 0) {
                lods[level] = model;
            } else if (lodModel != null) {
                lods[level] = lodModel;
            } else if (!variant.isSimplify()) {
                lods[level] = model;
            } else {
                lods[level] = model.simplify(segments);
            }
        }
        return lods;
    }

    /**
     * @return A mesh of the variant's model, loaded once however many variants use it, or null if it can't be.
     * */
    private static GrassModel model(GrassType.Variant variant, String mesh, ModelSource models,
                                    Map<String, GrassModel> loaded) {
        String key = variant.getModel() + "#" + mesh + (variant.isRootAtOrigin() ? "@origin" : "");
        if (loaded.containsKey(key)) {
            return loaded.get(key);
        }
        GrassModel model = null;
        try {
            model = models.load(variant.getModel(), mesh, variant.isRootAtOrigin());
        } catch (IOException | RuntimeException e) {
            log.error("Unable to load the grass model {}; {}", key, mesh == null || mesh.equals(variant.getMesh())
                    ? "procedural blades grow instead" : "the main mesh is drawn at every level", e);
        }
        loaded.put(key, model);
        return model;
    }

    public List<GrassType> getTypes() {
        return types;
    }

    public List<Kind> getKinds() {
        return kinds;
    }

    public GrassPalette getPalette() {
        return palette;
    }

    /**
     * @return How far any blade can reach from its clump's root (up or sideways), in world units: the margin tiles
     * are culled with.
     * */
    public float getReach() {
        float reach = 0F;
        for (Kind kind : kinds) {
            float height = kind.height()[1];
            float radius = 0F;
            for (GrassModel model : kind.lods()) {
                radius = Math.max(radius, model.getRadius());
            }
            float spread = radius * kind.width()[1] * GrassSettings.MAX_WIDENING;
            reach = Math.max(reach, height * (1.2F + spread) + kind.clumpRadius());
        }
        return reach;
    }

    /**
     * One variant of one grass type.
     *
     * @param lods Its model at each level of detail ({@link GrassSettings#LOD_SEGMENTS}).
     */
    public record Kind(int index, GrassType type, GrassType.Variant variant, GrassModel[] lods) {

        /**
         * @return The kind's height range: the variant's, or else its type's. Likewise the others.
         * */
        public float[] height() {
            return variant.getHeight() != null ? variant.getHeight() : type.getHeight();
        }

        public float[] width() {
            return variant.getWidth() != null ? variant.getWidth() : type.getWidth();
        }

        public int bladesPerClump() {
            return variant.getBladesPerClump() != null ? Math.max(1, variant.getBladesPerClump())
                    : type.getBladesPerClump();
        }

        public float clumpRadius() {
            return variant.getClumpRadius() != null ? variant.getClumpRadius() : type.getClumpRadius();
        }

        public float lean() {
            return variant.getLean() != null ? variant.getLean() : type.getLean();
        }

        /**
         * @return A color from the type, decoded from sRGB hex to linear.
         * */
        public static Vector3f linearColor(String hex) {
            String digits = hex.startsWith("#") ? hex.substring(1) : hex;
            int rgb = Integer.parseInt(digits, 16);
            return new Vector3f(srgbToLinear((rgb >> 16 & 0xFF) / 255F), srgbToLinear((rgb >> 8 & 0xFF) / 255F),
                    srgbToLinear((rgb & 0xFF) / 255F));
        }

        private static float srgbToLinear(float value) {
            return value <= 0.04045F ? value / 12.92F : (float) Math.pow((value + 0.055F) / 1.055F, 2.4F);
        }
    }
}
