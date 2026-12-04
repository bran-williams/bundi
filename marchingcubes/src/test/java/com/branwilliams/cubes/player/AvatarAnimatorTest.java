package com.branwilliams.cubes.player;

import com.branwilliams.cubes.player.model.Skeleton;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Poses the goose over analytic terrain and checks where its feet go.
 */
public class AvatarAnimatorTest {

    private static final float FRAME = 1F / 60F;

    private static AvatarModel goose;

    @BeforeAll
    public static void load() throws IOException {
        goose = AvatarModel.loadResource(GooseRig.MODEL, 1F);
    }

    /** Solid below y = 3.4 + slopeX * x + slopeZ * z. */
    private static IsoSampler ground(float slopeX, float slopeZ) {
        return (x, y, z) -> 3.4F + slopeX * x + slopeZ * z - y;
    }

    private static float groundHeight(float slopeX, float slopeZ, float x, float z) {
        return 3.4F + slopeX * x + slopeZ * z;
    }

    /**
     * A body settled on the terrain, the animator, and the scene: everything one frame needs.
     */
    private static final class Rig {
        final FieldCollisionWorld world;
        final PlayerBody body = new PlayerBody();
        final AvatarAnimator animator = new AvatarAnimator(goose);
        final PlayerInput input = new PlayerInput();
        float yaw;

        Rig(FieldCollisionWorld world, float x, float z) {
            this.world = world;
            body.setPosition(x, 8F, z);
            for (int i = 0; i < 180; i++) {
                body.step(world, input, Player.STEP);
            }
        }

        Vector3f feet() {
            Vector3f p = body.getPosition();
            return new Vector3f(p.x, p.y - body.getRadius(), p.z);
        }

        /** Steps the body and poses the avatar for a number of frames. */
        void run(int frames) {
            for (int i = 0; i < frames; i++) {
                body.step(world, input, Player.STEP);
                animator.update(body, feet(), yaw, world, FRAME);
            }
        }

        /** A joint's position in the world. */
        Vector3f joint(String name) {
            Matrix4f sceneToWorld = new Matrix4f().translation(feet()).rotateY((float) Math.toRadians(yaw))
                    .mul(goose.getNormalization());
            int joint = goose.getSkeleton().indexOf(name);
            return sceneToWorld.transformPosition(animator.getGlobals()[joint].getTranslation(new Vector3f()));
        }
    }

    /** How high the ankles sit above the sole at rest, in world units. */
    private static float ankleHeight() {
        Skeleton skeleton = goose.getSkeleton();
        Matrix4f[] rest = skeleton.newMatrices();
        skeleton.computeGlobals(skeleton.getRestPose(), rest);
        int ankle = skeleton.indexOf(GooseRig.LEGS.get(0).ankle());
        return goose.getNormalization().transformPosition(rest[ankle].getTranslation(new Vector3f())).y;
    }

    @Test
    public void testStandsInTheRestPoseOnFlatGround() {
        Rig rig = new Rig(new FieldCollisionWorld(ground(0F, 0F)), 8.3F, 8.6F);
        rig.run(60);

        assertEquals(1F, rig.animator.getIdleWeight(), 1e-4F);
        assertEquals(1F, rig.animator.getIkWeight(), 1e-4F);
        // Lowered only by the gap the body's sphere keeps above the ground.
        assertEquals(0F, rig.animator.getDrop(), 2e-3F);
        // The skin is the rest pose's.
        Matrix4f[] rest = goose.restSkinMatrices();
        Matrix4f[] skin = rig.animator.getSkinMatrices();
        for (int i = 0; i < rest.length; i++) {
            assertTrue(rest[i].equals(skin[i], 3e-3F), goose.getSkeleton().getName(i));
        }
        for (GooseRig.Leg leg : GooseRig.LEGS) {
            assertEquals(3.4F + ankleHeight(), rig.joint(leg.ankle()).y, 0.01F, leg.ankle());
        }
    }

