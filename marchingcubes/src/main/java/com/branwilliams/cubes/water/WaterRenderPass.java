package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.mesh.MeshRenderer;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.Frustum;
import com.branwilliams.bundi.engine.shader.HdrSceneBuffer;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.cubes.terrain.TerrainVertexElements;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.TerrainSection;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

import org.lwjgl.opengl.GL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.lwjgl.opengl.GL40.GL_PATCHES;
import static org.lwjgl.opengl.GL40.GL_PATCH_VERTICES;
import static org.lwjgl.opengl.GL40.glPatchParameteri;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.GL_DYNAMIC_DRAW;

/**
 * Draws the water into the HDR buffer, after the opaque terrain. First the scene's color and depth are copied
 * ({@link SceneCopyBuffer}), since the water refracts what is behind it and measures its thickness against it; then
 * every water mesh in view is drawn, depth tested and depth writing, with no blending (the shader composites the
 * refraction itself) and no back-face culling (the surface is seen from below too).
 */
public class WaterRenderPass extends RenderPass<HdrRenderContext> {

    private static final Logger log = LoggerFactory.getLogger(WaterRenderPass.class);

    private static final int SCENE_COLOR_UNIT = 0;

    private static final int SCENE_DEPTH_UNIT = 1;

    private static final int NORMALS_UNIT = 2;

    private static final int WAKE_UNIT = 3;

    private final WaterView view;

    private final Frustum frustum = new Frustum();

    private final List<TerrainSection> visible = new ArrayList<>();

    private final Matrix4f modelMatrix = new Matrix4f();

    private final Vector3f sunRadiance = new Vector3f();

    /** Shades the surface; draws triangles. */
    private ShaderProgram flatProgram;

    /** Also subdivides and displaces it; draws patches. Null without OpenGL 4.0. */
    private ShaderProgram displacedProgram;

    private WaterTextures textures;

    private WakeTexture wakeTexture;

    private final Vector4f wakeArea = new Vector4f();

    private SceneCopyBuffer sceneCopy;

    /** The far sea's mesh (world coordinates), or null while there is none. */
    private Mesh farOcean;

    private final Matrix4f identity = new Matrix4f();

    public WaterRenderPass(WaterView view) {
        this.view = view;
    }

    @Override
    public void init(HdrRenderContext renderContext, Engine engine, Window window) throws InitializationException {
        try {
            flatProgram = WaterShaders.surface();
        } catch (ShaderInitializationException | ShaderUniformException e) {
            throw new InitializationException("Unable to create the water shader", e);
        }
        if (GL.getCapabilities().OpenGL40) {
            try {
                displacedProgram = WaterShaders.displacedSurface();
            } catch (ShaderInitializationException | ShaderUniformException e) {
                log.error("Unable to create the displaced water shader; the water is drawn flat", e);
            }
        } else {
            log.warn("OpenGL 4.0 is not available; the water is drawn without displacement");
        }
        textures = new WaterTextures(1234L);
        wakeTexture = new WakeTexture();
    }

