package com.branwilliams.cubes.player;

import com.branwilliams.cubes.player.model.AnimationClip;
import com.branwilliams.cubes.player.model.Pose;
import com.branwilliams.cubes.player.model.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reads the goose and checks it is usable as the player's avatar.
 */
public class AvatarModelTest {

    private static final float HEIGHT = 1F;

    private static AvatarModel goose;

    @BeforeAll
    public static void load() throws IOException {
        goose = AvatarModel.loadResource(GooseRig.MODEL, HEIGHT);
    }

    /**
     * @return Every part's rest pose positions in model space, concatenated per part.
     * */
    private static float[][] restPositions() {
        Matrix4f[] skin = goose.restSkinMatrices();
        float[][] positions = new float[goose.getParts().size()][];
        for (int p = 0; p < positions.length; p++) {
            AvatarModel.Part part = goose.getParts().get(p);
            positions[p] = new float[part.positions().length];
            Skinning.skin(part, skin, goose.getNormalization(), positions[p], null);
        }
        return positions;
    }

    @Test
    public void testRestPoseIsTheBindPose() {
        // Skinned with the rest pose, every vertex lands where the file put it.
        float[][] rest = restPositions();
        Matrix4f normalization = goose.getNormalization();
        Vector3f expected = new Vector3f();
        for (int p = 0; p < rest.length; p++) {
            float[] bind = goose.getParts().get(p).positions();
            for (int i = 0; i < bind.length; i += 3) {
                normalization.transformPosition(expected.set(bind[i], bind[i + 1], bind[i + 2]));
                assertEquals(expected.x, rest[p][i], 1e-4F);
                assertEquals(expected.y, rest[p][i + 1], 1e-4F);
                assertEquals(expected.z, rest[p][i + 2], 1e-4F);
            }
        }
    }