    /**
     * @return How far each ankle is above where it would stand on the ground under it.
     * */
    private static float[] aboveGround(Rig rig, float slopeX, float slopeZ) {
        float[] above = new float[GooseRig.LEGS.size()];
        for (int i = 0; i < above.length; i++) {
            Vector3f ankle = rig.joint(GooseRig.LEGS.get(i).ankle());
            above[i] = ankle.y - groundHeight(slopeX, slopeZ, ankle.x, ankle.z) - ankleHeight();
        }
        return above;
    }

    @Test
    public void testEachFootReachesTheGroundUnderItOnASideSlope() {
        for (float slope : new float[] {0.3F, -0.3F}) {
            Rig rig = new Rig(new FieldCollisionWorld(ground(slope, 0F)), 8.3F, 8.6F);
            rig.run(60);

            float[] above = aboveGround(rig, slope, 0F);
            for (int i = 0; i < above.length; i++) {
                assertEquals(0F, above[i], 0.01F, GooseRig.LEGS.get(i).ankle() + " on slope " + slope);
            }
            // The feet are at different heights, and the body came down so the lower one reaches.
            float left = rig.joint(GooseRig.LEGS.get(0).ankle()).y, right = rig.joint(GooseRig.LEGS.get(1).ankle()).y;
            assertTrue(Math.abs(left - right) > 0.05F, "slope " + slope);
            assertTrue(rig.animator.getDrop() > 0.01F, "lowered " + rig.animator.getDrop() + " on slope " + slope);
        }
    }

    @Test
    public void testNoFootSinksIntoASlopeTooSteepForBothToReach() {
        // 29 degrees across: more height between the feet than the legs can stretch and shorten to cover.
        float slope = 0.55F;
        Rig rig = new Rig(new FieldCollisionWorld(ground(slope, 0F)), 8.3F, 8.6F);
        rig.run(60);

        float[] above = aboveGround(rig, slope, 0F);
        // The uphill foot (+X, the first leg) stands on the ground; the downhill one hangs a little above it.
        assertEquals(0F, above[0], 0.01F, "uphill");
        assertTrue(above[1] > -0.01F && above[1] < 0.08F, "downhill " + above[1]);
    }

    @Test
    public void testPlantedFeetTiltWithTheSlope() {
        float slope = 0.4F;
        Rig rig = new Rig(new FieldCollisionWorld(ground(0F, slope)), 8.3F, 8.6F);
        rig.run(60);

        for (GooseRig.Leg leg : GooseRig.LEGS) {
            Vector3f ankle = rig.joint(leg.ankle()), toe = rig.joint(leg.toe());
            // The foot (facing +Z, up the slope) lies along the ground.
            assertEquals(slope * (toe.z - ankle.z), toe.y - ankle.y, 0.01F, leg.toe());
            assertTrue(toe.z - ankle.z > 0.1F, "the foot points forward");
        }
    }

    @Test
    public void testFeetFollowTheGroundWhileWalking() {
        Rig rig = new Rig(new FieldCollisionWorld(ground(0.25F, 0F)), 8.3F, 8.6F);
        rig.input.moveZ = 1F;
        rig.run(30);
        float lowest = Float.POSITIVE_INFINITY;
        for (int frame = 0; frame < 120; frame++) {
            rig.run(1);
            float nearest = Float.POSITIVE_INFINITY;
            for (GooseRig.Leg leg : GooseRig.LEGS) {
                Vector3f ankle = rig.joint(leg.ankle());
                float above = ankle.y - groundHeight(0.25F, 0F, ankle.x, ankle.z) - ankleHeight();
                lowest = Math.min(lowest, above);
                nearest = Math.min(nearest, above);
            }
            // One foot is always down.
            assertTrue(nearest < 0.015F, "both feet up by " + nearest + " at frame " + frame);
        }
        assertTrue(lowest > -0.015F, "a foot went into the ground by " + -lowest);
        assertEquals(1F, rig.animator.getWalkWeight(), 1e-4F);
        assertEquals(1F, rig.animator.getIkWeight(), 1e-4F);
    }

