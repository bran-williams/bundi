package com.branwilliams.bundi.engine.mesh;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.texture.Texture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL31.glDrawArraysInstanced;
import static org.lwjgl.opengl.GL31.glDrawElementsInstanced;

/**
 * Renders meshes.
 * */
public enum MeshRenderer {
    INSTANCE;

    private static final Logger log = LoggerFactory.getLogger(MeshRenderer.class);

    /**
     * Sets up in the information required to render this mesh with the given material.
     * */
    public static void bind(Mesh mesh, Material material) {
        mesh.bind();
        mesh.enable();

        if (doesMaterialHaveTextures(material)) {
            Texture[] textures = material.getTextures();
            for (int i = 0; i < textures.length; i++) {
                if (textures[i] != null) {
                    glActiveTexture(GL_TEXTURE0 + i);
                    textures[i].bind();
                }
            }
        }
        if (mesh.hasIndices()) {
            mesh.getEbo().bind();
        }
    }

    /**
     * Binds and renders a given mesh with the given material.
     * */
    public static void render(Mesh mesh, Material material) {
        bind(mesh, material);
        render(mesh);
        unbind(mesh, material);
    }

    /**
     * Binds and renders a given mesh with the given material, overriding the mesh's primitive type, e.g. with
     * GL_PATCHES for tessellated programs.
     * */
    public static void render(Mesh mesh, Material material, int renderMode) {
        bind(mesh, material);
        render(mesh, renderMode);
        unbind(mesh, material);
    }

    /**
     * Renders the provided render batch.
     * */
    public static void render(Mesh mesh) {
        render(mesh, mesh.getRenderMode());
    }

    /**
     * Renders the provided render batch as the given primitive type.
     * */
    public static void render(Mesh mesh, int renderMode) {
        if (mesh.hasIndices()) {
            if (mesh.hasInstances()) {
                glDrawElementsInstanced(renderMode, mesh.getIndiceCount(), GL_UNSIGNED_INT, 0,
                        mesh.getInstanceCount());
            } else {
                glDrawElements(renderMode, mesh.getIndiceCount(), GL_UNSIGNED_INT, 0);
            }
        } else {
            if (mesh.getVertexCount() <= 0) {
                log.error("Mesh has a vertex count of zero: " + mesh);
            } else if (mesh.hasInstances()) {
                glDrawArraysInstanced(renderMode, 0, mesh.getVertexCount(), mesh.getInstanceCount());
            } else {
                glDrawArrays(renderMode, 0, mesh.getVertexCount());
            }
        }
    }

    /**
     * Undoes everything the setup function did to enable this mesh to be rendered.
     * */
    public static void unbind(Mesh mesh, Material material) {
        if (doesMaterialHaveTextures(material)) {
            Texture[] textures = material.getTextures();
            for (int i = 0; i < textures.length; i++) {
                if (textures[i] != null) {
                    glActiveTexture(GL_TEXTURE0 + i);
                    Texture.unbind(textures[i]);
                }
            }
        }

        if (mesh.hasIndices()) {
            mesh.getEbo().unbind();
        }

        mesh.disable();
        mesh.unbind();
    }

    private static boolean doesMaterialHaveTextures(Material material) {
        return material != null && material.hasTextures();
    }
}