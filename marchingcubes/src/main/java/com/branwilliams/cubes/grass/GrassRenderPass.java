package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.DirectionalLight;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.Fog;
import com.branwilliams.bundi.engine.shader.Frustum;
import com.branwilliams.bundi.engine.shader.PointLight;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.bundi.engine.texture.TextureData;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.branwilliams.cubes.terrain.TerrainTextureArrays;
import com.branwilliams.cubes.water.WaterShaders;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glDeleteVertexArrays;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;
import static org.lwjgl.opengl.GL31.glDrawElementsInstanced;
import static org.lwjgl.opengl.GL33.glVertexAttribDivisor;

/**
 * Draws the grass into the HDR buffer with the opaque geometry: after the terrain, before the water (which refracts
 * it). Each frame, every tile of every patch in reach is
 * <ol>
 *     <li>culled against the view frustum (its clumps' roots, grown by the furthest a blade can reach),</li>
 *     <li>split by kind of grass, and given a clump count, blades per clump and a level of detail by its nearest
 *     distance to the camera ({@link GrassSettings}),</li>
 *     <li>and drawn, kind by kind and level by level (fewest state changes), front to back within each.</li>
 * </ol>
 * A draw is instanced: each kind's model at the level of detail is the mesh, and every stored clump is
 * {@code clumpDivisor} instances, one per blade (the clump attributes advance once per that many instances). Grass
 * is two-sided, so back-face culling is off while it draws.
 */
public class GrassRenderPass extends RenderPass<HdrRenderContext> {

    private static final Logger log = LoggerFactory.getLogger(GrassRenderPass.class);

    public static final String[] UNIFORMS = {
            "projectionMatrix", "viewMatrix", "patchOrigin", "positionMin", "positionExtent", "cameraPosition",
            "time", "densityDistances", "minDensity", "rankFade", "clumpDistances", "maxWidening", "windDirection",
            "windStrength", "interactor", "heightRange", "widthRange", "clumpBlades", "clumpDivisor", "clumpRadius",
            "lean", "thicken", "terrainAlbedo", "materialLayers", "materialTiles", "groundColorLod",
            "sunDirection", "sunRadiance", "pointLightPosition", "pointLightRadiance", "pointLightAttenuation",
            "fogColor", "fogDensity", "rootColor", "bodyColor", "tipColor", "dryColor", "dryness",
            "groundColorAmount", "modelColorAmount", "textureColorAmount", "grassTexture", "textured",
            "alphaCutoff", "bakedLight_skyColor", "bakedLight_skyScale", "bakedLight_blockColor",
            "bakedLight_minimumAmbient", "bakedLight_enabled", "bakedLight_debug"
    };

    /** Vertex attributes: the clump (per instance) and the model (per vertex). */
    private static final int CLUMP_ROOT = 0, CLUMP_SHAPE = 1, CLUMP_LIGHT = 2, CLUMP_GROUND = 3, MESH_POSITION = 4,
            MESH_NORMAL = 5, MESH_UV = 6, MESH_COLOR = 7, MESH_SPINE = 8;

    /** Floats per model vertex: position, normal, uv, color, spine. */
    private static final int MESH_FLOATS = 14;

    private static final int TERRAIN_UNIT = 0, GRASS_TEXTURE_UNIT = 1;

    /** The terrain albedo's mip level the ground color is read from: a local average, not the texture's detail. */
    private static final float GROUND_COLOR_LOD = 4.5F;

    private static final Vector3f BLOCK_COLOR = new Vector3f(1F);

    private static final Vector3f MINIMUM_AMBIENT = new Vector3f(0.004F, 0.004F, 0.005F);

    private final GrassView view;

    private final Frustum frustum = new Frustum();

    private final List<Draw> draws = new ArrayList<>();

    /** Reused draw records, so drawing allocates nothing. */
    private final List<Draw> drawPool = new ArrayList<>();

    private final Vector3f vector = new Vector3f();

    private final Vector4f interactor = new Vector4f();

    private final Vector3f wind = new Vector3f();

    private final float[] materialLayers = new float[TerrainMaterialRegistry.MAX_MATERIALS];

    private final float[] materialTiles = new float[TerrainMaterialRegistry.MAX_MATERIALS];

    private ShaderProgram program;

    private int vao;

