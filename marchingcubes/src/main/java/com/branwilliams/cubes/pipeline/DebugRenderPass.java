package com.branwilliams.cubes.pipeline;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderContext;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.WindowListener;
import com.branwilliams.bundi.engine.ecs.IComponentMatcher;
import com.branwilliams.bundi.engine.font.BasicFontRenderer;
import com.branwilliams.bundi.engine.font.FontData;
import com.branwilliams.bundi.engine.font.FontRenderer;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.*;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicShaderProgram;
import com.branwilliams.bundi.engine.shader.dynamic.DynamicVAO;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.DebugGridMesh;
import com.branwilliams.cubes.DebugOriginMesh;
import com.branwilliams.cubes.PlayerState;
import com.branwilliams.cubes.grass.GrassField;
import com.branwilliams.cubes.grass.GrassRenderPass;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.player.AvatarAnimator;
import com.branwilliams.cubes.player.Player;
import com.branwilliams.cubes.player.PlayerBody;
import com.branwilliams.cubes.terrain.TerrainMaterial;
import com.branwilliams.cubes.builder.DebugOriginMeshBuilderImpl;
import com.branwilliams.cubes.lighting.WorldLighting;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.water.WaterBudget;
import com.branwilliams.cubes.water.WaterDebugMode;
import com.branwilliams.cubes.water.WaterSimulation;
import com.branwilliams.cubes.save.WorldSave;
import com.branwilliams.cubes.world.ChunkStreamer;
import com.branwilliams.cubes.world.ColumnState;
import org.joml.Vector3f;

import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.*;

public class DebugRenderPass<CurrentContext extends RenderContext> extends RenderPass<CurrentContext> implements WindowListener {

    /**
     * What this pass draws. The world layer belongs in the HDR scene so it is depth tested against the terrain; the
     * HUD is drawn after tone mapping so text stays crisp white.
     * */
    public enum Layer {
        WORLD,
        HUD
    }

    private final Layer layer;

    private final CubesScene scene;

    private final Supplier<Camera> camera;

    private final IComponentMatcher componentMatcher;

    private DynamicShaderProgram shaderProgram;

    private Transformable transformable = new Transformation();

    private DebugOriginMesh originMesh;

    private Mesh gridMesh;

    private DynamicShaderProgram textShaderProgram;

    private Projection orthoProjection;

    private FontRenderer fontRenderer;

    private DynamicShaderProgram rectProgram;

    private DynamicVAO rects;

    public DebugRenderPass(CubesScene scene, Supplier<Camera> camera, Layer layer) {
        this.layer = layer;
        this.scene = scene;
        this.camera = camera;
        this.componentMatcher = scene.getEs().matcher(DebugOriginMesh.class);
        this.scene.addWindowListener(this);
    }

    @Override
    public void init(CurrentContext renderContext, Engine engine, Window window) throws InitializationException {
        orthoProjection = new Projection(window);

        try {
            shaderProgram = new DynamicShaderProgram(VertexFormat.POSITION_COLOR, DynamicShaderProgram.VIEW_MATRIX);

            DebugOriginMeshBuilderImpl debugOriginMeshBuilder = new DebugOriginMeshBuilderImpl();
            originMesh = debugOriginMeshBuilder.buildMesh(new Vector3f(-1, 0.01F,-1), 10);
            gridMesh = new DebugGridMesh(new Vector3f(), 128, 2);

            textShaderProgram = new DynamicShaderProgram();
            fontRenderer = new BasicFontRenderer();
            fontRenderer.setFont(new Font("Arial", Font.BOLD, 15), true);
            rectProgram = new DynamicShaderProgram(VertexFormat.POSITION_COLOR);
            rects = new DynamicVAO(VertexFormat.POSITION_COLOR);
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the debug shader programs!", e);
        }
    }