    @Test
    public void testWalkPlaysAtTheBodysSpeed() {
        Rig rig = new Rig(new FieldCollisionWorld(ground(0F, 0F)), 8.3F, 8.6F);
        float groundSpeed = rig.animator.getWalkGroundSpeed();
        // Slow enough for the clip to match exactly.
        rig.body.getSettings().walkSpeed = groundSpeed * 2F;
        rig.input.moveX = 1F;
        rig.run(60);
        assertEquals(2F, rig.animator.getWalkRate(), 0.05F);

        // Faster than the clip can play: it plays at its fastest.
        rig.body.getSettings().walkSpeed = 2.5F;
        rig.run(60);
        assertEquals(3F, rig.animator.getWalkRate(), 1e-4F);
    }

    @Test
    public void testSwimsWithoutLegIk() {
        FieldCollisionWorld world = new FieldCollisionWorld((x, y, z) -> 2F - y).withWaterSurface(6.5F);
        Rig rig = new Rig(world, 8.3F, 8.6F);
        rig.run(240);

        assertEquals(PlayerBody.MovementState.SWIMMING, rig.body.getState());
        assertEquals(1F, rig.animator.getSwimWeight(), 1e-4F);
        assertEquals(0F, rig.animator.getWalkWeight(), 1e-4F);
        assertEquals(0F, rig.animator.getIkWeight(), 1e-4F);
    }

    @Test
    public void testLegsStretchNoFurtherThanTheirLimit() {
        // A cliff: ground at 3.4 for x < 9, far below beyond. The goose stands at the edge, its +X leg over the drop.
        IsoSampler cliff = (x, y, z) -> x < 9 ? 3.4F - y : -2F - y;
        Rig rig = new Rig(new FieldCollisionWorld(cliff), 8.95F, 8.6F);
        rig.yaw = 0F;
        rig.run(60);

        Skeleton skeleton = goose.getSkeleton();
        for (LegIk.Chain leg : rig.animator.getLegs()) {
            Vector3f hip = rig.animator.getGlobals()[leg.hip()].getTranslation(new Vector3f());
            Vector3f ankle = rig.animator.getGlobals()[leg.ankle()].getTranslation(new Vector3f());
            assertTrue(hip.distance(ankle) <= leg.restLength() * 1.15F + 1e-5F, skeleton.getName(leg.hip()));
        }
        float maxDrop = rig.animator.getLegs()[0].restLength() * 0.6F * goose.getScale();
        assertTrue(rig.animator.getDrop() <= maxDrop + 1e-4F, "lowered " + rig.animator.getDrop());
    }

    @Test
    public void testRunsWhenSprinting() {
        Rig rig = new Rig(new FieldCollisionWorld(ground(0F, 0F)), 8.3F, 8.6F);
        rig.input.moveZ = 1F;
        rig.input.sprint = true;
        rig.run(60);

        assertEquals(1F, rig.animator.getWeight(AvatarAnimator.Motion.RUN), 1e-4F);
        assertEquals(0F, rig.animator.getWalkWeight(), 1e-4F);
        assertTrue(rig.animator.getRunGroundSpeed() > rig.animator.getWalkGroundSpeed(),
                "the run's strides are longer");
        float expected = Math.min(3F, rig.body.getSettings().runSpeed / rig.animator.getRunGroundSpeed());
        assertEquals(expected, rig.animator.getRunRate(), 1e-3F);

        // Back to walking speed: back to the walk.
        rig.input.sprint = false;
        rig.run(60);
        assertEquals(1F, rig.animator.getWalkWeight(), 1e-4F);
        assertEquals(0F, rig.animator.getWeight(AvatarAnimator.Motion.RUN), 1e-4F);
    }

