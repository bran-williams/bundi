package com.branwilliams.bundi.engine.util;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shader.Transformation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the billboard model matrices and the camera/transformation conventions they depend on.
 */
public class BillboardTest {

    // Camera vectors are built with Mathf's sin/cos lookup table, which is accurate to roughly 1e-3.
    private static final float EPSILON = 2e-3F;

    private static final float[][] YAW_PITCH = {
            { -90F, 0F }, { 0F, 0F }, { 90F, 0F }, { 180F, 0F }, { 37F, 25F }, { -135F, -60F }, { 220F, 80F }
    };

    private static void assertVector(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, EPSILON, "x of " + actual);
        assertEquals(expected.y, actual.y, EPSILON, "y of " + actual);
        assertEquals(expected.z, actual.z, EPSILON, "z of " + actual);
    }

    /** The direction local +Z (the normal of an XY quad) points after being transformed by the matrix. */
    private static Vector3f quadNormal(Matrix4f matrix) {
        return matrix.transformDirection(new Vector3f(0F, 0F, 1F)).normalize();
    }

    private static Camera camera(float yaw, float pitch) {
        Camera camera = new Camera(new Vector3f(), yaw, pitch);
        camera.toViewMatrix();
        return camera;
    }

    @Test
    public void testSphericalBillboardFacesCamera() {
        for (float[] yp : YAW_PITCH) {
            Camera camera = camera(yp[0], yp[1]);
            Transformable transformable = new Transformation().position(1F, 2F, 3F)
                    .rotateFromEuler(0F, 0F, 0.7F);

            Matrix4f matrix = Mathf.toSphericalBillboardedModelMatrix(new Matrix4f(), transformable, camera);

            assertVector(camera.getFront().negate(new Vector3f()), quadNormal(matrix));
            assertVector(new Vector3f(1F, 2F, 3F), matrix.getTranslation(new Vector3f()));
        }
    }

    @Test
    public void testCylindricalBillboardFacesCameraHorizontally() {
        for (float[] yp : YAW_PITCH) {
            Camera camera = camera(yp[0], yp[1]);
            Transformable transformable = new Transformation().rotateFromEuler(0F, 0F, 0.7F);

            Matrix4f matrix = Mathf.toCylindricalBillboardedModelMatrix(new Matrix4f(), transformable, camera);

            Vector3f expected = camera.getFront().negate(new Vector3f());
            expected.y = 0F;
            expected.normalize();
            assertVector(expected, quadNormal(matrix));

            // Without roll it stays upright: local Y maps onto world Y regardless of the camera's pitch.
            Matrix4f unrolled = Mathf.toCylindricalBillboardedModelMatrix(new Matrix4f(), new Transformation(), camera);
            assertVector(new Vector3f(0F, 1F, 0F), unrolled.transformDirection(new Vector3f(0F, 1F, 0F)));
        }
    }

    @Test
    public void testCameraLookAt() {
        Vector3f[] targets = {
                new Vector3f(0F, 0F, -2F), new Vector3f(5F, 1F, 0F), new Vector3f(-3F, -4F, 2F), new Vector3f(1F, 6F, 1F)
        };
        Vector3f position = new Vector3f(1F, 2F, 3F);
        for (Vector3f target : targets) {
            Camera camera = new Camera(new Vector3f(position));
            camera.lookAt(target);
            camera.toViewMatrix();
            assertVector(target.sub(position, new Vector3f()).normalize(), camera.getFront());
        }
    }

    @Test
    public void testSetRotationFromEulerReplaces() {
        Transformation transformation = new Transformation();
        transformation.setRotationFromEuler(0.5F, 0F, 0F);
        transformation.setRotationFromEuler(0.5F, 0F, 0F);
        assertVector(new Vector3f(0.5F, 0F, 0F), transformation.getRotationAsEuler());
    }

    @Test
    public void testRotateFromEulerAccumulates() {
        Transformation transformation = new Transformation();
        transformation.rotateFromEuler(0.25F, 0F, 0F).rotateFromEuler(0.25F, 0F, 0F);
        assertVector(new Vector3f(0.5F, 0F, 0F), transformation.getRotationAsEuler());
    }

    @Test
    public void testEmptyTransformableIsImmutable() {
        Transformable.empty().rotateFromEuler(1F, 1F, 1F);
        Transformable.empty().add(new Transformation().position(1F, 1F, 1F).rotateFromEuler(1F, 0F, 0F));
        assertVector(new Vector3f(), Transformable.empty().getPosition());
        assertEquals(1F, Transformable.empty().getRotation().w, EPSILON);
    }
}
