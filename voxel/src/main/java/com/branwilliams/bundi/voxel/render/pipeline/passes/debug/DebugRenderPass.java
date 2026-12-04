package com.branwilliams.bundi.voxel.render.pipeline.passes.debug;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.font.BasicFontRenderer;
import com.branwilliams.bundi.engine.font.FontRenderer;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicShaderProgram;
import com.branwilliams.bundi.voxel.scene.VoxelPlayGameScene;
import com.branwilliams.bundi.voxel.components.MovementComponent;
import com.branwilliams.bundi.voxel.components.PlayerState;
import com.branwilliams.bundi.voxel.render.pipeline.VoxelRenderContext;
import org.joml.Vector3f;

import java.awt.*;

import static org.lwjgl.opengl.GL11.*;

/**
 * @author Brandon
 * @since August 10, 2019
 */
public class DebugRenderPass extends RenderPass<VoxelRenderContext> {

    private static final int DEBUG_TITLE_COLOR = 0xFF999999;

    private final VoxelPlayGameScene scene;

    private DynamicShaderProgram dynamicShaderProgram;

    private FontRenderer fontRenderer;

    public DebugRenderPass(VoxelPlayGameScene scene) {
        this.scene = scene;
    }

    @Override
    public void init(VoxelRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            dynamicShaderProgram = new DynamicShaderProgram();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            e.printStackTrace();
        }
        fontRenderer = new BasicFontRenderer();
        fontRenderer.setFont(new Font("Roboto", Font.PLAIN, 24), true);

    }

    @Override
    public void render(VoxelRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        if (scene.isLocked())
            return;

        glDisable(GL_DEPTH_TEST);
        dynamicShaderProgram.bind();
        dynamicShaderProgram.setProjectionMatrix(renderContext.getOrthoProjection());
        dynamicShaderProgram.setModelMatrix(Transformable.empty());

        PlayerState playerState = scene.getPlayerState();
        Transformable playerTransform = scene.getPlayer().getComponent(Transformable.class);
        MovementComponent movementComponent = scene.getPlayer().getComponent(MovementComponent.class);

        int y = 2;

        y += drawTitledString("FPS:", " " + engine.getFrames(), 2, y, 0xFFFFFFFF);
        y += drawTitledString("onGround:", " " + playerState.isOnGround(), 2, y, 0xFFFFFFFF);
        y += drawVector("Position", playerTransform.getPosition(), 2, y, 0xFFFFFFFF);
        y += drawVector("Velocity", movementComponent.getVelocity(), 2, y, 0xFFFFFFFF);
        y += drawVector("Acceleration", movementComponent.getAcceleration(), 2, y, 0xFFFFFFFF);
        y += drawVector("Facing", scene.getCamera().getFacingDirection(), 2, y, 0xFFFFFFFF);
        y += drawVector("SunPos", scene.getAtmosphere().getSun().getDirection(), 2, y, 0xFFFFFFFF);

        ShaderProgram.unbind();
    }

    private int drawVector(String title, Vector3f vector, int x, int y, int color) {
        String vectorString = String.format(" X %.3f Y %.3f Z %.3f", vector.x, vector.y, vector.z);
        return drawTitledString(title, vectorString, x, y, color);
    }

    private int drawTitledString(String title, String string, int x, int y, int color) {
        int padding = 2;
        fontRenderer.drawStringWithShadow(title, x, y, DEBUG_TITLE_COLOR);
        fontRenderer.drawStringWithShadow(string,
                x + fontRenderer.getFontData().getStringWidth(title) + padding, y, color);
        return fontRenderer.getFontData().getFontHeight();
    }

    @Override
    public void destroy() {
        super.destroy();
        this.dynamicShaderProgram.destroy();
        this.fontRenderer.destroy();
    }

}