    @Override
    public void render(CurrentContext renderContext, Engine engine, Window window, double deltaTime) {
        if (layer == Layer.WORLD) {
            renderWorld(renderContext);
        } else {
            renderHud(engine, window);
        }
    }

    private void renderWorld(CurrentContext renderContext) {
        shaderProgram.bind();
        shaderProgram.setProjectionMatrix(renderContext.getProjection());
        shaderProgram.setViewMatrix(camera.get());
        shaderProgram.setModelMatrix(Transformable.empty());
        MeshRenderer.render(gridMesh, null);
        MeshRenderer.render(originMesh.getMesh(), null);
        ShaderProgram.unbind();
    }

    // --- HUD

    private static final int MARGIN = 10;

    private static final int PADDING = 8;

    private static final int PANEL_COLOR = 0xB80E151C;

    private static final int CHIP_COLOR = 0xC0222D38;

    private static final int TEXT_COLOR = 0xFFE8EEF2;

    private static final int DIM_COLOR = 0xFF9FB3C8;

    private static final int HEADER_COLOR = 0xFFFFD27F;

    private static final int DEBUG_COLOR = 0xFF9FE8FF;

    /** The controls panel: headers start with '#'. */
    private static final String[] CONTROLS = {
            "#Move",
            "WASD  move     Space  jump (hold to glide)",
            "Shift  run     Wheel  zoom     F  free camera",
            "#Edit",
            "Ctrl  edit mode on/off",
            "M  next tool     N  brush shape",
            "T / Y  brush size     Wheel  strength",
            "1-9  material",
            "#View",
            "H  grass     R  wireframe     G  displacement",
            "P  PBR / Blinn-Phong     L  baked light",
            "V  light view     B  water debug",
            "[ / ]  render distance",
            "#World",
            "F5  save (autosaves every 2 min)     Esc  pause",
    };

    private void renderHud(Engine engine, Window window) {
        boolean depthTest = glIsEnabled(GL_DEPTH_TEST);
        boolean blend = glIsEnabled(GL_BLEND);
        glDisable(GL_DEPTH_TEST);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        int y = drawPanel(new String[] {
                engine.getFrames() + " FPS" + worldName(),
                "F1 controls   F3 debug   Ctrl edit"
        }, new int[] {TEXT_COLOR, DIM_COLOR}, MARGIN, MARGIN);

        if (scene.isDebugShown()) {
            drawPanel(debugLines(), null, MARGIN, y + 6);
        }
        if (scene.isControlsShown()) {
            int[] colors = new int[CONTROLS.length];
            String[] lines = new String[CONTROLS.length];
            for (int i = 0; i < CONTROLS.length; i++) {
                boolean header = CONTROLS[i].startsWith("#");
                lines[i] = header ? CONTROLS[i].substring(1) : CONTROLS[i];
                colors[i] = header ? HEADER_COLOR : TEXT_COLOR;
            }
            int width = panelWidth(lines);
            drawPanel(lines, colors, window.getWidth() - width - MARGIN, MARGIN);
        }
        PlayerState state = scene.getPlayerState();
        if (state != null && state.isShouldEdit() && !scene.isPaused()) {
            drawToolbar(state, window);
            drawCrosshair(window);
        }

        ShaderProgram.unbind();
        if (depthTest) {
            glEnable(GL_DEPTH_TEST);
        }
        if (!blend) {
            glDisable(GL_BLEND);
        }
    }

    private String worldName() {
        WorldSave save = scene.getWorldSave();
        return save == null ? "" : "   " + save.getHeader().getName();
    }

