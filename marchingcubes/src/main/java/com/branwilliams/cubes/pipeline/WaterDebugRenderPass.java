package com.branwilliams.cubes.pipeline;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicShaderProgram;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicVAO;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.water.WaterDebugMode;
import com.branwilliams.cubes.water.WaterMotion;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.world.GridKey;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

import java.util.function.Supplier;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.lwjgl.opengl.GL11.*;

/**
 * The water debug view: small markers at the grid points around the camera, colored by the mode (see
 * {@link WaterDebugMode}). Drawn over everything, so points under the water and inside the ground show.
 */
public class WaterDebugRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> {

    /** How far from the camera points are marked, in grid points. */
    private static final int RADIUS = 10;

    /** Active points are marked farther out, up to this many. */
    private static final int ACTIVE_RADIUS = 24;

    private static final int MAX_MARKERS = 5_000;

    private static final float MARKER_SIZE = 0.12F;

    /** Compression this deep (in cells of water above) shows as the hottest color. */
    private static final int COMPRESSION_SCALE_DEPTH = 24;

    private final CubesScene scene;

    private final Supplier<Camera> camera;

    private DynamicShaderProgram shaderProgram;

    private DynamicVAO lines;

    private int markers;

    public WaterDebugRenderPass(CubesScene scene, Supplier<Camera> camera) {
        this.scene = scene;
        this.camera = camera;
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            shaderProgram = new DynamicShaderProgram(VertexFormat.POSITION_COLOR, DynamicShaderProgram.VIEW_MATRIX);
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the water debug shader program!", e);
        }
        lines = new DynamicVAO(VertexFormat.POSITION_COLOR);
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        WaterDebugMode mode = scene.getWaterDebugMode();
        MarchingCubeWorld world = scene.getWorld();
        if (!mode.drawsMarkers() || world == null || world.getWater() == null) {
            return;
        }
        Vector3f eye = camera.get().getPosition();
        int cx = world.toNearestGrid(eye.x), cy = world.toNearestGrid(eye.y), cz = world.toNearestGrid(eye.z);
        float cube = world.getCubeSize();
        markers = 0;
        lines.begin();
        if (mode == WaterDebugMode.VELOCITY) {
            world.getWater().getMotion().forEachVelocity((key, packed) -> {
                int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
                if (markers < MAX_MARKERS && Math.abs(x - cx) <= ACTIVE_RADIUS && Math.abs(y - cy) <= ACTIVE_RADIUS
                        && Math.abs(z - cz) <= ACTIVE_RADIUS) {
                    markers++;
                    float vx = WaterMotion.x(packed), down = WaterMotion.down(packed), vz = WaterMotion.z(packed);
                    float fall = Math.min(1F, Math.max(0F, down));
                    float r = 0.3F + 3.7F * fall, g = 1.5F + 0.5F * fall, b = 4F * (1F - fall) + 0.2F;
                    vertex(x * cube, y * cube, z * cube, r, g, b);
                    vertex((x + vx * 0.5F) * cube, (y - down * 0.5F) * cube, (z + vz * 0.5F) * cube, r, g, b);
                }
            });
        } else if (mode == WaterDebugMode.ACTIVE) {
            WaterSimulation simulation = world.getWater();
            simulation.forEachActive(key -> {
                int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
                if (markers < MAX_MARKERS && Math.abs(x - cx) <= ACTIVE_RADIUS && Math.abs(y - cy) <= ACTIVE_RADIUS
                        && Math.abs(z - cz) <= ACTIVE_RADIUS) {
                    marker(x * cube, y * cube, z * cube, 4F, 0.6F, 0.2F);
                }
            });
        } else {
            for (int x = cx - RADIUS; x <= cx + RADIUS && markers < MAX_MARKERS; x++) {
                for (int y = cy - RADIUS; y <= cy + RADIUS; y++) {
                    for (int z = cz - RADIUS; z <= cz + RADIUS; z++) {
                        int amount = world.getWater(x, y, z);
                        if (amount > 0) {
                            float[] color = mode == WaterDebugMode.AMOUNT ? amountColor(amount)
                                    : compressionColor(amount);
                            marker(x * cube, y * cube, z * cube, color[0], color[1], color[2]);
                        }
                    }
                }
            }
        }
        if (markers == 0) {
            // Nothing to draw: leave the buffer clean for the next frame.
            lines.reset();
            return;
        }
        glDisable(GL_DEPTH_TEST);
        shaderProgram.bind();
        shaderProgram.setProjectionMatrix(renderContext.getProjection());
        shaderProgram.setViewMatrix(camera.get());
        shaderProgram.setModelMatrix(Transformable.empty());
        lines.draw(GL_LINES);
        ShaderProgram.unbind();
        glEnable(GL_DEPTH_TEST);
    }

    /**
     * Thin water is dark blue, a full cell bright cyan. HDR values, so they stay saturated after tone mapping.
     * */
    private static float[] amountColor(int amount) {
        float fill = Math.min(1F, amount / (float) WATER_FULL);
        return new float[] {0.2F * fill, 0.6F + 2.4F * fill, 1F + 3F * fill};
    }

    /**
     * Uncompressed water is gray; compression runs from yellow to red with depth.
     * */
    private static float[] compressionColor(int amount) {
        int excess = amount - WATER_FULL;
        if (excess <= 0) {
            return new float[] {0.6F, 0.6F, 0.6F};
        }
        float heat = Math.min(1F, excess / (float) (WaterSimulation.COMPRESSION * COMPRESSION_SCALE_DEPTH));
        return new float[] {4F, 4F * (1F - heat), 0.2F};
    }

    private void marker(float x, float y, float z, float r, float g, float b) {
        markers++;
        vertex(x - MARKER_SIZE, y, z, r, g, b);
        vertex(x + MARKER_SIZE, y, z, r, g, b);
        vertex(x, y - MARKER_SIZE, z, r, g, b);
        vertex(x, y + MARKER_SIZE, z, r, g, b);
        vertex(x, y, z - MARKER_SIZE, r, g, b);
        vertex(x, y, z + MARKER_SIZE, r, g, b);
    }

    private void vertex(float x, float y, float z, float r, float g, float b) {
        lines.position(x, y, z).color(r, g, b, 1F).endVertex();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (shaderProgram != null) {
            shaderProgram.destroy();
        }
    }
}