    @Test
    public void testIsScaledToStandOnTheOrigin() {
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY);
        Vector3f max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (float[] p : restPositions()) {
            for (int i = 0; i < p.length; i += 3) {
                min.min(new Vector3f(p[i], p[i + 1], p[i + 2]));
                max.max(new Vector3f(p[i], p[i + 1], p[i + 2]));
            }
        }
        assertEquals(0F, min.y, 1e-5F);
        assertEquals(HEIGHT, max.y, 1e-5F);
        assertEquals(0F, min.x + max.x, 1e-4F, "centered in x");
        assertEquals(0F, min.z + max.z, 1e-4F, "centered in z");
        // Upright: taller than it is wide.
        assertTrue(goose.getSize().y > goose.getSize().x, "size " + goose.getSize());
    }

    @Test
    public void testHasEachMaterialAsASkinnedPart() {
        // Eyes, beak, body and feet.
        assertEquals(4, goose.getParts().size());
        int joints = goose.getSkeleton().size();
        for (AvatarModel.Part part : goose.getParts()) {
            assertTrue(part.triangleCount() > 0, part.name());
            assertEquals(part.positions().length, part.normals().length, part.name());
            assertEquals(part.vertexCount() * 4, part.weights().length, part.name());
            for (int index : part.indices()) {
                assertTrue(index >= 0 && index < part.vertexCount(), part.name() + " index " + index);
            }
            for (int v = 0; v < part.vertexCount(); v++) {
                float sum = 0F;
                for (int k = 0; k < 4; k++) {
                    sum += part.weights()[v * 4 + k];
                    assertTrue(part.joints()[v * 4 + k] < joints);
                }
                assertEquals(1F, sum, 1e-4F, part.name() + " vertex " + v);
            }
        }
    }

    @Test
    public void testFacesPlusZWithTheBeakUpFront() {
        float[][] rest = restPositions();
        int beak = -1;
        for (int p = 0; p < goose.getParts().size(); p++) {
            AvatarModel.Part part = goose.getParts().get(p);
            if (part.baseColor().x > 0.9F && part.baseColor().z < 0.1F) {
                beak = p;
            }
        }
        assertTrue(beak >= 0, "no orange part");
        float y = 0F, z = 0F;
        for (int i = 0; i < rest[beak].length; i += 3) {
            y += rest[beak][i + 1];
            z += rest[beak][i + 2];
        }
        int count = rest[beak].length / 3;
        assertTrue(z / count > 0.2F, "the beak is at the front, z " + z / count);
        assertTrue(y / count > 0.75F, "the beak is up on the head, y " + y / count);
    }

    @Test
    public void testDoubleSidedPartsHaveBackFaces() {
        for (AvatarModel.Part part : goose.getParts()) {
            int half = part.vertexCount() / 2;
            int[] indices = part.indices();
            int triangles = indices.length / 2;
            for (int t = 0; t < triangles; t += 3) {
                assertEquals(indices[t] + half, indices[triangles + t], part.name());
                assertEquals(indices[t + 2] + half, indices[triangles + t + 1], part.name());
                assertEquals(indices[t + 1] + half, indices[triangles + t + 2], part.name());
            }
            assertEquals(-part.normals()[1], part.normals()[half * 3 + 1], 1e-6F, part.name());
            assertEquals(part.joints()[0], part.joints()[half * 4], part.name());
        }
    }

    @Test
    public void testColorsComeFromTheMaterials() {
        long white = goose.getParts().stream().filter(part -> part.baseColor().x > 0.9F
                && part.baseColor().y > 0.9F && part.baseColor().z > 0.9F).count();
        long black = goose.getParts().stream().filter(part -> part.baseColor().x < 0.05F
                && part.baseColor().y < 0.05F && part.baseColor().z < 0.05F).count();
        assertEquals(1, white, "the body");
        assertEquals(1, black, "the eyes");
    }

    @Test
    public void testHasTheRigsJointsAndClips() {
        Skeleton skeleton = goose.getSkeleton();
        assertEquals(18, skeleton.size());
        for (GooseRig.Leg leg : GooseRig.LEGS) {
            int hip = skeleton.indexOf(leg.hip()), ankle = skeleton.indexOf(leg.ankle());
            int toe = skeleton.indexOf(leg.toe());
            assertTrue(hip >= 0 && ankle >= 0 && toe >= 0, leg.toString());
            assertEquals(hip, skeleton.getParent(ankle));
            assertEquals(ankle, skeleton.getParent(toe));
        }
        // Cycles at 24 frames per second, the last frame blending back into the first.
        assertEquals(1F, goose.getClip(GooseRig.WALK).getDuration(), 1e-4F);
        assertEquals(16F / 24F, goose.getClip(GooseRig.RUN).getDuration(), 1e-4F);
        assertEquals(2F, goose.getClip(GooseRig.SWIM).getDuration(), 1e-4F);
        assertEquals(1F, goose.getClip(GooseRig.SWIM_FAST).getDuration(), 1e-4F);
        // The jump ends where it starts, so it spans its keys: frames 1 to 36.
        assertEquals(35F / 24F, goose.getClip(GooseRig.JUMP).getDuration(), 1e-4F);
    }

    @Test
    public void testWalkLoopsSmoothly() {
        AnimationClip walk = goose.getClip(GooseRig.WALK);
        Skeleton skeleton = goose.getSkeleton();
        Pose a = new Pose(skeleton.size()).set(skeleton.getRestPose());
        Pose b = new Pose(skeleton.size()).set(skeleton.getRestPose());
        // Across the loop's seam, as close as two neighboring moments elsewhere.
        walk.sample(walk.getDuration() - 1e-3F, a);
        walk.sample(1e-3F, b);
        for (int i = 0; i < skeleton.size(); i++) {
            assertTrue(Math.abs(a.rotations[i].dot(b.rotations[i])) > 0.999F, skeleton.getName(i));
            assertEquals(0F, a.translations[i].distance(b.translations[i]), 0.05F, skeleton.getName(i));
        }
    }

    @Test
    public void testWalkGroundSpeedComesFromThePlantedFeet() {
        Skeleton skeleton = goose.getSkeleton();
        int[] ankles = new int[GooseRig.LEGS.size()];
        for (int i = 0; i < ankles.length; i++) {
            ankles[i] = skeleton.indexOf(GooseRig.LEGS.get(i).ankle());
        }
        float speed = goose.getClip(GooseRig.WALK).estimateGroundSpeed(skeleton, skeleton.getRestPose(), ankles)
                * goose.getScale();
        // Each foot moves 0.012 scene units back over the half second it is down; the goose is 0.145 tall.
        assertEquals(0.012F / 0.5F / 0.1449F, speed, 0.02F);
    }
}
