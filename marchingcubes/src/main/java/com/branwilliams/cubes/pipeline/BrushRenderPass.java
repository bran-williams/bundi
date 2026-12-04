package com.branwilliams.cubes.pipeline;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.pipeline.HdrRenderContext;
import com.branwilliams.bundi.engine.core.pipeline.InitializationException;
import com.branwilliams.bundi.engine.core.pipeline.RenderPass;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.HdrSceneBuffer;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.ShaderInitializationException;
import com.branwilliams.bundi.engine.shader.ShaderProgram;
import com.branwilliams.bundi.engine.shader.ShaderUniformException;
import com.branwilliams.bundi.engine.texture.Texture;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.PlayerState;
import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.terrain.BrushShape;
import com.branwilliams.cubes.water.SceneCopyBuffer;
import com.branwilliams.cubes.water.WaterRenderPass;
import com.branwilliams.cubes.water.WaterShaders;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glDeleteVertexArrays;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;

/**
 * Shows the brush while editing: a translucent shell of the brush's shape around the point the player is looking at,
 * with a glowing band where it meets the terrain (the outline of what the brush will change), colored by tool. While
 * flattening, a disc shows the plane the terrain is being levelled to.
 * <br/><br/>
 * Drawn into the HDR scene after the water, blended and without depth testing: the shader compares against a copy of
 * the scene's depth instead, so the parts of the shell inside the terrain still show faintly.
 */
public class BrushRenderPass extends RenderPass<HdrRenderContext> {

    private static final String[] UNIFORMS = {
            "projectionMatrix", "viewMatrix", "modelMatrix", "sceneDepth", "screenSize", "nearPlane", "farPlane",
            "cameraPosition", "color", "bandWidth", "time", "shape"
    };

    /** The shader's shape number for the disc; the brush shapes are their ordinals. */
    private static final int DISC = 3;

    private static final int SPHERE_RINGS = 16, SPHERE_SEGMENTS = 32, ROUND_SEGMENTS = 48;

    private final CubesScene scene;

    private final Matrix4f model = new Matrix4f();

    private final Vector3f color = new Vector3f();

    private ShaderProgram program;

    private SceneCopyBuffer depthCopy;

    private Shape sphere, cube, cylinder, disc;

    private final List<Shape> shapes = new ArrayList<>();

    public BrushRenderPass(CubesScene scene) {
        this.scene = scene;
    }

