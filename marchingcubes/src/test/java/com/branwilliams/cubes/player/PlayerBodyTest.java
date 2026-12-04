package com.branwilliams.cubes.player;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class PlayerBodyTest {

    private static final float STEP = Player.STEP;

    /** Solid below y = 3.4. */
    private static final IsoSampler GROUND = (x, y, z) -> 3.4F - y;

    /** The ground, and a wall where x > 12. */
    private static final IsoSampler GROUND_AND_WALL = (x, y, z) -> Math.max(3.4F - y, x - 12F);

    private static IsoSampler slope(float degrees) {
        float rise = (float) Math.tan(Math.toRadians(degrees));
        return (x, y, z) -> 3.2F + x * rise - y;
    }

    private static void run(PlayerBody body, CollisionWorld world, PlayerInput input, float seconds) {
        int steps = Math.round(seconds / STEP);
        for (int i = 0; i < steps; i++) {
            body.step(world, input, STEP);
        }
    }

    private static PlayerBody bodyAt(float x, float y, float z) {
        PlayerBody body = new PlayerBody();
        body.setPosition(x, y, z);
        return body;
    }

    @Test
    public void testFallsAndRestsOnTheGround() {
        PlayerBody body = bodyAt(8.3F, 8F, 8.6F);
        run(body, new FieldCollisionWorld(GROUND), new PlayerInput(), 3F);

        assertTrue(body.isGrounded());
        assertEquals(3.4F + body.getRadius(), body.getPosition().y, 0.02F);
        assertEquals(0F, body.getVelocity().y, 1e-6F);
        assertEquals(PlayerBody.MovementState.STANDING, body.getState());
        // It landed straight down.
        assertEquals(8.3F, body.getPosition().x, 1e-3F);
        assertEquals(8.6F, body.getPosition().z, 1e-3F);
    }

    @Test
    public void testWalksAlongFlatGroundWithoutBouncing() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 3.75F, 8.6F);
        run(body, world, new PlayerInput(), 0.5F);
        float restingY = body.getPosition().y;

        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        float startX = body.getPosition().x;
        for (int i = 0; i < 120; i++) {
            body.step(world, input, STEP);
            assertTrue(body.isGrounded(), "grounded at step " + i);
            assertEquals(restingY, body.getPosition().y, 0.01F, "height at step " + i);
        }
        // Two seconds at walking speed, less the moment it takes to get up to speed.
        float walked = body.getPosition().x - startX;
        float walkSpeed = body.getSettings().walkSpeed;
        assertEquals(walkSpeed * 2F, walked, walkSpeed * 0.1F);
        assertEquals(PlayerBody.MovementState.WALKING, body.getState());
        // It turned to face +X.
        assertEquals(90F, body.getYaw(), 1F);
    }

    @Test
    public void testRunsFasterThanItWalks() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.moveZ = 1F;
        input.sprint = true;
        run(body, world, input, 1F);

        assertEquals(body.getSettings().runSpeed, body.getVelocity().z, 1e-3F);
        assertEquals(PlayerBody.MovementState.RUNNING, body.getState());
    }

    /*
     * Marching cubes bevels the corner between the ground and the wall across a cell, a ramp that (with gradient
     * normals) steepens from flat to vertical. The body walks up it until it is too steep, and stops there.
     */

    @Test
    public void testIsStoppedByAWall() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND_AND_WALL);
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        input.sprint = true;
        run(body, world, input, 2F);
        float stoppedX = body.getPosition().x;
        float stoppedY = body.getPosition().y;
        for (int i = 0; i < 120; i++) {
            body.step(world, input, STEP);
            assertTrue(body.isGrounded(), "grounded at step " + i);
            assertTrue(body.getPosition().x <= 12F - body.getRadius() + 0.01F, "into the wall at step " + i);
        }
        // At rest: no creeping up the bevel, no jitter.
        assertEquals(stoppedX, body.getPosition().x, 0.005F);
        assertEquals(stoppedY, body.getPosition().y, 0.005F);
        assertTrue(stoppedX > 11F, "stopped short of the wall at x " + stoppedX);
        assertTrue(stoppedY < 3.4F + body.getRadius() + 0.5F, "climbed to y " + stoppedY);
    }

    @Test
    public void testSlidesAlongAWallItWalksIntoDiagonally() {
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.moveX = (float) Math.sqrt(0.5);
        input.moveZ = (float) Math.sqrt(0.5);
        run(body, new FieldCollisionWorld(GROUND_AND_WALL), input, 3F);

        assertTrue(body.getPosition().x <= 12F - body.getRadius() + 0.01F, "x " + body.getPosition().x);
        assertTrue(body.getPosition().z > 8.6F + 3F, "slid along the wall to z " + body.getPosition().z);
        assertTrue(body.isGrounded());
    }

    @Test
    public void testWalksUpAndDownAGentleSlopeStayingOnIt() {
        FieldCollisionWorld world = new FieldCollisionWorld(slope(25F));
        PlayerBody body = bodyAt(2.3F, 6F, 4.5F);
        run(body, world, new PlayerInput(), 1F);
        assertTrue(body.isGrounded());
        // Resting on a walkable slope, it doesn't creep down it.
        float restX = body.getPosition().x;
        run(body, world, new PlayerInput(), 2F);
        assertEquals(restX, body.getPosition().x, 1e-3F);

        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        float startY = body.getPosition().y;
        run(body, world, input, 1.5F);
        assertTrue(body.isGrounded());
        assertTrue(body.getPosition().y > startY + 1F, "climbed from " + startY + " to " + body.getPosition().y);

        // Down the slope, snapped to it every step rather than launching off.
        input.moveX = -1F;
        input.sprint = true;
        for (int i = 0; i < 60; i++) {
            body.step(world, input, STEP);
            assertTrue(body.isGrounded(), "grounded going down at step " + i);
        }
    }

    @Test
    public void testCannotClimbASteepSlope() {
        FieldCollisionWorld world = new FieldCollisionWorld((x, y, z) ->
                Math.max(3.4F - y, (x - 10F) * (float) Math.tan(Math.toRadians(70)) + 3.4F - y));
        PlayerBody body = bodyAt(8F, 3.71F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        run(body, world, input, 3F);

        assertTrue(body.getPosition().y < 3.4F + 1F, "climbed to " + body.getPosition().y);
        assertTrue(body.getPosition().x < 10.5F, "went to x " + body.getPosition().x);
    }

    @Test
    public void testJumpsAndLandsAgain() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        run(body, world, new PlayerInput(), 0.5F);
        float restingY = body.getPosition().y;

        PlayerInput input = new PlayerInput();
        input.jump = true;
        body.step(world, input, STEP);
        assertFalse(body.isGrounded());
        input.jump = false;
        float apex = body.getPosition().y;
        for (int i = 0; i < 120; i++) {
            body.step(world, input, STEP);
            apex = Math.max(apex, body.getPosition().y);
        }
        PlayerBody.Settings settings = body.getSettings();
        float expectedHeight = settings.jumpSpeed * settings.jumpSpeed / (2F * settings.gravity);
        assertEquals(expectedHeight, apex - restingY, 0.1F);
        assertTrue(body.isGrounded());
        assertEquals(restingY, body.getPosition().y, 0.02F);
    }

    @Test
    public void testHoldingJumpDoesNotJumpAgain() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        run(body, world, new PlayerInput(), 0.5F);
        PlayerInput input = new PlayerInput();
        input.jump = true;
        run(body, world, input, 3F);

        assertTrue(body.isGrounded(), "landed and stayed down while jump is held");
    }

    @Test
    public void testGlidesWhileHoldingJump() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 50F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.jump = true;
        run(body, world, input, 1F);

        assertEquals(-body.getSettings().glideFallSpeed, body.getVelocity().y, 1e-3F);
    }

    @Test
    public void testFloatsInDeepWater() {
        FieldCollisionWorld world = new FieldCollisionWorld((x, y, z) -> 2F - y).withWaterSurface(6.5F);
        PlayerBody body = bodyAt(8.3F, 9F, 8.6F);
        run(body, world, new PlayerInput(), 8F);

        assertEquals(6.5F, body.getWaterSurface(), 1e-4F);
        assertEquals(body.getSettings().floatSubmersion, body.getSubmersion(), 0.05F);
        assertEquals(0F, body.getVelocity().y, 0.05F);
        assertFalse(body.isGrounded());
        assertEquals(PlayerBody.MovementState.SWIMMING, body.getState());

        // Swims at swimming speed, faster with the run button.
        PlayerInput input = new PlayerInput();
        input.moveZ = 1F;
        run(body, world, input, 2F);
        assertEquals(body.getSettings().swimSpeed, body.getVelocity().z, 1e-3F);
        input.sprint = true;
        run(body, world, input, 2F);
        assertEquals(body.getSettings().swimSprintSpeed, body.getVelocity().z, 1e-3F);
    }

    @Test
    public void testCountsJumps() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        PlayerBody body = bodyAt(8.3F, 3.71F, 8.6F);
        run(body, world, new PlayerInput(), 0.5F);
        assertEquals(0, body.getJumpCount());
        PlayerInput input = new PlayerInput();
        input.jump = true;
        // Held down through the whole jump and landing: one jump.
        run(body, world, input, 2F);
        assertEquals(1, body.getJumpCount());
        input.jump = false;
        body.step(world, input, STEP);
        input.jump = true;
        body.step(world, input, STEP);
        assertEquals(2, body.getJumpCount());
    }

    @Test
    public void testWadesInShallowWater() {
        // Ankle deep: the feet are at 3.4.
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND).withWaterSurface(3.55F);
        PlayerBody body = bodyAt(8.3F, 5F, 8.6F);
        run(body, world, new PlayerInput(), 2F);

        assertTrue(body.isGrounded());
        assertTrue(body.getSubmersion() > 0F && body.getSubmersion() < body.getSettings().swimSubmersion);
        assertEquals(PlayerBody.MovementState.STANDING, body.getState());
    }

    @Test
    public void testWaitsWhereTheTerrainHasNotLoaded() {
        FieldCollisionWorld world = new FieldCollisionWorld(GROUND);
        world.hasTerrain = false;
        PlayerBody body = bodyAt(8.3F, 20F, 8.6F);
        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        run(body, world, input, 1F);

        assertTrue(body.isWaitingForTerrain());
        assertEquals(20F, body.getPosition().y);
        assertEquals(8.3F, body.getPosition().x);

        world.hasTerrain = true;
        run(body, world, new PlayerInput(), 3F);
        assertFalse(body.isWaitingForTerrain());
        assertTrue(body.isGrounded());
    }

    @Test
    public void testMovesUpOutOfTerrain() {
        PlayerBody body = bodyAt(8.3F, 1F, 8.6F);
        run(body, new FieldCollisionWorld(GROUND), new PlayerInput(), 1F);

        assertTrue(body.isGrounded());
        assertEquals(3.4F + body.getRadius(), body.getPosition().y, 0.02F);
    }

    @Test
    public void testIsPlacedOnTheSurfaceWhenAsked() {
        PlayerBody body = bodyAt(8.3F, 40F, 8.6F);
        body.requestPlacement();
        body.step(new FieldCollisionWorld(GROUND), new PlayerInput(), STEP);

        assertFalse(body.needsPlacement());
        assertEquals(3.4F + body.getRadius(), body.getPosition().y, 0.02F);
    }

    @Test
    public void testIsPutBackAfterFallingOutOfTheWorld() {
        // No ground at all: it falls out of the bottom of the world.
        FieldCollisionWorld empty = new FieldCollisionWorld((x, y, z) -> -1F);
        PlayerBody body = bodyAt(8.3F, 5F, 8.6F);
        run(body, empty, new PlayerInput(), 3F);
        assertTrue(body.needsPlacement());

        // Once there is ground below, it is put on it.
        body.step(new FieldCollisionWorld(GROUND), new PlayerInput(), STEP);
        assertEquals(3.4F + body.getRadius(), body.getPosition().y, 0.02F);
    }

    @Test
    public void testInterpolatesBetweenSteps() {
        PlayerBody body = bodyAt(0F, 10F, 0F);
        PlayerInput input = new PlayerInput();
        input.moveX = 1F;
        run(body, new FieldCollisionWorld(GROUND), input, 0.5F);
        float x = body.getPosition().x;
        float halfway = body.getInterpolatedPosition(0.5F, new org.joml.Vector3f()).x;
        float previous = body.getInterpolatedPosition(0F, new org.joml.Vector3f()).x;

        assertTrue(previous < halfway && halfway < x);
    }

    @Test
    public void testCameraRelativeMovement() {
        PlayerInput input = new PlayerInput();
        // Camera yaw 90 faces +Z: forward is +Z and right is -X.
        input.setMove(1F, 0F, 90F);
        assertEquals(0F, input.moveX, 1e-6F);
        assertEquals(1F, input.moveZ, 1e-6F);
        input.setMove(0F, 1F, 90F);
        assertEquals(-1F, input.moveX, 1e-6F);
        assertEquals(0F, input.moveZ, 1e-6F);
        // Diagonals are no faster.
        input.setMove(1F, 1F, 0F);
        assertEquals(1F, Math.hypot(input.moveX, input.moveZ), 1e-6F);
        // The body faces where the camera does.
        assertEquals(0F, Player.bodyYaw(90F), 1e-6F);
        assertEquals(90F, Player.bodyYaw(0F), 1e-6F);
    }
}
