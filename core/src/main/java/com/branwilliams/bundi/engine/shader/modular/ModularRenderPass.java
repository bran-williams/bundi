package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.material.MaterialFormat;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.Frustum;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.shape.AABB3f;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.GL_TRIANGLES;
import static org.lwjgl.opengl.GL40.GL_PATCHES;
import static org.lwjgl.opengl.GL40.GL_PATCH_VERTICES;
import static org.lwjgl.opengl.GL40.glPatchParameteri;

/**
 * Forward-renders {@link Renderable}s with a modular {@link Material}, drawn from one or more
 * {@link RenderableSource}s. By default the only source is the scene's entities ({@link EntityRenderableSource}):
 * every entity with a {@link Transformable}, a {@link Mesh} and a {@link Material}.
 * <br/><br/>
 * Renderables are grouped by shader variant (vertex format, material format and shading model), and each variant is
 * compiled once by a {@link ShaderVariantCache}. Within a variant they are drawn in the order their sources visit
 * them, and a material is bound only when it changes.
 * <br/><br/>
 * Renderables with bounds are frustum culled. Meshes with nothing to draw are skipped. Tessellated variants (see
 * {@link ShaderBuildContext#enableTessellation()}) draw triangle meshes as patches.
 */
public class ModularRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    private record VariantKey(VertexFormat<?> vertexFormat, MaterialFormat materialFormat,
                              ShadingModel shadingModel) {}

    private static final Logger log = LoggerFactory.getLogger(ModularRenderPass.class);

    private final Supplier<Camera> camera;

    private final OutputTarget outputTarget;

    private final List<ShaderFeature> features;

    private final List<RenderableSource> sources = new ArrayList<>();

    private final ShaderVariantCache shaderCache;

    private final boolean ownsShaderCache;

    private final Map<VariantKey, List<Renderable>> groups = new LinkedHashMap<>();

    /** Groups renderables into {@link #groups}; one instance, so visiting allocates nothing. */
    private final Consumer<Renderable> collector = this::collect;

    private final Frustum frustum = new Frustum();

    private final Set<Mesh> warnedNonTriangleMeshes = Collections.newSetFromMap(new WeakHashMap<>());

    private Supplier<Float> exposure = () -> 1F;

    /**
     * Draws the scene's entities.
     * */
    public ModularRenderPass(Scene scene, Supplier<Camera> camera, OutputTarget outputTarget,
                             ShaderFeature... features) {
        this(List.of(EntityRenderableSource.of(scene)), camera, outputTarget, Arrays.asList(features),
                new ShaderVariantCache(), true);
    }

    /**
     * Draws the scene's entities.
     *
     * @param shaderCache A cache shared with other passes. It is not destroyed with this pass.
     * */
    public ModularRenderPass(Scene scene, Supplier<Camera> camera, OutputTarget outputTarget,
                             List<ShaderFeature> features, ShaderVariantCache shaderCache) {
        this(List.of(EntityRenderableSource.of(scene)), camera, outputTarget, features, shaderCache, false);
    }

    /**
     * Draws what the sources supply, in order. Include {@link EntityRenderableSource#of(Scene)} to also draw the
     * scene's entities.
     * */
    public ModularRenderPass(List<? extends RenderableSource> sources, Supplier<Camera> camera,
                             OutputTarget outputTarget, ShaderFeature... features) {
        this(sources, camera, outputTarget, Arrays.asList(features), new ShaderVariantCache(), true);
    }

    private ModularRenderPass(List<? extends RenderableSource> sources, Supplier<Camera> camera,
                              OutputTarget outputTarget, List<ShaderFeature> features, ShaderVariantCache shaderCache,
                              boolean ownsShaderCache) {
        this.sources.addAll(sources);
        this.camera = camera;
        this.outputTarget = outputTarget;
        this.features = List.copyOf(features);
        this.shaderCache = shaderCache;
        this.ownsShaderCache = ownsShaderCache;
    }

    /**
     * Adds a source, drawn after those already added.
     * */
    public ModularRenderPass<CurrentContext> addSource(RenderableSource source) {
        sources.add(source);
        return this;
    }

    /**
     * Sets the exposure used by {@link OutputTarget#LDR_TONEMAPPED}.
     * */
    public ModularRenderPass<CurrentContext> setExposure(Supplier<Float> exposure) {
        this.exposure = exposure;
        return this;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        Camera camera = this.camera.get();
        frustum.update(renderContext.getProjection(), camera);

        for (List<Renderable> group : groups.values()) {
            group.clear();
        }
        for (RenderableSource source : sources) {
            source.forEach(collector);
        }

        FrameContext frame = new FrameContext(renderContext.getProjection(), camera, exposure.get());
        for (Map.Entry<VariantKey, List<Renderable>> group : groups.entrySet()) {
            if (group.getValue().isEmpty()) {
                continue;
            }
            VariantKey key = group.getKey();
            ModularShaderProgram program = shaderCache.get(key.vertexFormat(), key.materialFormat(),
                    key.shadingModel(), features, outputTarget);
            if (program == null) {
                continue;
            }

            program.bind();
            program.bindFrame(frame);
            boolean patches = program.isTessellated();
            if (patches) {
                glPatchParameteri(GL_PATCH_VERTICES, 3);
            }
            Material boundMaterial = null;
            for (Renderable renderable : group.getValue()) {
                Material material = renderable.getMaterial();
                if (material != boundMaterial) {
                    program.setMaterial(material);
                    boundMaterial = material;
                }
                Mesh mesh = renderable.getMesh();
                if (patches && mesh.getRenderMode() != GL_TRIANGLES) {
                    if (warnedNonTriangleMeshes.add(mesh)) {
                        log.warn("Skipping a mesh drawn as primitive type {}: the program {} is tessellated and "
                                + "draws triangles only.", mesh.getRenderMode(), key);
                    }
                    continue;
                }
                program.setModelMatrix(renderable.getTransform());
                if (patches) {
                    MeshRenderer.render(mesh, null, GL_PATCHES);
                } else {
                    MeshRenderer.render(mesh, null);
                }
            }
        }
        ShaderProgram.unbind();
    }

    private void collect(Renderable renderable) {
        Material material = renderable.getMaterial();
        Mesh mesh = renderable.getMesh();
        if (material == null || mesh == null || renderable.getTransform() == null || !material.isModular()
                || mesh.getVertexFormat() == null || !hasGeometry(mesh)) {
            return;
        }
        AABB3f bounds = renderable.getBounds();
        if (bounds != null && !frustum.insideFrustumAABB(bounds)) {
            return;
        }
        VariantKey key = new VariantKey(mesh.getVertexFormat(), material.getMaterialFormat(),
                material.getShadingModel());
        groups.computeIfAbsent(key, k -> new ArrayList<>()).add(renderable);
    }

    private static boolean hasGeometry(Mesh mesh) {
        return mesh.hasIndices() ? mesh.getIndiceCount() > 0 : mesh.getVertexCount() > 0;
    }

    public ShaderVariantCache getShaderCache() {
        return shaderCache;
    }

    @Override
    public void destroy() {
        super.destroy();
        if (ownsShaderCache) {
            shaderCache.destroy();
        }
    }
}