    @Test
    public void testSwimsFastWhenSprinting() {
        FieldCollisionWorld world = new FieldCollisionWorld((x, y, z) -> 2F - y).withWaterSurface(6.5F);
        Rig rig = new Rig(world, 8.3F, 8.6F);
        rig.input.moveZ = 1F;
        rig.input.sprint = true;
        rig.run(120);

        assertEquals(PlayerBody.MovementState.SWIMMING, rig.body.getState());
        assertEquals(1F, rig.animator.getWeight(AvatarAnimator.Motion.SWIM_FAST), 1e-4F);
        assertEquals(0F, rig.animator.getSwimWeight(), 1e-4F);
    }

    @Test
    public void testFindsTheJumpClipsTakeoffTopAndLanding() {
        float[] markers = new AvatarAnimator(goose).getJumpMarkers();
        float duration = goose.getClip(GooseRig.JUMP).getDuration();
        // The clip crouches for about half a second, is in the air until about a second in, then recovers.
        assertTrue(markers[0] > 0.3F && markers[0] < 0.55F, "takeoff " + markers[0]);
        assertTrue(markers[1] > markers[0] && markers[1] < markers[2], "top " + markers[1]);
        assertTrue(markers[2] > 0.8F && markers[2] < 1.05F && markers[2] < duration, "landing " + markers[2]);
    }

    @Test
    public void testJumpPlaysThroughTheFlightAndLanding() {
        Rig rig = new Rig(new FieldCollisionWorld(ground(0F, 0F)), 8.3F, 8.6F);
        rig.run(30);
        float[] markers = rig.animator.getJumpMarkers();
        int root = goose.getSkeleton().indexOf("joint4");
        Matrix4f[] rest = goose.getSkeleton().newMatrices();
        goose.getSkeleton().computeGlobals(goose.getSkeleton().getRestPose(), rest);

        rig.input.jump = true;
        rig.run(1);
        rig.input.jump = false;
        assertTrue(rig.animator.isJumping());

        float previous = rig.animator.getJumpTime();
        boolean sawTop = false, landed = false;
        for (int frame = 0; frame < 240 && rig.animator.isJumping(); frame++) {
            rig.run(1);
            float time = rig.animator.getJumpTime();
            assertTrue(time >= previous, "the clip never runs backwards");
            previous = time;
            if (rig.body.getState() == PlayerBody.MovementState.AIRBORNE) {
                if (frame > 10) {
                    assertEquals(1F, rig.animator.getWeight(AvatarAnimator.Motion.JUMP), 1e-4F);
                    assertEquals(0F, rig.animator.getIkWeight(), 1e-4F, "the legs move freely in the air");
                    // The physics lifts the body; the clip doesn't lift it again.
                    assertTrue(rig.animator.getGlobals()[root].m31() <= rest[root].m31() + 1e-4F, "frame " + frame);
                }
                if (Math.abs(rig.body.getVelocity().y) < 0.3F) {
                    assertEquals(markers[1], time, 0.05F, "at the top of the jump, the clip's top");
                    sawTop = true;
                }
            } else if (!landed) {
                landed = true;
                assertTrue(time >= markers[2] - 1e-4F, "landing plays the clip's landing, at " + time);
            }
        }
        assertTrue(sawTop);
        assertTrue(landed);
        assertFalse(rig.animator.isJumping(), "the landing finishes");
        rig.run(30);
        assertEquals(1F, rig.animator.getIdleWeight(), 1e-4F);
        assertEquals(1F, rig.animator.getIkWeight(), 1e-4F);
    }

    @Test
    public void testFallingPlaysTheJumpsFall() {
        FieldCollisionWorld world = new FieldCollisionWorld(ground(0F, 0F));
        PlayerBody body = new PlayerBody();
        body.setPosition(8.3F, 7F, 8.6F);
        AvatarAnimator animator = new AvatarAnimator(goose);
        boolean fell = false;
        for (int frame = 0; frame < 120; frame++) {
            body.step(world, new PlayerInput(), Player.STEP);
            Vector3f feet = new Vector3f(body.getPosition()).sub(0F, body.getRadius(), 0F);
            animator.update(body, feet, 0F, world, FRAME);
            if (body.getState() == PlayerBody.MovementState.AIRBORNE && animator.isJumping()) {
                fell = true;
                assertTrue(animator.getJumpTime() >= animator.getJumpMarkers()[1] - 1e-4F, "falling, past the top");
            }
        }
        assertTrue(fell);
    }

