package com.branwilliams.bundi.cloth.demo;

import com.branwilliams.bundi.cloth.pipeline.SphereRenderPass;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPipeline;
import com.branwilliams.bundi.engine.core.pipeline.passes.DisableWireframeRenderPass;
import com.branwilliams.bundi.engine.core.pipeline.passes.EnableWireframeRenderPass;
import com.branwilliams.bundi.engine.shader.modular.ModularRenderPass;
import com.branwilliams.bundi.engine.shader.modular.OutputTarget;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import com.branwilliams.bundi.engine.skybox.SkyboxRenderPass;

public class ClothRenderPipeline extends RenderPipeline<RenderContext> {

    public ClothRenderPipeline(ClothScene clothScene, RenderContext renderContext) {
        super(renderContext);
        addLast(new SkyboxRenderPass<>(clothScene::getCamera, clothScene::getSkybox));
        addLast(new EnableWireframeRenderPass<>(clothScene::isWireframe));
        addLast(new SphereRenderPass(clothScene::getCamera, clothScene::getSphere));
//        renderPipeline.addLast(new ClothRenderPass(this::getCamera, this));
        // Renders both cloths: one shader variant per vertex format and material format, compiled on first use.
        addLast(new ModularRenderPass<>(clothScene, clothScene::getCamera, OutputTarget.DIRECT,
                new LightingFeature(clothScene::getEnvironment)));
        addLast(new DisableWireframeRenderPass<>(clothScene::isWireframe));
    }
}
