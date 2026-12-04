package com.branwilliams.cubes.builder;

import com.branwilliams.cubes.world.TerrainSection;

/**
 * Puts finished mesh data on the GPU for a section, and takes it back off. Called on the main thread only. Tests use
 * an implementation without OpenGL.
 */
public interface SectionMeshUploader {

    /**
     * Gives the section the mesh, replacing any it had. An empty mesh releases the section's mesh instead.
     *
     * @return The bytes uploaded.
     * */
    long upload(TerrainSection section, SectionMeshData data);

    /**
     * Gives the section the water mesh, replacing any it had. An empty mesh releases the section's water mesh.
     *
     * @return The bytes uploaded.
     * */
    default long uploadWater(TerrainSection section, com.branwilliams.cubes.water.WaterMeshData data) {
        return data.byteSize();
    }

    /**
     * Takes the section's meshes (terrain and water) away, e.g. when its column unloads, so they can be reused.
     * */
    void release(TerrainSection section);

    /**
     * Frees everything this uploader holds.
     * */
    void destroy();

    /**
     * An uploader that keeps nothing: sections never get a mesh to draw.
     * */
    SectionMeshUploader NONE = new SectionMeshUploader() {
        @Override
        public long upload(TerrainSection section, SectionMeshData data) {
            return data.byteSize();
        }

        @Override
        public void release(TerrainSection section) {
        }

        @Override
        public void destroy() {
        }
    };
}