    public static ShaderProgram createProgram() throws ShaderInitializationException, ShaderUniformException {
        ShaderProgram program = new ShaderProgram();
        program.setVertexShader(WaterShaders.require("cubes/shaders/brush.vert"));
        program.setFragmentShader(WaterShaders.require("cubes/shaders/brush.frag"));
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
            throw new InitializationException("Unable to create the brush shader", e);
        }
        sphere = sphere();
        cube = cube();
        cylinder = cylinder();
        disc = disc();
    }

    @Override
    public void render(HdrRenderContext renderContext, Engine engine, Window window, double deltaTime) {
        PlayerState state = scene.getPlayerState();
        RaycastResult raycast = scene.getRaycast();
        Camera camera = scene.getCamera();
        if (state == null || raycast == null || camera == null || !state.isShouldEdit() || scene.isPaused()) {
            return;
        }
        float radius = state.getBrushRadius(scene.getWorld().getCubeSize());
        boolean active = state.isApplying();
        toolColor(state.getTool(), color).mul(active ? 1.6F : 1F);

        HdrSceneBuffer sceneBuffer = renderContext.getSceneBuffer();
        depthCopy = WaterRenderPass.ensureCopy(depthCopy, sceneBuffer);
        depthCopy.copyFrom(sceneBuffer, false);

        Projection projection = renderContext.getProjection();
        program.bind();
        program.setUniform("projectionMatrix", projection.toProjectionMatrix());
        program.setUniform("viewMatrix", camera.toViewMatrix());
        program.setUniform("sceneDepth", 0);
        program.setUniform("screenSize", new Vector2f(sceneBuffer.getWidth(), sceneBuffer.getHeight()));
        program.setUniform("nearPlane", projection.getNear());
        program.setUniform("farPlane", projection.getFar());
        program.setUniform("cameraPosition", camera.getPosition());
        program.setUniform("color", color);
        program.setUniform("bandWidth", 0.05F + 0.004F * raycast.distance);
        program.setUniform("time", scene.getTime());
        glActiveTexture(GL_TEXTURE0);
        depthCopy.getDepth().bind();

        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glDisable(GL_CULL_FACE);

        program.setUniform("shape", state.getBrushShape().ordinal());
        program.setUniform("modelMatrix", model.identity().translate(raycast.position).scale(radius));
        shapeOf(state.getBrushShape()).draw();

        if (state.getTool() == PlayerState.Tool.FLATTEN) {
            // The plane being levelled to, or, before the click, the level plane it would be.
            Vector3f point = state.getFlattenPoint() != null ? state.getFlattenPoint() : raycast.position;
            Vector3f normal = state.getFlattenNormal() != null ? state.getFlattenNormal() : new Vector3f(0F, 1F, 0F);
            Quaternionf rotation = new Quaternionf().rotationTo(0F, 1F, 0F, normal.x, normal.y, normal.z);
            program.setUniform("shape", DISC);
            program.setUniform("modelMatrix", model.identity().translate(point).rotate(rotation)
                    .scale(radius * 1.15F));
            disc.draw();
        }

        glEnable(GL_CULL_FACE);
        glDepthMask(true);
        glEnable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);
        Texture.unbind();
        ShaderProgram.unbind();
    }

    private Shape shapeOf(BrushShape shape) {
        return switch (shape) {
            case CUBE -> cube;
            case CYLINDER -> cylinder;
            default -> sphere;
        };
    }

    /**
     * @return The tool's color, as HDR radiance.
     * */
    public static Vector3f toolColor(PlayerState.Tool tool, Vector3f dest) {
        return switch (tool) {
            case SCULPT -> dest.set(1F, 0.55F, 0.15F);
            case SMOOTH -> dest.set(0.25F, 0.85F, 1F);
            case FLATTEN -> dest.set(1F, 0.85F, 0.2F);
            case PAINT -> dest.set(0.9F, 0.35F, 1F);
            case WATER -> dest.set(0.25F, 0.5F, 1F);
        };
    }

    // --- Unit shapes (position and normal per vertex), each within [-1, 1]

    private Shape sphere() {
        MeshBuilder mesh = new MeshBuilder();
        for (int ring = 0; ring <= SPHERE_RINGS; ring++) {
            double theta = Math.PI * ring / SPHERE_RINGS;
            for (int segment = 0; segment <= SPHERE_SEGMENTS; segment++) {
                double phi = 2.0 * Math.PI * segment / SPHERE_SEGMENTS;
                float x = (float) (Math.sin(theta) * Math.cos(phi));
                float y = (float) Math.cos(theta);
                float z = (float) (Math.sin(theta) * Math.sin(phi));
                mesh.vertex(x, y, z, x, y, z);
            }
        }
        int row = SPHERE_SEGMENTS + 1;
        for (int ring = 0; ring < SPHERE_RINGS; ring++) {
            for (int segment = 0; segment < SPHERE_SEGMENTS; segment++) {
                int a = ring * row + segment, b = a + row;
                mesh.quad(a, b, b + 1, a + 1);
            }
        }
        return mesh.upload();
    }

    private Shape cube() {
        MeshBuilder mesh = new MeshBuilder();
        float[][] normals = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (float[] n : normals) {
            // Two axes spanning the face.
            float[] u = Math.abs(n[1]) > 0 ? new float[] {1, 0, 0} : new float[] {0, 1, 0};
            float[] v = {n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]};
            int first = mesh.vertexCount();
            for (int corner = 0; corner < 4; corner++) {
                float su = corner == 0 || corner == 3 ? -1 : 1;
                float sv = corner < 2 ? -1 : 1;
                mesh.vertex(n[0] + u[0] * su + v[0] * sv, n[1] + u[1] * su + v[1] * sv,
                        n[2] + u[2] * su + v[2] * sv, n[0], n[1], n[2]);
            }
            mesh.quad(first, first + 1, first + 2, first + 3);
        }
        return mesh.upload();
    }

    private Shape cylinder() {
        MeshBuilder mesh = new MeshBuilder();
        for (int segment = 0; segment <= ROUND_SEGMENTS; segment++) {
            double phi = 2.0 * Math.PI * segment / ROUND_SEGMENTS;
            float x = (float) Math.cos(phi), z = (float) Math.sin(phi);
            mesh.vertex(x, -1, z, x, 0, z);
            mesh.vertex(x, 1, z, x, 0, z);
        }
        for (int segment = 0; segment < ROUND_SEGMENTS; segment++) {
            int a = segment * 2;
            mesh.quad(a, a + 1, a + 3, a + 2);
        }
        for (int cap = -1; cap <= 1; cap += 2) {
            int center = mesh.vertexCount();
            mesh.vertex(0, cap, 0, 0, cap, 0);
            for (int segment = 0; segment <= ROUND_SEGMENTS; segment++) {
                double phi = 2.0 * Math.PI * segment / ROUND_SEGMENTS;
                mesh.vertex((float) Math.cos(phi), cap, (float) Math.sin(phi), 0, cap, 0);
            }
            for (int segment = 0; segment < ROUND_SEGMENTS; segment++) {
                mesh.triangle(center, center + 1 + segment, center + 2 + segment);
            }
        }
        return mesh.upload();
    }

    private Shape disc() {
        MeshBuilder mesh = new MeshBuilder();
        mesh.vertex(0, 0, 0, 0, 1, 0);
        for (int segment = 0; segment <= ROUND_SEGMENTS; segment++) {
            double phi = 2.0 * Math.PI * segment / ROUND_SEGMENTS;
            mesh.vertex((float) Math.cos(phi), 0, (float) Math.sin(phi), 0, 1, 0);
        }
        for (int segment = 0; segment < ROUND_SEGMENTS; segment++) {
            mesh.triangle(0, 1 + segment, 2 + segment);
        }
        return mesh.upload();
    }

    @Override
    public void destroy() {
        super.destroy();
        if (program != null) {
            program.destroy();
        }
        for (Shape shape : shapes) {
            shape.destroy();
        }
        shapes.clear();
        if (depthCopy != null) {
            depthCopy.destroy();
        }
    }

    private final class MeshBuilder {

        private final List<Float> vertices = new ArrayList<>();

        private final List<Integer> indices = new ArrayList<>();

        int vertexCount() {
            return vertices.size() / 6;
        }

        void vertex(float x, float y, float z, float nx, float ny, float nz) {
            vertices.add(x);
            vertices.add(y);
            vertices.add(z);
            vertices.add(nx);
            vertices.add(ny);
            vertices.add(nz);
        }

        void triangle(int a, int b, int c) {
            indices.add(a);
            indices.add(b);
            indices.add(c);
        }

        void quad(int a, int b, int c, int d) {
            triangle(a, b, c);
            triangle(a, c, d);
        }

        Shape upload() {
            FloatBuffer vertexData = MemoryUtil.memAllocFloat(vertices.size());
            IntBuffer indexData = MemoryUtil.memAllocInt(indices.size());
            try {
                vertices.forEach(vertexData::put);
                indices.forEach(indexData::put);
                vertexData.flip();
                indexData.flip();
                int vao = glGenVertexArrays();
                int vbo = glGenBuffers();
                int ibo = glGenBuffers();
                glBindVertexArray(vao);
                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, vertexData, GL_STATIC_DRAW);
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.BYTES, 0L);
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.BYTES, 3L * Float.BYTES);
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indexData, GL_STATIC_DRAW);
                glBindVertexArray(0);
                glBindBuffer(GL_ARRAY_BUFFER, 0);
                Shape shape = new Shape(vao, vbo, ibo, indices.size());
                shapes.add(shape);
                return shape;
            } finally {
                MemoryUtil.memFree(vertexData);
                MemoryUtil.memFree(indexData);
            }
        }
    }

    private record Shape(int vao, int vbo, int ibo, int indexCount) {

        void draw() {
            glBindVertexArray(vao);
            glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0L);
            glBindVertexArray(0);
        }

        void destroy() {
            glDeleteVertexArrays(vao);
            glDeleteBuffers(vbo);
            glDeleteBuffers(ibo);
        }
    }
}
