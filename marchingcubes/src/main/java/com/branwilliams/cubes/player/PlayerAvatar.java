package com.branwilliams.cubes.player;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.material.SurfaceInputs;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shader.Transformation;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;
import com.branwilliams.bundi.engine.shader.modular.Renderable;
import com.branwilliams.bundi.engine.shader.modular.RenderableSource;
import com.branwilliams.bundi.engine.shader.modular.ShadingModels;
import com.branwilliams.bundi.engine.shape.AABB3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.lwjgl.opengl.GL15.GL_DYNAMIC_DRAW;

/**
 * Draws the player's {@link AvatarModel} where the player is: a {@link RenderableSource} for the scene's
 * {@link com.branwilliams.bundi.engine.shader.modular.ModularRenderPass}. Every part shares one transform, whose
 * origin is the model's feet.
 * <br/><br/>
 * The model is skinned on the CPU ({@link Skinning}) and its positions and normals re-uploaded whenever it is posed
 * ({@link #applySkin}); it starts in its rest pose.
 */
public class PlayerAvatar implements RenderableSource, Destructible {

    private static final VertexFormat<VertexElements> FORMAT = VertexFormat.POSITION_NORMAL;

    private final AvatarModel model;

    private final Transformation transform = new Transformation();

    private final List<Renderable> renderables = new ArrayList<>();

    private final List<Mesh> meshes = new ArrayList<>();

    private final List<Material> materials = new ArrayList<>();

    /** Skinned positions and normals of each part, uploaded after each pose. */
    private final List<float[]> positions = new ArrayList<>(), normals = new ArrayList<>();

    private boolean visible = true;

    public PlayerAvatar(AvatarModel model) {
        this.model = model;
        Matrix4f[] rest = model.restSkinMatrices();
        for (AvatarModel.Part part : model.getParts()) {
            float[] skinnedPositions = new float[part.positions().length];
            float[] skinnedNormals = new float[part.normals().length];
            Skinning.skin(part, rest, model.getNormalization(), skinnedPositions, skinnedNormals);
            positions.add(skinnedPositions);
            normals.add(skinnedNormals);

            Mesh mesh = new Mesh();
            mesh.bind();
            mesh.storeAttribute(FORMAT.getElementIndex(VertexElements.POSITION), skinnedPositions,
                    VertexElements.POSITION.getSize(), GL_DYNAMIC_DRAW);
            mesh.storeAttribute(FORMAT.getElementIndex(VertexElements.NORMAL), skinnedNormals,
                    VertexElements.NORMAL.getSize(), GL_DYNAMIC_DRAW);
            mesh.storeIndices(part.indices());
            mesh.setVertexCount(part.vertexCount());
            mesh.unbind();
            mesh.setVertexFormat(FORMAT);

            Material material = Material.builder(ShadingModels.PBR)
                    .constant(SurfaceInputs.BASE_COLOR, part.baseColor())
                    .constant(SurfaceInputs.ROUGHNESS, part.roughness())
                    .constant(SurfaceInputs.METALLIC, part.metallic())
                    .build();
            meshes.add(mesh);
            materials.add(material);
            renderables.add(new Part(transform, mesh, material));
        }
    }

    /**
     * Poses the model.
     *
     * @param skin Each joint's skinning matrix into model space, e.g. from {@link AvatarAnimator#getSkinMatrices()}.
     * */
    public void applySkin(Matrix4f[] skin) {
        for (int i = 0; i < meshes.size(); i++) {
            Skinning.skin(model.getParts().get(i), skin, model.getNormalization(), positions.get(i), normals.get(i));
            Mesh mesh = meshes.get(i);
            mesh.updateAttribute(FORMAT.getElementIndex(VertexElements.POSITION), positions.get(i), 0);
            mesh.updateAttribute(FORMAT.getElementIndex(VertexElements.NORMAL), normals.get(i), 0);
        }
    }

    public AvatarModel getModel() {
        return model;
    }

    /**
     * Places the avatar.
     *
     * @param feet Where the model's feet go.
     * @param yaw The direction it faces in degrees: 0 faces +Z, 90 faces +X.
     * */
    public void setPose(Vector3f feet, float yaw) {
        transform.setPosition(feet.x, feet.y, feet.z);
        transform.getRotation().rotationY((float) Math.toRadians(yaw));
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public boolean isVisible() {
        return visible;
    }

    public Transformable getTransform() {
        return transform;
    }

    @Override
    public void forEach(Consumer<? super Renderable> visitor) {
        if (!visible) {
            return;
        }
        for (Renderable renderable : renderables) {
            visitor.accept(renderable);
        }
    }

    @Override
    public void destroy() {
        for (Mesh mesh : meshes) {
            mesh.destroy();
        }
        for (Material material : materials) {
            material.destroy();
        }
        meshes.clear();
        materials.clear();
        positions.clear();
        normals.clear();
        renderables.clear();
    }

    /**
     * One part of the model. Never culled: the avatar is small and almost always in view.
     */
    private record Part(Transformable transform, Mesh mesh, Material material) implements Renderable {

        @Override
        public Transformable getTransform() {
            return transform;
        }

        @Override
        public Mesh getMesh() {
            return mesh;
        }

        @Override
        public Material getMaterial() {
            return material;
        }

        @Override
        public AABB3f getBounds() {
            return null;
        }

        // Identity semantics, like the entity adapters: parts with equal components are still different parts.
        @Override
        public boolean equals(Object o) {
            return this == o;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