    @Test
    public void testAHopDoesNotPlayTheJump() {
        // A drop of 0.15: in the air for about 0.13 seconds.
        FieldCollisionWorld world = new FieldCollisionWorld(ground(0F, 0F));
        PlayerBody body = new PlayerBody();
        body.setPosition(8.3F, 3.4F + body.getRadius() + 0.15F, 8.6F);
        AvatarAnimator animator = new AvatarAnimator(goose);
        for (int frame = 0; frame < 60; frame++) {
            body.step(world, new PlayerInput(), Player.STEP);
            Vector3f feet = new Vector3f(body.getPosition()).sub(0F, body.getRadius(), 0F);
            animator.update(body, feet, 0F, world, FRAME);
            assertFalse(animator.isJumping(), "frame " + frame);
        }
    }

    // --- The solver on its own

    @Test
    public void testSolverPutsTheAnkleOnTheTargetAndCarriesTheFoot() {
        Skeleton skeleton = goose.getSkeleton();
        Matrix4f[] globals = skeleton.newMatrices();
        skeleton.computeGlobals(skeleton.getRestPose(), globals);
        GooseRig.Leg rigLeg = GooseRig.LEGS.get(0);
        int hip = skeleton.indexOf(rigLeg.hip()), ankle = skeleton.indexOf(rigLeg.ankle());
        int toe = skeleton.indexOf(rigLeg.toe());
        Vector3f hipBefore = globals[hip].getTranslation(new Vector3f());
        Vector3f ankleBefore = globals[ankle].getTranslation(new Vector3f());
        float footLength = ankleBefore.distance(globals[toe].getTranslation(new Vector3f()));
        float length = hipBefore.distance(ankleBefore);
        LegIk.Chain chain = new LegIk.Chain(hip, ankle, toe, length);

        // Forward and a little lower, within reach.
        Vector3f target = new Vector3f(ankleBefore).add(0F, -0.1F * length, 0.3F * length);
        Vector3f reached = LegIk.solve(skeleton, globals, chain, target, new Quaternionf(), 0.7F, 1.15F);

        assertEquals(0F, reached.distance(target), 1e-6F);
        assertEquals(0F, globals[ankle].getTranslation(new Vector3f()).distance(target), 1e-6F);
        assertEquals(0F, globals[hip].getTranslation(new Vector3f()).distance(hipBefore), 1e-6F);
        assertEquals(footLength, globals[ankle].getTranslation(new Vector3f())
                .distance(globals[toe].getTranslation(new Vector3f())), 1e-6F, "the foot keeps its size");
    }

    @Test
    public void testDropToReach() {
        Vector3f hip = new Vector3f(0F, 1F, 0F);
        assertEquals(0F, LegIk.dropToReach(hip, new Vector3f(0F, 0.2F, 0F), 1F), 1e-6F);
        // Straight below, 0.5 too far.
        assertEquals(0.5F, LegIk.dropToReach(hip, new Vector3f(0F, -0.5F, 0F), 1F), 1e-6F);
        // Off to the side: lowered until |(0.6, -2 + d)| = 1, i.e. d = 2 - 0.8.
        assertEquals(1.2F, LegIk.dropToReach(hip, new Vector3f(0.6F, -1F, 0F), 1F), 1e-5F);
        // Too far to the side to reach at any height: down to the target's height.
        assertEquals(2F, LegIk.dropToReach(hip, new Vector3f(3F, -1F, 0F), 1F), 1e-6F);
    }
}
