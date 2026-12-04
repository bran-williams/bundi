package com.branwilliams.cubes.player;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.cubes.math.RaycastResult;
import org.joml.Vector3f;

/**
 * A third person camera orbiting a target (the player): the mouse turns it around the target, the wheel zooms, and it
 * moves in front of terrain that would hide the target.
 * <br/><br/>
 * Its yaw and pitch use the {@link Camera} convention (yaw 0 faces +X, 90 faces +Z; positive pitch looks up), and
 * are the camera's own angles: the camera sits behind the target along them, looking at it.
 */
public class FollowCamera {

    public static final float MIN_DISTANCE = 1.5F;

    public static final float MAX_DISTANCE = 12F;

    private static final float MIN_PITCH = -80F;

    private static final float MAX_PITCH = 50F;

    /** How far the camera stays in front of terrain between it and the target. */
    private static final float WALL_MARGIN = 0.25F;

    /** The closest the camera gets to the target when terrain is in the way. */
    private static final float MIN_OBSTRUCTED_DISTANCE = 0.4F;

    /** How fast the camera moves back out once terrain no longer blocks it, in units per second. */
    private static final float RETURN_SPEED = 6F;

    private final Camera camera;

    private float yaw;

    private float pitch = -20F;

    /** The distance asked for. */
    private float distance = 4F;

    /** The distance the camera is at: less than asked for while terrain is in the way. */
    private float currentDistance = distance;

    private final Vector3f front = new Vector3f();

    private final Vector3f back = new Vector3f();

    public FollowCamera(Camera camera) {
        this.camera = camera;
    }

    /**
     * Turns the camera around the target.
     * */
    public void rotate(float dYaw, float dPitch) {
        yaw = (yaw + dYaw) % 360F;
        if (yaw < 0F) {
            yaw += 360F;
        }
        pitch = Math.max(MIN_PITCH, Math.min(MAX_PITCH, pitch + dPitch));
    }

    public void zoom(float amount) {
        distance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance + amount));
    }

    /**
     * Moves the camera behind the target, in front of any terrain between them.
     *
     * @param world The terrain, or null to ignore it.
     * */
    public void update(Vector3f target, CollisionWorld world, float deltaTime) {
        double yawRadians = Math.toRadians(yaw), pitchRadians = Math.toRadians(pitch);
        front.set((float) (Math.cos(yawRadians) * Math.cos(pitchRadians)), (float) Math.sin(pitchRadians),
                (float) (Math.sin(yawRadians) * Math.cos(pitchRadians)));
        back.set(front).negate();

        float allowed = distance;
        if (world != null) {
            RaycastResult hit = world.raycast(target, back, distance + WALL_MARGIN);
            if (hit != null) {
                allowed = Math.max(MIN_OBSTRUCTED_DISTANCE, hit.distance - WALL_MARGIN);
            }
        }
        // Snap in so terrain never hides the target; ease back out.
        currentDistance = allowed < currentDistance ? allowed
                : Math.min(allowed, currentDistance + RETURN_SPEED * deltaTime);

        camera.setPosition(target.x + back.x * currentDistance, target.y + back.y * currentDistance,
                target.z + back.z * currentDistance);
        camera.lookAt(target);
    }

    /**
     * Points the camera the way another one faces, e.g. when returning from the debug camera.
     * */
    public void setAngles(float yaw, float pitch) {
        this.yaw = 0F;
        this.pitch = 0F;
        rotate(yaw, pitch);
    }

    public Camera getCamera() {
        return camera;
    }

    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }

    public float getDistance() {
        return distance;
    }
}
