package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.texture.ImageResampler;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.bundi.engine.texture.TextureArray;
import com.branwilliams.bundi.engine.texture.TextureData;
import com.branwilliams.bundi.engine.texture.TextureLoader;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * The textures of every terrain material, packed into three array textures with one layer per texture set:
 * <ul>
 *     <li>albedo, stored as sRGB</li>
 *     <li>tangent-space normal maps</li>
 *     <li>"ORM": ambient occlusion in red, roughness in green, metallic in blue and height (the displacement map)
 *     in alpha, 0.5 for sets without one</li>
 * </ul>
 * All layers share one resolution. Source images of other sizes are resized when loading, so the resolution bounds
 * memory: each layer costs about 4/3 * resolution^2 * 4 bytes per array, with mipmaps.
 */
public class TerrainTextureArrays implements Destructible {

    /** The default layer resolution. */
    public static final int DEFAULT_RESOLUTION = 512;

    private static final Logger log = LoggerFactory.getLogger(TerrainTextureArrays.class);

    private final TextureArray albedo;

    private final TextureArray normal;

    private final TextureArray orm;

    /** Per material id: top layer, side layer, tile. */
    private final Map<Integer, float[]> materialLayers = new HashMap<>();

    /** Per material id: top displacement scale and mid level, side displacement scale and mid level. */
    private final Map<Integer, float[]> materialDisplacement = new HashMap<>();

    private float maxDisplacementScale;

    private final int resolution;

    public TerrainTextureArrays(TerrainMaterialRegistry registry, TextureLoader textureLoader, int resolution)
            throws IOException {
        this.resolution = resolution;

        // Each distinct texture set becomes one layer.
        Map<String, Integer> layerByKey = new LinkedHashMap<>();
        List<TerrainMaterial.TextureSet> sets = new ArrayList<>();
        for (TerrainMaterial material : registry.all()) {
            int top = layerFor(material.getTop(), layerByKey, sets);
            int side = layerFor(material.getSide(), layerByKey, sets);
            materialLayers.put(material.getId(), new float[] {top, side, material.getTile()});
            TerrainMaterial.TextureSet topSet = material.getTop();
            TerrainMaterial.TextureSet sideSet = material.getSide();
            materialDisplacement.put(material.getId(), new float[] {
                    topSet.getDisplacementScale(), topSet.getDisplacementMidLevel(),
                    sideSet.getDisplacementScale(), sideSet.getDisplacementMidLevel()});
            maxDisplacementScale = Math.max(maxDisplacementScale,
                    Math.max(topSet.getDisplacementScale(), sideSet.getDisplacementScale()));
        }

        albedo = new TextureArray(resolution, resolution, sets.size(), Texture.TextureType.SRGB_ALPHA);
        normal = new TextureArray(resolution, resolution, sets.size(), Texture.TextureType.COLOR);
        orm = new TextureArray(resolution, resolution, sets.size(), Texture.TextureType.COLOR);

        for (int layer = 0; layer < sets.size(); layer++) {
            TerrainMaterial.TextureSet set = sets.get(layer);
            upload(albedo, layer, loadRgba(textureLoader, set.getAlbedo(), new float[] {1F, 1F, 1F, 1F}));
            upload(normal, layer, loadRgba(textureLoader, set.getNormal(), new float[] {0.5F, 0.5F, 1F, 1F}));
            upload(orm, layer, packOrm(textureLoader, set));
        }
        albedo.finish();
        normal.finish();
        orm.finish();
        log.info("Terrain textures: {} layers at {}x{} for {} materials", sets.size(), resolution, resolution,
                materialLayers.size());
    }

    private static int layerFor(TerrainMaterial.TextureSet set, Map<String, Integer> layerByKey,
                                List<TerrainMaterial.TextureSet> sets) {
        return layerByKey.computeIfAbsent(set.key(), key -> {
            sets.add(set);
            return sets.size() - 1;
        });
    }

    /**
     * @return The image at the path resized to the layer resolution as RGBA floats, or a solid fill if path is null.
     * */
    private float[] loadRgba(TextureLoader textureLoader, String path, float[] fill) throws IOException {
        if (path == null) {
            float[] solid = new float[resolution * resolution * 4];
            for (int i = 0; i < solid.length; i++) {
                solid[i] = fill[i % 4];
            }
            return solid;
        }
        // Terrain textures ship with the module, as classpath resources.
        TextureData data = textureLoader.loadTextureFromResource(path);
        try {
            if (data.getWidth() != resolution || data.getHeight() != resolution) {
                log.debug("Resizing {} from {}x{} to {}x{}", path, data.getWidth(), data.getHeight(), resolution,
                        resolution);
            }
            return ImageResampler.resizeToRgba(data, resolution, resolution);
        } finally {
            data.destroy();
        }
    }

    private float[] packOrm(TextureLoader textureLoader, TerrainMaterial.TextureSet set) throws IOException {
        float[] ao = loadRgba(textureLoader, set.getAo(), new float[] {1F, 1F, 1F, 1F});
        float[] roughness = loadRgba(textureLoader, set.getRoughness(),
                new float[] {set.getRoughnessValue(), 0F, 0F, 1F});
        float[] metallic = loadRgba(textureLoader, set.getMetallic(),
                new float[] {set.getMetallicValue(), 0F, 0F, 1F});
        float[] height = loadRgba(textureLoader, set.getDisplacement(), new float[] {0.5F, 0F, 0F, 1F});
        float[] packed = new float[resolution * resolution * 4];
        for (int i = 0; i < resolution * resolution; i++) {
            packed[i * 4] = ao[i * 4];
            packed[i * 4 + 1] = roughness[i * 4];
            packed[i * 4 + 2] = metallic[i * 4];
            packed[i * 4 + 3] = height[i * 4];
        }
        return packed;
    }

    private static void upload(TextureArray array, int layer, float[] rgba) {
        ByteBuffer buffer = ImageResampler.toRgba8(rgba);
        try {
            array.uploadLayer(layer, buffer);
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    /**
     * @return The material's top layer, side layer and tile, or null for an unknown id.
     * */
    public float[] getMaterialLayers(int materialId) {
        return materialLayers.get(materialId);
    }

    /**
     * @return The material's top displacement scale and mid level, then its side displacement scale and mid level,
     * or null for an unknown id. Scales are 0 for texture sets without a displacement map.
     * */
    public float[] getMaterialDisplacement(int materialId) {
        return materialDisplacement.get(materialId);
    }

    /**
     * @return The largest displacement scale of any material, in world units.
     * */
    public float getMaxDisplacementScale() {
        return maxDisplacementScale;
    }

    public Set<Integer> getMaterialIds() {
        return Collections.unmodifiableSet(materialLayers.keySet());
    }

    public TextureArray getAlbedo() {
        return albedo;
    }

    public TextureArray getNormal() {
        return normal;
    }

    public TextureArray getOrm() {
        return orm;
    }

    public int getResolution() {
        return resolution;
    }

    @Override
    public void destroy() {
        albedo.destroy();
        normal.destroy();
        orm.destroy();
    }
}