    /**
     * The edit toolbar, at the bottom center: the tools (the current one lit in its color), the brush, and what the
     * mouse buttons do.
     * */
    private void drawToolbar(PlayerState state, Window window) {
        FontData font = fontRenderer.getFontData();
        int fontHeight = font.getFontHeight();
        int chipPadding = 10;
        int gap = 6;
        PlayerState.Tool[] tools = PlayerState.Tool.ORDER;
        int chipsWidth = -gap;
        for (PlayerState.Tool tool : tools) {
            chipsWidth += font.getStringWidth(tool.getLabel()) + chipPadding * 2 + gap;
        }
        String brush = String.format("%s (N)    Size %d (T/Y)    Strength %.1f (wheel)    %s (1-9)",
                state.getBrushShape().getLabel(), state.getEditRadius(), state.getEditRate(),
                materialName(state.getSelectedMaterial()));
        String hint = state.getTool().getHint();
        int width = Math.max(chipsWidth, Math.max(font.getStringWidth(brush), font.getStringWidth(hint)))
                + PADDING * 2;
        int chipHeight = fontHeight + 8;
        int height = PADDING * 2 + chipHeight + 6 + fontHeight * 2;
        int x = (window.getWidth() - width) / 2;
        int y = window.getHeight() - height - MARGIN;

        int toolColor = argb(BrushRenderPass.toolColor(state.getTool(), new Vector3f()), 0.85F);
        rects.begin();
        rects.addRect(x, y, x + width, y + height, PANEL_COLOR);
        int chipX = x + (width - chipsWidth) / 2;
        int chipY = y + PADDING;
        int[] chipXs = new int[tools.length];
        for (int i = 0; i < tools.length; i++) {
            int chipWidth = font.getStringWidth(tools[i].getLabel()) + chipPadding * 2;
            chipXs[i] = chipX;
            rects.addRect(chipX, chipY, chipX + chipWidth, chipY + chipHeight,
                    tools[i] == state.getTool() ? toolColor : CHIP_COLOR);
            chipX += chipWidth + gap;
        }
        drawRects();

        bindText();
        for (int i = 0; i < tools.length; i++) {
            fontRenderer.drawStringWithShadow(tools[i].getLabel(), chipXs[i] + chipPadding, chipY + 4,
                    tools[i] == state.getTool() ? 0xFFFFFFFF : DIM_COLOR);
        }
        int textY = chipY + chipHeight + 6;
        fontRenderer.drawStringWithShadow(brush, x + (width - font.getStringWidth(brush)) / 2, textY, TEXT_COLOR);
        fontRenderer.drawStringWithShadow(hint, x + (width - font.getStringWidth(hint)) / 2, textY + fontHeight,
                DIM_COLOR);
    }

    /**
     * A small cross at the center of the screen, where edits aim.
     * */
    private void drawCrosshair(Window window) {
        int cx = window.getWidth() / 2, cy = window.getHeight() / 2;
        rects.begin();
        rects.addRect(cx - 7, cy - 1, cx + 8, cy + 2, 0xA0000000);
        rects.addRect(cx - 1, cy - 7, cx + 2, cy + 8, 0xA0000000);
        rects.addRect(cx - 6, cy, cx + 7, cy + 1, 0xE0FFFFFF);
        rects.addRect(cx, cy - 6, cx + 1, cy + 7, 0xE0FFFFFF);
        drawRects();
    }

