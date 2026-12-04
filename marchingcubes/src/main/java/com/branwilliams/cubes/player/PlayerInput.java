package com.branwilliams.cubes.player;

/**
 * What the player wants to do this step, already turned into world terms (the controls are relative to the camera).
 */
public class PlayerInput {

    /** The direction to move in on the ground plane; its length (at most 1) is how fast, as a fraction. */
    public float moveX, moveZ;

    /** True while the jump button is held. A jump starts when it goes down; holding it while falling glides. */
    public boolean jump;

    public boolean sprint;

    public PlayerInput clear() {
        moveX = 0F;
        moveZ = 0F;
        jump = false;
        sprint = false;
        return this;
    }

    /**
     * Sets the movement from camera-relative controls.
     *
     * @param forward 1 for forward, -1 for back.
     * @param strafe 1 for right, -1 for left.
     * @param cameraYaw The camera's yaw in degrees ({@link com.branwilliams.bundi.engine.shader.Camera} convention:
     *                  0 faces +X, 90 faces +Z).
     * */
    public PlayerInput setMove(float forward, float strafe, float cameraYaw) {
        double yaw = Math.toRadians(cameraYaw);
        float frontX = (float) Math.cos(yaw), frontZ = (float) Math.sin(yaw);
        // Right is front x up.
        float rightX = -frontZ, rightZ = frontX;
        moveX = frontX * forward + rightX * strafe;
        moveZ = frontZ * forward + rightZ * strafe;
        float length = (float) Math.sqrt(moveX * moveX + moveZ * moveZ);
        if (length > 1F) {
            moveX /= length;
            moveZ /= length;
        }
        return this;
    }
}