    /** The catalog the kinds were uploaded from, and their GPU resources by kind index. */
    private GrassCatalog uploadedCatalog;

    private KindBuffers[] kinds = new KindBuffers[0];

    /** The kinds' textures, one per distinct image: kinds cut from one atlas share it. */
    private final Map<ImageKey, Texture> textures = new HashMap<>();

    private int bladesDrawn;

    private int clumpsDrawn;

    private int drawCalls;

    public GrassRenderPass(GrassView view) {
        this.view = view;
    }

    /**
     * @return The grass program (grass.vert, grass.frag).
     * */
    public static ShaderProgram createProgram() throws ShaderInitializationException, ShaderUniformException {
        ShaderProgram program = new ShaderProgram();
        program.setVertexShader(WaterShaders.require("cubes/shaders/grass.vert"));
        program.setFragmentShader(WaterShaders.require("cubes/shaders/grass.frag"));
        program.link();
        for (String uniform : UNIFORMS) {
            program.createUniform(uniform, false);
        }
        return program;
    }

    @Override
    public void init(HdrRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            program = createProgram();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the grass shader", e);
        }
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        for (int attribute = CLUMP_ROOT; attribute <= MESH_SPINE; attribute++) {
            glEnableVertexAttribArray(attribute);
        }
        glBindVertexArray(0);
    }

    @Override
    public void render(HdrRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        bladesDrawn = 0;
        clumpsDrawn = 0;
        drawCalls = 0;
        GrassField grass = view.getGrass();
        GrassCatalog catalog = view.getGrassCatalog();
        TerrainTextureArrays terrain = view.getTerrainTextures();
        Camera camera = view.getCamera();
        if (grass == null || catalog == null || terrain == null || camera == null || !view.isGrassEnabled()) {
            return;
        }
        upload(catalog);
        Projection projection = renderContext.getProjection();
        frustum.update(projection, camera);
        collectDraws(grass, catalog, camera.getPosition());
        if (draws.isEmpty()) {
            return;
        }
        draws.sort(DRAW_ORDER);

        program.bind();
        bindFrameUniforms(projection, camera, terrain);
        glActiveTexture(GL_TEXTURE0 + TERRAIN_UNIT);
        terrain.getAlbedo().bind();
        glDisable(GL_CULL_FACE);
        glBindVertexArray(vao);

        int kind = -1, lod = -1, divisor = -1;
        GrassPatch patch = null;
        KindBuffers buffers = null;
        for (Draw draw : draws) {
            if (draw.kind != kind) {
                kind = draw.kind;
                lod = -1;
                buffers = kinds[kind];
                bindKind(catalog.getKinds().get(kind), buffers);
            }
            if (draw.lod != lod) {
                lod = draw.lod;
                bindMesh(buffers, lod, catalog.getKinds().get(kind).type());
            }
            if (draw.patch != patch) {
                patch = draw.patch;
                GrassPatchData data = patch.getData();
                program.setUniform("patchOrigin", vector.set(patch.getOriginX(), patch.getOriginY(),
                        patch.getOriginZ()));
                program.setUniform("positionMin", vector.set(data.positionMin()));
                program.setUniform("positionExtent", vector.set(data.positionExtent()));
            }
            if (draw.divisor != divisor) {
                divisor = draw.divisor;
                for (int attribute = CLUMP_ROOT; attribute <= CLUMP_GROUND; attribute++) {
                    glVertexAttribDivisor(attribute, divisor);
                }
                program.setUniform("clumpDivisor", divisor);
            }
            pointClumps(patch.getBuffer(), draw.firstClump);
            glDrawElementsInstanced(GL_TRIANGLES, buffers.indexCounts[lod], GL_UNSIGNED_INT, 0L,
                    draw.clumps * draw.divisor);
            clumpsDrawn += draw.clumps;
            bladesDrawn += draw.clumps * draw.divisor;
            drawCalls++;
        }

        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        glEnable(GL_CULL_FACE);
        glActiveTexture(GL_TEXTURE0 + GRASS_TEXTURE_UNIT);
        Texture.unbind();
        glActiveTexture(GL_TEXTURE0 + TERRAIN_UNIT);
        glBindTexture(org.lwjgl.opengl.GL30.GL_TEXTURE_2D_ARRAY, 0);
        ShaderProgram.unbind();
    }

    /** Kind, then level of detail (fewest state changes), then nearest first. */
    private static final Comparator<Draw> DRAW_ORDER = Comparator.<Draw>comparingInt(draw -> draw.kind)
            .thenComparingInt(draw -> draw.lod).thenComparingDouble(draw -> draw.distance);

    /**
     * Finds the tiles in view and in reach, and what to draw of each kind in them.
     * */
    private void collectDraws(GrassField grass, GrassCatalog catalog, Vector3f camera) {
        drawPool.addAll(draws);
        draws.clear();
        float reach = catalog.getReach();
        List<GrassCatalog.Kind> kindList = catalog.getKinds();
        grass.forEachPatch(patch -> {
            GrassPatchData data = patch.getData();
            if (data.kindCount() != kindList.size()) {
                return;
            }
            float tileSize = data.tileSize();
            for (int tileX = 0; tileX < data.tilesX(); tileX++) {
                for (int tileZ = 0; tileZ < data.tilesZ(); tileZ++) {
                    int tile = tileX * data.tilesZ() + tileZ;
                    if (data.tileClumps(tile) == 0) {
                        continue;
                    }
                    float minX = patch.getOriginX() + tileX * tileSize - reach;
                    float maxX = minX + tileSize + 2F * reach;
                    float minZ = patch.getOriginZ() + tileZ * tileSize - reach;
                    float maxZ = minZ + tileSize + 2F * reach;
                    float minY = patch.getOriginY() + data.tileMinY()[tile] - reach * 0.25F;
                    float maxY = patch.getOriginY() + data.tileMaxY()[tile] + reach;
                    float dx = Math.max(0F, Math.max(minX - camera.x, camera.x - maxX));
                    float dy = Math.max(0F, Math.max(minY - camera.y, camera.y - maxY));
                    float dz = Math.max(0F, Math.max(minZ - camera.z, camera.z - maxZ));
                    float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (distance >= GrassSettings.FADE_END_DISTANCE
                            || !frustum.insideFrustumAABB(minX, maxX, minY, maxY, minZ, maxZ)) {
                        continue;
                    }
                    // The densest any clump in the tile can be drawn at.
                    float density = Math.min(1F, GrassSettings.densityAt(distance));
                    int lod = GrassSettings.lodAt(distance);
                    for (int kind = 0; kind < data.kindCount(); kind++) {
                        int group = data.group(tile, kind);
                        int clumps = data.countBelow(group, density);
                        if (clumps == 0) {
                            continue;
                        }
                        Draw draw = drawPool.isEmpty() ? new Draw() : drawPool.remove(drawPool.size() - 1);
                        draw.patch = patch;
                        draw.kind = kind;
                        draw.lod = lod;
                        draw.firstClump = data.groupOffsets()[group];
                        draw.clumps = clumps;
                        draw.divisor = GrassSettings.drawnBlades(distance, kindList.get(kind).bladesPerClump());
                        draw.distance = distance;
                        draws.add(draw);
                    }
                }
            }
        });
    }

    private void bindFrameUniforms(Projection projection, Camera camera, TerrainTextureArrays terrain) {
        program.setUniform("projectionMatrix", projection.toProjectionMatrix());
        program.setUniform("viewMatrix", camera.toViewMatrix());
        program.setUniform("cameraPosition", camera.getPosition());
        program.setUniform("time", view.getTime());
        program.setUniform("densityDistances", new Vector4f(GrassSettings.DENSITY_FULL_DISTANCE,
                GrassSettings.DENSITY_MIN_DISTANCE, GrassSettings.FADE_START_DISTANCE,
                GrassSettings.FADE_END_DISTANCE));
        program.setUniform("minDensity", GrassSettings.MIN_DENSITY);
        program.setUniform("rankFade", GrassSettings.RANK_FADE);
        program.setUniform("clumpDistances", new Vector2f(GrassSettings.CLUMP_FULL_DISTANCE,
                GrassSettings.CLUMP_SINGLE_DISTANCE));
        program.setUniform("maxWidening", GrassSettings.MAX_WIDENING);
        view.getWind(wind);
        float windLength = (float) Math.sqrt(wind.x * wind.x + wind.y * wind.y);
        program.setUniform("windDirection", new Vector3f(wind.x / windLength, 0F, wind.y / windLength));
        program.setUniform("windStrength", wind.z);
        if (!view.getGrassInteractor(interactor)) {
            interactor.set(0F, -1e6F, 0F, 0F);
        }
        program.setUniform("interactor", interactor);

        program.setUniform("terrainAlbedo", TERRAIN_UNIT);
        program.setUniform("grassTexture", GRASS_TEXTURE_UNIT);
        for (int material = 0; material < materialLayers.length; material++) {
            float[] layers = terrain.getMaterialLayers(material);
            materialLayers[material] = layers == null ? 0F : layers[0];
            materialTiles[material] = layers == null ? 0.25F : layers[2];
        }
        program.setUniform("materialLayers", materialLayers);
        program.setUniform("materialTiles", materialTiles);
        program.setUniform("groundColorLod", GROUND_COLOR_LOD);

        DirectionalLight sun = view.getSun();
        program.setUniform("sunDirection", sun.getDirection());
        program.setUniform("sunRadiance", sun.getRadiance(new Vector3f()));
        PointLight light = view.getPlayerLight();
        if (light != null) {
            program.setUniform("pointLightPosition", light.getPosition());
            program.setUniform("pointLightRadiance", light.getRadiance(new Vector3f()));
            program.setUniform("pointLightAttenuation", new Vector3f(light.getAttenuation().getConstant(),
                    light.getAttenuation().getLinear(), light.getAttenuation().getQuadratic()));
        } else {
            program.setUniform("pointLightRadiance", new Vector3f());
            program.setUniform("pointLightAttenuation", new Vector3f(1F, 0F, 0F));
        }

        Environment environment = view.getEnvironment();
        Fog fog = environment == null ? null : environment.getFog();
        if (fog == null) {
            program.setUniform("fogColor", new Vector3f());
            program.setUniform("fogDensity", 0F);
        } else {
            Vector4f color = fog.getColor();
            program.setUniform("fogColor", new Vector3f(srgbToLinear(color.x), srgbToLinear(color.y),
                    srgbToLinear(color.z)));
            program.setUniform("fogDensity", fog.getDensity());
        }
        program.setUniform("bakedLight_skyColor", environment == null ? new Vector3f() : environment.getAmbient());
        program.setUniform("bakedLight_skyScale", 1F);
        program.setUniform("bakedLight_blockColor", BLOCK_COLOR);
        program.setUniform("bakedLight_minimumAmbient", MINIMUM_AMBIENT);
        program.setUniform("bakedLight_enabled", view.isBakedLightEnabled() ? 1F : 0F);
        program.setUniform("bakedLight_debug", view.isLightDebugView() ? 1F : 0F);
    }

    /**
     * Sets the uniforms of a kind of grass and binds its texture.
     * */
    private void bindKind(GrassCatalog.Kind kind, KindBuffers buffers) {
        GrassType type = kind.type();
        program.setUniform("heightRange", new Vector2f(kind.height()[0], kind.height()[1]));
        program.setUniform("widthRange", new Vector2f(kind.width()[0], kind.width()[1]));
        program.setUniform("clumpBlades", kind.bladesPerClump());
        program.setUniform("clumpRadius", kind.clumpRadius());
        program.setUniform("lean", kind.lean());
        program.setUniform("rootColor", buffers.rootColor);
        program.setUniform("bodyColor", buffers.bodyColor);
        program.setUniform("tipColor", buffers.tipColor);
        program.setUniform("dryColor", buffers.dryColor);
        program.setUniform("dryness", type.getDryness());
        program.setUniform("groundColorAmount", type.getGroundColor());
        program.setUniform("modelColorAmount", type.getModelColor());
        program.setUniform("textureColorAmount", type.getTextureColor());
        glActiveTexture(GL_TEXTURE0 + GRASS_TEXTURE_UNIT);
        if (buffers.texture != null) {
            buffers.texture.bind();
        } else {
            Texture.unbind();
        }
    }

    /**
     * Points the model attributes at a kind's mesh for a level of detail, and sets what depends on the mesh.
     * */
    private void bindMesh(KindBuffers buffers, int lod, GrassType type) {
        int stride = MESH_FLOATS * Float.BYTES;
        glBindBuffer(GL_ARRAY_BUFFER, buffers.vertexBuffers[lod]);
        glVertexAttribPointer(MESH_POSITION, 3, GL_FLOAT, false, stride, 0L);
        glVertexAttribPointer(MESH_NORMAL, 3, GL_FLOAT, false, stride, 3L * Float.BYTES);
        glVertexAttribPointer(MESH_UV, 2, GL_FLOAT, false, stride, 6L * Float.BYTES);
        glVertexAttribPointer(MESH_COLOR, 4, GL_FLOAT, false, stride, 8L * Float.BYTES);
        glVertexAttribPointer(MESH_SPINE, 2, GL_FLOAT, false, stride, 12L * Float.BYTES);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers.indexBuffers[lod]);
        program.setUniform("thicken", buffers.flat[lod] ? type.getThicken() : 0F);
        boolean textured = buffers.texture != null && buffers.textured[lod];
        program.setUniform("textured", textured ? 1F : 0F);
        program.setUniform("alphaCutoff", textured ? buffers.alphaCutoffs[lod] : 0F);
    }

    /**
     * Points the clump attributes at a patch's clumps, so instance 0 of the next draw is the given clump.
     * */
    private void pointClumps(int buffer, int firstClump) {
        long base = (long) firstClump * GrassScatter.STRIDE;
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glVertexAttribPointer(CLUMP_ROOT, 4, GL_UNSIGNED_SHORT, true, GrassScatter.STRIDE, base);
        glVertexAttribPointer(CLUMP_SHAPE, 4, GL_UNSIGNED_BYTE, true, GrassScatter.STRIDE, base + 8);
        glVertexAttribPointer(CLUMP_LIGHT, 4, GL_UNSIGNED_BYTE, true, GrassScatter.STRIDE, base + 12);
        glVertexAttribPointer(CLUMP_GROUND, 4, GL_UNSIGNED_BYTE, true, GrassScatter.STRIDE, base + 16);
    }

    // --- Uploading the kinds

    /**
     * Uploads every kind's models and textures, once per catalog.
     * */
    private void upload(GrassCatalog catalog) {
        if (catalog == uploadedCatalog) {
            return;
        }
        destroyKinds();
        uploadedCatalog = catalog;
        kinds = new KindBuffers[catalog.getKinds().size()];
        for (GrassCatalog.Kind kind : catalog.getKinds()) {
            kinds[kind.index()] = new KindBuffers(kind, this::texture);
        }
        log.info("Uploaded {} kinds of grass with {} textures", kinds.length, textures.size());
    }

    /**
     * @return The texture of a model's image, decoded once for every model with the same image; null if it can't be.
     * */
    private Texture texture(GrassModel model) {
        ImageKey key = new ImageKey(model.getImage());
        if (!textures.containsKey(key)) {
            textures.put(key, loadTexture(model.getImage(), model.getName()));
        }
        return textures.get(key);
    }

    private void destroyKinds() {
        for (KindBuffers buffers : kinds) {
            if (buffers != null) {
                buffers.destroy();
            }
        }
        kinds = new KindBuffers[0];
        for (Texture texture : textures.values()) {
            if (texture != null) {
                texture.destroy();
            }
        }
        textures.clear();
        uploadedCatalog = null;
    }

    /**
     * @return The image as an sRGB texture with mipmaps, or null if it can't be decoded.
     * */
    private static Texture loadTexture(byte[] image, String name) {
        ByteBuffer encoded = MemoryUtil.memAlloc(image.length);
        try {
            encoded.put(image).flip();
            int[] width = new int[1], height = new int[1], channels = new int[1];
            ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, width, height, channels, 4);
            if (pixels == null) {
                log.error("Unable to decode the texture of {}: {}", name, STBImage.stbi_failure_reason());
                return null;
            }
            // The texture frees the pixels once uploaded, as the engine's TextureLoader relies on: freeing them here
            // as well would free them twice.
            Texture texture = Texture.srgb(new TextureData(width[0], height[0], 4, GL_RGBA, pixels), true);
            texture.bind();
            texture.repeatEdges();
            texture.linearFilter(true);
            Texture.unbind();
            return texture;
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    /**
     * @return The blades drawn last frame.
     * */
    public int getBladesDrawn() {
        return bladesDrawn;
    }

    public int getClumpsDrawn() {
        return clumpsDrawn;
    }

    public int getDrawCalls() {
        return drawCalls;
    }

    @Override
    public void destroy() {
        super.destroy();
        destroyKinds();
        if (program != null) {
            program.destroy();
        }
        if (vao != 0) {
            glDeleteVertexArrays(vao);
        }
    }

    /**
     * The sRGB transfer function, as the terrain's fog decodes its color.
     * */
    private static float srgbToLinear(float value) {
        return value <= 0.04045F ? value / 12.92F : (float) Math.pow((value + 0.055F) / 1.055F, 2.4F);
    }

    /**
     * A kind's models (per level of detail), texture and colors on the GPU.
     */
    private static final class KindBuffers {

        final int[] vertexBuffers;

        final int[] indexBuffers;

        final int[] indexCounts;

        final boolean[] flat;

        final boolean[] textured;

        final float[] alphaCutoffs;

        /** Shared with other kinds: the render pass owns it. */
        final Texture texture;

        final Vector3f rootColor, bodyColor, tipColor, dryColor;

        KindBuffers(GrassCatalog.Kind kind, java.util.function.Function<GrassModel, Texture> textures) {
            GrassModel[] lods = kind.lods();
            vertexBuffers = new int[lods.length];
            indexBuffers = new int[lods.length];
            indexCounts = new int[lods.length];
            flat = new boolean[lods.length];
            textured = new boolean[lods.length];
            alphaCutoffs = new float[lods.length];
            Texture loaded = null;
            for (int lod = 0; lod < lods.length; lod++) {
                GrassModel model = lods[lod];
                vertexBuffers[lod] = glGenBuffers();
                indexBuffers[lod] = glGenBuffers();
                indexCounts[lod] = model.getIndices().length;
                flat[lod] = model.isFlat();
                textured[lod] = model.getImage() != null;
                alphaCutoffs[lod] = model.getAlphaCutoff();
                uploadMesh(model, vertexBuffers[lod], indexBuffers[lod]);
                if (loaded == null && model.getImage() != null) {
                    loaded = textures.apply(model);
                }
            }
            texture = loaded;
            GrassType type = kind.type();
            rootColor = GrassCatalog.Kind.linearColor(type.getRootColor());
            bodyColor = GrassCatalog.Kind.linearColor(type.getBodyColor());
            tipColor = GrassCatalog.Kind.linearColor(type.getTipColor());
            dryColor = GrassCatalog.Kind.linearColor(type.getDryColor());
        }

        private static void uploadMesh(GrassModel model, int vertexBuffer, int indexBuffer) {
            int vertices = model.vertexCount();
            FloatBuffer data = MemoryUtil.memAllocFloat(vertices * MESH_FLOATS);
            IntBuffer indices = MemoryUtil.memAllocInt(model.getIndices().length);
            try {
                for (int v = 0; v < vertices; v++) {
                    data.put(model.getPositions(), v * 3, 3);
                    data.put(model.getNormals(), v * 3, 3);
                    data.put(model.getUvs(), v * 2, 2);
                    data.put(model.getColors(), v * 4, 4);
                    data.put(model.getSpines(), v * 2, 2);
                }
                data.flip();
                indices.put(model.getIndices()).flip();
                glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer);
                glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW);
                glBindBuffer(GL_ARRAY_BUFFER, 0);
                // The element buffer binding belongs to whichever vertex array is bound: none here.
                glBindVertexArray(0);
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices, GL_STATIC_DRAW);
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
            } finally {
                MemoryUtil.memFree(data);
                MemoryUtil.memFree(indices);
            }
        }

        void destroy() {
            for (int lod = 0; lod < vertexBuffers.length; lod++) {
                glDeleteBuffers(vertexBuffers[lod]);
                glDeleteBuffers(indexBuffers[lod]);
            }
        }
    }

    /**
     * An encoded image compared by its bytes.
     */
    private static final class ImageKey {

        private final byte[] bytes;

        private final int hash;

        ImageKey(byte[] bytes) {
            this.bytes = bytes;
            this.hash = Arrays.hashCode(bytes);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ImageKey key && key.hash == hash && Arrays.equals(key.bytes, bytes);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static final class Draw {
        GrassPatch patch;
        int kind;
        int lod;
        int firstClump;
        int clumps;
        int divisor;
        float distance;
    }
}