    private String[] debugLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Shading: " + scene.getShadingModelName() + "    Displacement: " + scene.getDisplacementStatus());
        lines.add("Baked light: " + (scene.isBakedLightEnabled() ? "on" : "off")
                + (scene.isLightDebugView() ? " (debug view)" : "") + "    Water debug: "
                + scene.getWaterDebugMode().getLabel());
        lines.add(grassLine());
        Player player = scene.getPlayer();
        if (player != null) {
            Collections.addAll(lines, playerLines(player));
        }
        WorldSave save = scene.getWorldSave();
        if (save != null) {
            lines.add(String.format("World: %s (seed %d)", save.getHeader().getName(), save.getHeader().getSeed()));
        }
        ChunkStreamer streamer = scene.getStreamer();
        if (streamer != null) {
            Collections.addAll(lines, streamingLines(streamer));
            WaterSimulation water = streamer.getWorld().getWater();
            if (water != null && scene.getWaterDebugMode() == WaterDebugMode.STATS) {
                Collections.addAll(lines, waterStats(water));
            }
        }
        RaycastResult raycast = scene.getRaycast();
        if (raycast != null) {
            lines.add(String.format("Hit: %s at %.2f, %.2f, %.2f (%.2f away), normal %.2f, %.2f, %.2f",
                    materialName(raycast.material), raycast.position.x, raycast.position.y, raycast.position.z,
                    raycast.distance, raycast.normal.x, raycast.normal.y, raycast.normal.z));
        }
        return lines.toArray(new String[0]);
    }

    private String grassLine() {
        GrassField grass = scene.getGrass();
        if (grass == null) {
            return "Grass: none";
        }
        GrassRenderPass pass = scene.getGrassRenderPass();
        return String.format("Grass: %s, %d blades in %d clumps, %d draws, %d patches (%.1f MB), %d building",
                scene.isGrassEnabled() ? "on" : "off", pass == null ? 0 : pass.getBladesDrawn(),
                pass == null ? 0 : pass.getClumpsDrawn(), pass == null ? 0 : pass.getDrawCalls(),
                grass.getPatchCount(), grass.getByteSize() / (1024.0 * 1024.0), grass.getInFlight());
    }

    private int panelWidth(String[] lines) {
        int width = 0;
        for (String line : lines) {
            width = Math.max(width, fontRenderer.getFontData().getStringWidth(line));
        }
        return width + PADDING * 2;
    }

    /**
     * Draws lines of text on a translucent panel.
     *
     * @param colors Each line's color, or null for all in the debug color.
     * @return The y just below the panel.
     * */
    private int drawPanel(String[] lines, int[] colors, int x, int y) {
        int fontHeight = fontRenderer.getFontData().getFontHeight();
        int width = panelWidth(lines);
        int height = lines.length * fontHeight + PADDING * 2;
        rects.begin();
        rects.addRect(x, y, x + width, y + height, PANEL_COLOR);
        drawRects();

        bindText();
        int lineY = y + PADDING;
        for (int i = 0; i < lines.length; i++) {
            fontRenderer.drawStringWithShadow(lines[i], x + PADDING, lineY,
                    colors == null ? DEBUG_COLOR : colors[i]);
            lineY += fontHeight;
        }
        return y + height;
    }

    private void bindText() {
        textShaderProgram.bind();
        textShaderProgram.setProjectionMatrix(orthoProjection);
        textShaderProgram.setModelMatrix(Transformable.empty());
    }

    private void drawRects() {
        rectProgram.bind();
        rectProgram.setProjectionMatrix(orthoProjection);
        rectProgram.setModelMatrix(Transformable.empty());
        rects.draw();
    }

    private static int argb(Vector3f color, float alpha) {
        int r = Math.round(Math.min(1F, color.x) * 255F), g = Math.round(Math.min(1F, color.y) * 255F);
        int b = Math.round(Math.min(1F, color.z) * 255F);
        return Math.round(alpha * 255F) << 24 | r << 16 | g << 8 | b;
    }

    private String[] playerLines(Player player) {
        PlayerBody body = player.getBody();
        Vector3f position = body.getPosition();
        Vector3f velocity = body.getVelocity();
        String state = body.isWaitingForTerrain() ? "waiting for terrain" : body.getState().toString();
        String camera = String.format("Camera: %s, Goose: %s at %.2f, %.2f, %.2f", scene.getCameraMode().getLabel(),
                state, position.x, position.y, position.z);
        String motion = String.format("Velocity: %.2f, %.2f, %.2f, %s, submerged %.0f%%", velocity.x, velocity.y,
                velocity.z, body.isGrounded() ? "grounded" : "in the air", body.getSubmersion() * 100F);
        AvatarAnimator animator = player.getAnimator();
        if (animator == null) {
            return new String[] {camera, motion};
        }
        String animation = String.format("Anim: idle %.2f, walk %.2f (%.1fx), run %.2f (%.1fx), swim %.2f, fast swim %.2f,"
                        + " jump %.2f%s; leg IK %.2f, body lowered %.3f",
                animator.getIdleWeight(), animator.getWalkWeight(), animator.getWalkRate(),
                animator.getWeight(AvatarAnimator.Motion.RUN), animator.getRunRate(), animator.getSwimWeight(),
                animator.getWeight(AvatarAnimator.Motion.SWIM_FAST), animator.getWeight(AvatarAnimator.Motion.JUMP),
                animator.isJumping() ? String.format(" at %.2fs", animator.getJumpTime()) : "",
                animator.getIkWeight(), animator.getDrop());
        return new String[] {camera, motion, animation};
    }

    private String[] streamingLines(ChunkStreamer streamer) {
        Map<ColumnState, Integer> states = streamer.countStates();
        WorldLighting lighting = streamer.getWorld().getLighting();
        return new String[] {
                String.format("Columns: %d ready, %d lit, %d generated, %d generating, %d queued (radius %d)",
                        states.get(ColumnState.READY), states.get(ColumnState.LIT),
                        states.get(ColumnState.GENERATED), states.get(ColumnState.GENERATING),
                        states.get(ColumnState.QUEUED), streamer.getRenderRadius()),
                String.format("Jobs: %d generating, %d meshing, %d waiting for workers, %d dirty sections",
                        streamer.getGeneratingInFlight(), streamer.getMeshingInFlight(),
                        streamer.getJobs().getQueued(), streamer.getWorld().getDirtySections().size()),
                String.format("Uploads: %d this frame (%.1f KB), grid data %.1f MB",
                        streamer.getUploadsLastFrame(), streamer.getBytesLastFrame() / 1024.0,
                        streamer.estimateDataBytes() / (1024.0 * 1024.0)),
                lighting == null ? "Light: off" : String.format("Light queue: %d nodes, %d columns waiting",
                        lighting.getQueuedNodes(), lighting.getPendingLitCount()),
                waterLine(streamer.getWorld().getWater(), scene.getWaterBudget()),
                String.format("Saving: %d loading, %d columns saved this session", streamer.getLoadingInFlight(),
                        streamer.getColumnsSaved())
        };
    }

    private static String waterLine(WaterSimulation water, WaterBudget budget) {
        if (water == null) {
            return "Water: still";
        }
        return String.format("Water: %d ticks/s, %d active, %.2f us/point, budget %.2f ms%s",
                water.getTicksPerSecond(), water.getActiveCount(), water.getMicrosPerPoint(),
                budget.getBudgetNanos() / 1e6, water.isBehind() ? " (behind)" : "");
    }

    private static String[] waterStats(WaterSimulation water) {
        return new String[] {
                String.format("Water poured %.1f, drained %.1f cells; %d points last tick",
                        cells(water.getPoured()), cells(water.getDrained()), water.getLastTickPoints()),
                String.format("Water lost: %.2f evaporated, %.2f sealed, %.2f overflow cells",
                        cells(water.getEvaporated()), cells(water.getSealed()), cells(water.getOverflow())),
                String.format("Water ticks: %d, active table %d slots", water.getTicks(), water.getActiveCapacity())
        };
    }

    private static double cells(long amount) {
        return amount / (double) TerrainChunkData.WATER_FULL;
    }

    private String materialName(int materialId) {
        TerrainMaterial material = scene.getMaterialRegistry() == null ? null
                : scene.getMaterialRegistry().get(materialId);
        return material == null ? "material " + materialId : material.getName();
    }

    @Override
    public void destroy() {
        super.destroy();
        this.shaderProgram.destroy();
        this.rectProgram.destroy();
        this.rects.destroy();
        this.gridMesh.destroy();
        this.originMesh.destroy();
    }

    @Override
    public void resize(Window window, int width, int height) {
        orthoProjection.update();
    }
}
