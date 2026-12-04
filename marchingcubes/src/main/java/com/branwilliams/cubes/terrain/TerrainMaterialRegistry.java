package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.util.IOUtils;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.nio.file.Path;
import java.util.*;

/**
 * The terrain materials of a world, by id. Ids run from 1 to {@link #MAX_MATERIALS} - 1; 0 is air.
 * <br/><br/>
 * Grid data stores ids in a byte, so up to 255 would fit. The limit comes from the shader, which looks materials up
 * in a uniform array; raising it means moving that table into a texture.
 */
public class TerrainMaterialRegistry {

    /** Material ids must be below this. */
    public static final int MAX_MATERIALS = 64;

    private final Map<Integer, TerrainMaterial> byId = new TreeMap<>();

    private final Map<String, TerrainMaterial> byName = new HashMap<>();

    public TerrainMaterialRegistry(Collection<TerrainMaterial> materials) {
        for (TerrainMaterial material : materials) {
            register(material);
        }
        if (byId.isEmpty()) {
            throw new IllegalArgumentException("A terrain needs at least one material");
        }
    }

    /**
     * Loads a json array of {@link TerrainMaterial}s from the classpath, e.g. {@code "cubes/terrain_materials.json"}.
     * Texture paths in it are classpath resources too.
     * */
    public static TerrainMaterialRegistry loadResource(String resource) {
        String json = IOUtils.readResource(resource, null);
        if (json == null) {
            throw new IllegalArgumentException("Unable to read terrain materials from the resource " + resource);
        }
        return fromJson(json);
    }

    /**
     * Loads a json array of {@link TerrainMaterial}s from the asset directory.
     * */
    public static TerrainMaterialRegistry load(Path assetDirectory, String path) {
        String json = IOUtils.readFile(assetDirectory, path, null);
        if (json == null) {
            throw new IllegalArgumentException("Unable to read terrain materials from " + path);
        }
        return fromJson(json);
    }

    /**
     * Parses a json array of {@link TerrainMaterial}s.
     * */
    public static TerrainMaterialRegistry fromJson(String json) {
        List<TerrainMaterial> materials = new Gson().fromJson(json,
                new TypeToken<List<TerrainMaterial>>() {}.getType());
        return new TerrainMaterialRegistry(materials);
    }

    private void register(TerrainMaterial material) {
        int id = material.getId();
        if (id <= TerrainChunkData.AIR || id >= MAX_MATERIALS) {
            throw new IllegalArgumentException("Terrain material ids must be between 1 and " + (MAX_MATERIALS - 1)
                    + ": " + material);
        }
        if (material.getTop() == null || material.getTop().getAlbedo() == null) {
            throw new IllegalArgumentException("Terrain material " + material + " needs a top albedo texture");
        }
        for (TerrainMaterial.TextureSet set : new TerrainMaterial.TextureSet[] {material.getTop(),
                material.getSide()}) {
            if (set.getDisplacementScale() < 0F || set.getDisplacementMidLevel() < 0F
                    || set.getDisplacementMidLevel() > 1F) {
                throw new IllegalArgumentException("Terrain material " + material + " needs a displacement scale of "
                        + "at least 0 and a displacement mid level between 0 and 1");
            }
        }
        int[] light = material.getLight();
        if (light != null && (light.length != 3 || Arrays.stream(light).anyMatch(level -> level < 0 || level > 15))) {
            throw new IllegalArgumentException("Terrain material " + material + " needs light as [r, g, b] with "
                    + "levels from 0 to 15");
        }
        if (material.getGrass() < 0F || material.getGrass() > 1F) {
            throw new IllegalArgumentException("Terrain material " + material + " needs a grass density between 0 "
                    + "and 1");
        }
        if (byId.containsKey(id)) {
            throw new IllegalArgumentException("Duplicate terrain material id " + id);
        }
        if (material.getName() == null || byName.containsKey(material.getName())) {
            throw new IllegalArgumentException("Terrain materials need unique names: " + material);
        }
        byId.put(id, material);
        byName.put(material.getName(), material);
    }

    /**
     * @return The material with the id, or null.
     * */
    public TerrainMaterial get(int id) {
        return byId.get(id);
    }

    /**
     * @return The material with the name.
     * @throws IllegalArgumentException if there is none.
     * */
    public TerrainMaterial get(String name) {
        TerrainMaterial material = byName.get(name);
        if (material == null) {
            throw new IllegalArgumentException("No terrain material named " + name);
        }
        return material;
    }

    /**
     * @return Every material, ordered by id.
     * */
    public Collection<TerrainMaterial> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    /**
     * @return The material with the lowest id, used for solid points without a material.
     * */
    public TerrainMaterial first() {
        return byId.values().iterator().next();
    }
}