    @Override
    public void render(HdrRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        MarchingCubeWorld world = view.getWorld();
        Camera camera = view.getCamera();
        if (world == null || camera == null) {
            return;
        }
        Projection projection = renderContext.getProjection();
        frustum.update(projection, camera);
        visible.clear();
        world.forEachWaterSection(section -> {
            if (frustum.insideFrustumAABB(section.getBounds())) {
                visible.add(section);
            }
        });
        updateFarOcean();
        if (visible.isEmpty() && farOcean == null) {
            return;
        }

        HdrSceneBuffer scene = renderContext.getSceneBuffer();
        sceneCopy = ensureCopy(sceneCopy, scene);
        sceneCopy.copyFrom(scene, true);

        boolean displaced = displacedProgram != null && view.isWaterDisplaced();
        ShaderProgram program = displaced ? displacedProgram : flatProgram;
        program.bind();
        program.setUniform("projectionMatrix", projection.toProjectionMatrix());
        program.setUniform("viewMatrix", camera.toViewMatrix());
        program.setUniform("sceneColor", SCENE_COLOR_UNIT);
        program.setUniform("sceneDepth", SCENE_DEPTH_UNIT);
        program.setUniform("waterNormals", NORMALS_UNIT);
        program.setUniform("screenSize", new Vector2f(scene.getWidth(), scene.getHeight()));
        program.setUniform("nearPlane", projection.getNear());
        program.setUniform("farPlane", projection.getFar());
        program.setUniform("cameraPosition", camera.getPosition());
        program.setUniform("time", view.getTime());
        program.setUniform("sunDirection", view.getSun().getDirection());
        program.setUniform("sunRadiance", view.getSun().getRadiance(sunRadiance));
        program.setUniform("skyRadiance", view.getSkyRadiance());
        program.setUniform("fogDensity", view.getFogDensity());
        program.setUniform("absorption", WaterShaders.ABSORPTION);
        program.setUniform("scatterColor", WaterShaders.SCATTER_COLOR);
        program.setUniform("bakedLightEnabled", view.isBakedLightEnabled() ? 1F : 0F);
        program.setUniform("underwater", view.isUnderwater() ? 1F : 0F);
        program.setUniform("ripples", view.getRipples().getRipples());
        program.setUniform("rippleStrength", view.getRipples().getStrengths());
        program.setUniform("cameraForward", camera.getFacingDirection());
        WakeField wake = view.getWake();
        boolean wakeShown = wake != null && wake.isActive();
        program.setUniform("wakeEnabled", wakeShown ? 1F : 0F);
        program.setUniform("wakeTexture", WAKE_UNIT);
        if (wakeShown) {
            wakeTexture.update(wake);
            program.setUniform("wakeArea", wakeArea.set(wake.getOriginX(), wake.getOriginZ(),
                    WakeField.getWorldSize(), wake.getSurface()));
        }

        glActiveTexture(GL_TEXTURE0 + SCENE_COLOR_UNIT);
        sceneCopy.getColor().bind();
        glActiveTexture(GL_TEXTURE0 + SCENE_DEPTH_UNIT);
        sceneCopy.getDepth().bind();
        glActiveTexture(GL_TEXTURE0 + NORMALS_UNIT);
        textures.getNormals().bind();
        glActiveTexture(GL_TEXTURE0 + WAKE_UNIT);
        wakeTexture.bind();

        glDisable(GL_CULL_FACE);
        if (displaced) {
            glPatchParameteri(GL_PATCH_VERTICES, 3);
        }
        int mode = displaced ? GL_PATCHES : GL_TRIANGLES;
        for (TerrainSection section : visible) {
            Mesh mesh = section.getWaterMesh();
            program.setUniform("modelMatrix", section.getTransform().toMatrix(modelMatrix));
            MeshRenderer.render(mesh, null, mode);
        }
        if (farOcean != null) {
            program.setUniform("modelMatrix", identity);
            MeshRenderer.render(farOcean, null, mode);
        }
        glEnable(GL_CULL_FACE);

        for (int unit : new int[] {WAKE_UNIT, NORMALS_UNIT, SCENE_DEPTH_UNIT, SCENE_COLOR_UNIT}) {
            glActiveTexture(GL_TEXTURE0 + unit);
            Texture.unbind();
        }
        ShaderProgram.unbind();
    }

    /**
     * Uploads the far sea's mesh when it changed.
     * */
    private void updateFarOcean() {
        FarOcean far = view.getFarOcean();
        if (far == null || !far.takeChanged()) {
            return;
        }
        WaterMeshData data = far.getMesh();
        if (data.isEmpty()) {
            if (farOcean != null) {
                farOcean.destroy();
                farOcean = null;
            }
            return;
        }
        if (farOcean == null) {
            farOcean = new Mesh();
        }
        VertexFormat<VertexElement> format = WaterVertexElements.WATER_FORMAT;
        farOcean.bind();
        farOcean.storeAttribute(format.getElementIndex(VertexElements.POSITION), data.positions(), 3, GL_DYNAMIC_DRAW);
        farOcean.storeAttribute(format.getElementIndex(VertexElements.NORMAL), data.normals(), 3, GL_DYNAMIC_DRAW);
        farOcean.storeAttribute(format.getElementIndex(TerrainVertexElements.LIGHT), data.lights(), 4,
                GL_DYNAMIC_DRAW);
        farOcean.storeAttribute(format.getElementIndex(WaterVertexElements.FLOW), data.flows(), 4, GL_DYNAMIC_DRAW);
        farOcean.storeAttribute(format.getElementIndex(WaterVertexElements.STREAM), data.streams(), 4,
                GL_DYNAMIC_DRAW);
        farOcean.storeIndices(data.indices(), GL_DYNAMIC_DRAW);
        farOcean.setVertexCount(data.vertexCount());
        farOcean.unbind();
    }

    /**
     * @return A copy buffer the scene's size, recreated when the window was resized.
     * */
    public static SceneCopyBuffer ensureCopy(SceneCopyBuffer copy, HdrSceneBuffer scene) {
        if (copy != null && copy.matches(scene)) {
            return copy;
        }
        if (copy != null) {
            copy.destroy();
        }
        SceneCopyBuffer created = new SceneCopyBuffer(scene.getWidth(), scene.getHeight());
        scene.bind();
        return created;
    }

    @Override
    public void destroy() {
        super.destroy();
        if (flatProgram != null) {
            flatProgram.destroy();
        }
        if (displacedProgram != null) {
            displacedProgram.destroy();
        }
        if (farOcean != null) {
            farOcean.destroy();
        }
        if (textures != null) {
            textures.destroy();
        }
        if (wakeTexture != null) {
            wakeTexture.destroy();
        }
        if (sceneCopy != null) {
            sceneCopy.destroy();
        }
    }
}
