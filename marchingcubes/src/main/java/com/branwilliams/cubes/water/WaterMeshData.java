package com.branwilliams.cubes.water;

/**
 * A section's water mesh as CPU arrays, ready to upload (see {@link WaterVertexElements#WATER_FORMAT}).
 *
 * @param lights Per vertex: sky, red, green and blue light, 0..1.
 * @param flows Per vertex: see {@link WaterVertexElements#FLOW}.
 * @param streams Per vertex: see {@link WaterVertexElements#STREAM}.
 */
public record WaterMeshData(float[] positions, float[] normals, float[] lights, float[] flows, float[] streams,
                            int[] indices, int vertexCount, int triangleCount) {

    /** A mesh with nothing to draw. */
    public static final WaterMeshData EMPTY = new WaterMeshData(new float[0], new float[0], new float[0],
            new float[0], new float[0], new int[0], 0, 0);

    public boolean isEmpty() {
        return triangleCount == 0;
    }

    public long byteSize() {
        return ((long) positions.length + normals.length + lights.length + flows.length + streams.length)
                * Float.BYTES
                + (long) indices.length * Integer.BYTES;
    }
}
