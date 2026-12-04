package com.branwilliams.cubes.builder;

/**
 * A section's mesh as CPU arrays, ready to upload. Built on a worker and handed to the main thread, so it owns its
 * arrays outright.
 *
 * @param indices The index buffer, or null for a flat (unindexed) mesh.
 * @param lights Per vertex (sky, red, green, blue), or null for a mesh without light.
 */
public record SectionMeshData(float[] positions, float[] normals, float[] materialIds, float[] materialWeights,
                              float[] lights, int[] indices, int vertexCount, int triangleCount) {

    /**
     * @return True if the mesh has no triangles, so there is nothing to draw.
     * */
    public boolean isEmpty() {
        return triangleCount == 0;
    }

    /**
     * @return The bytes the upload sends to the GPU.
     * */
    public long byteSize() {
        long floats = (long) positions.length + normals.length + materialIds.length + materialWeights.length
                + (lights == null ? 0 : lights.length);
        return floats * Float.BYTES + (indices == null ? 0 : (long) indices.length * Integer.BYTES);
    }
}
