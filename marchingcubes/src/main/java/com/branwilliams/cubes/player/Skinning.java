package com.branwilliams.cubes.player;

import org.joml.Matrix4f;

/**
 * Linear blend skinning on the CPU: each vertex is moved by the weighted sum of its joints' skinning matrices. The
 * avatar is a few thousand vertices, so this costs little and keeps skinning out of the shaders.
 */
public final class Skinning {

    private Skinning() {}

    /**
     * @param skin The skinning matrix of each joint: joint transform times inverse bind matrix (and anything after,
     *             e.g. the model's normalization).
     * @param unskinned The matrix for vertices without weights.
     * @param positions Receives the skinned positions.
     * @param normals Receives the skinned unit normals, or null to skip them.
     * */
    public static void skin(AvatarModel.Part part, Matrix4f[] skin, Matrix4f unskinned, float[] positions,
                            float[] normals) {
        float[] bindPositions = part.positions();
        float[] bindNormals = part.normals();
        int[] joints = part.joints();
        float[] weights = part.weights();
        float[] m = new float[12];
        for (int v = 0; v < part.vertexCount(); v++) {
            java.util.Arrays.fill(m, 0F);
            float total = 0F;
            for (int k = 0; k < 4; k++) {
                float w = weights[v * 4 + k];
                if (w <= 0F) {
                    continue;
                }
                add(m, skin[joints[v * 4 + k]], w);
                total += w;
            }
            if (total <= 0F) {
                add(m, unskinned, 1F);
            }
            int i = v * 3;
            float x = bindPositions[i], y = bindPositions[i + 1], z = bindPositions[i + 2];
            positions[i] = m[0] * x + m[3] * y + m[6] * z + m[9];
            positions[i + 1] = m[1] * x + m[4] * y + m[7] * z + m[10];
            positions[i + 2] = m[2] * x + m[5] * y + m[8] * z + m[11];
            if (normals != null) {
                // Joints scale uniformly, so the blended matrix carries normals (up to length).
                float nx = bindNormals[i], ny = bindNormals[i + 1], nz = bindNormals[i + 2];
                float ox = m[0] * nx + m[3] * ny + m[6] * nz;
                float oy = m[1] * nx + m[4] * ny + m[7] * nz;
                float oz = m[2] * nx + m[5] * ny + m[8] * nz;
                float length = (float) Math.sqrt(ox * ox + oy * oy + oz * oz);
                if (length > 1e-12F) {
                    ox /= length;
                    oy /= length;
                    oz /= length;
                }
                normals[i] = ox;
                normals[i + 1] = oy;
                normals[i + 2] = oz;
            }
        }
    }

    /**
     * Adds the affine part of a matrix (column major, 3 rows by 4 columns) times a weight.
     * */
    private static void add(float[] m, Matrix4f matrix, float w) {
        m[0] += matrix.m00() * w;
        m[1] += matrix.m01() * w;
        m[2] += matrix.m02() * w;
        m[3] += matrix.m10() * w;
        m[4] += matrix.m11() * w;
        m[5] += matrix.m12() * w;
        m[6] += matrix.m20() * w;
        m[7] += matrix.m21() * w;
        m[8] += matrix.m22() * w;
        m[9] += matrix.m30() * w;
        m[10] += matrix.m31() * w;
        m[11] += matrix.m32() * w;
    }
}
