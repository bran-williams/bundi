package com.branwilliams.bundi.voxel.render.pipeline.passes;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.IComponentMatcher;
import com.branwilliams.bundi.engine.ecs.IEntity;
import com.branwilliams.bundi.engine.model.Model;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.modular.*;
import com.branwilliams.bundi.engine.shader.modular.features.FogFeature;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import com.branwilliams.bundi.voxel.render.pipeline.VoxelRenderContext;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;


public class CowRenderPass extends RenderPass<VoxelRenderContext> {

    private final Scene scene;

    private final Supplier<Camera> camera;

    private final IComponentMatcher componentMatcher;

    private final ShaderVariantCache shaderCache = new ShaderVariantCache();

    private List<ShaderFeature> features;

    private final Environment environment = new Environment(new Fog(0.025F),
            new PointLight[]{}, new DirectionalLight[] {
                    new DirectionalLight(new Vector3f(-0.2F, -1.0F, -0.3F), new Vector3f(0.4F), 1F)
    }, new SpotLight[]{});

    {
        environment.setAmbient(new Vector3f(0.2F));
    }

    public CowRenderPass(Scene scene, Supplier<Camera> camera) {
        this.scene = scene;
        this.camera = camera;
        this.componentMatcher = scene.getEs().matcher(Transformable.class, Model.class);
    }

    @Override
    public void init(VoxelRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        features = Arrays.asList(new LightingFeature(() -> environment), new FogFeature(() -> environment));
    }

    @Override
    public void render(VoxelRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        FrameContext frame = new FrameContext(renderContext.getProjection(), camera.get());

        for (IEntity entity : scene.getEs().getEntities(componentMatcher)) {
            Transformable transformable = entity.getComponent(Transformable.class);
            Model model = entity.getComponent(Model.class);

            for (Map.Entry<Material, List<Mesh>> entry : model.getData().entrySet()) {
                Material material = entry.getKey();
                for (Mesh mesh : entry.getValue()) {
                    ModularShaderProgram program = shaderCache.get(mesh.getVertexFormat(),
                            material.getMaterialFormat(), material.getShadingModel(), features, OutputTarget.DIRECT);
                    if (program == null) {
                        continue;
                    }
                    program.bind();
                    program.bindFrame(frame);
                    program.setMaterial(material);
                    program.setModelMatrix(transformable);
                    MeshRenderer.render(mesh, null);
                }
            }
        }

        ShaderProgram.unbind();
    }

    @Override
    public void destroy() {
        super.destroy();
        shaderCache.destroy();
    }
}
