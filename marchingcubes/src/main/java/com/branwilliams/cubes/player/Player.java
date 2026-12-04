package com.branwilliams.cubes.player;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.cubes.water.WakeField;
import org.joml.Vector3f;

/**
 * The player: a {@link PlayerBody} driven by {@link PlayerInput}, drawn by a {@link PlayerAvatar} and watched by a
 * {@link FollowCamera}.
 * <br/><br/>
 * The body steps at a fixed rate whatever the frame rate, so its physics behave the same everywhere; the avatar and
 * camera are placed between the last two steps so motion stays smooth.
 */
public class Player {

    /** The body steps this often, in seconds. */
    public static final float STEP = 1F / 60F;

    /** After a long frame (e.g. a hitch while loading) the body skips ahead rather than taking many steps at once. */
    private static final int MAX_STEPS_PER_FRAME = 5;

    /** The camera looks at this point above the body's center: the goose's neck. */
    private static final float CAMERA_TARGET_HEIGHT = 0.45F;

    private final PlayerBody body;

    private final PlayerInput input = new PlayerInput();

    private final FollowCamera followCamera;

    /** Null if the model could not be loaded: the player still plays, unseen. */
    private final PlayerAvatar avatar;

    /** Poses the avatar; null without one. */
    private final AvatarAnimator animator;

    private final PlayerWake wake = new PlayerWake();

    /** The water's waves around the player, which it disturbs; null for none. */
    private WakeField wakeField;

    private float accumulator;

    private float alpha;

    private final Vector3f renderPosition = new Vector3f();

    private final Vector3f feet = new Vector3f();

    private final Vector3f cameraTarget = new Vector3f();

    public Player(PlayerBody body, Camera camera, PlayerAvatar avatar) {
        this.body = body;
        this.followCamera = new FollowCamera(camera);
        this.avatar = avatar;
        this.animator = avatar == null ? null : new AvatarAnimator(avatar.getModel());
    }

    /**
     * Steps the body for the time that passed (when simulating), and places and poses the avatar.
     *
     * @param simulate False to hold the body still, e.g. while paused.
     * */
    public void update(CollisionWorld world, float deltaTime, boolean simulate) {
        if (simulate) {
            accumulator += deltaTime;
            int steps = 0;
            while (accumulator >= STEP && steps < MAX_STEPS_PER_FRAME) {
                body.step(world, input, STEP);
                if (wakeField != null) {
                    wake.step(body, wakeField, STEP);
                }
                accumulator -= STEP;
                steps++;
            }
            if (steps == MAX_STEPS_PER_FRAME) {
                accumulator = Math.min(accumulator, STEP);
            }
        }
        alpha = Math.min(1F, accumulator / STEP);
        body.getInterpolatedPosition(alpha, renderPosition);
        if (avatar != null) {
            feet.set(renderPosition.x, renderPosition.y - body.getRadius(), renderPosition.z);
            float yaw = body.getInterpolatedYaw(alpha);
            avatar.setPose(feet, yaw);
            animator.update(body, feet, yaw, world, simulate ? deltaTime : 0F);
            avatar.applySkin(animator.getSkinMatrices());
        }
    }

    /**
     * Moves the follow camera behind the player.
     * */
    public void updateCamera(CollisionWorld world, float deltaTime) {
        cameraTarget.set(renderPosition).add(0F, CAMERA_TARGET_HEIGHT, 0F);
        followCamera.update(cameraTarget, world, deltaTime);
    }

    /**
     * Puts the player somewhere and faces it (and the camera behind it) one way.
     *
     * @param cameraYaw In the {@link Camera} convention.
     * */
    public void place(Vector3f position, float cameraYaw, float cameraPitch) {
        body.setPosition(position.x, position.y, position.z);
        body.setYaw(bodyYaw(cameraYaw));
        followCamera.setAngles(cameraYaw, cameraPitch);
        accumulator = 0F;
        renderPosition.set(position);
    }

    /**
     * @return The body's yaw (0 faces +Z, 90 faces +X) that faces the way a camera with this yaw (0 faces +X, 90 faces
     * +Z) does.
     * */
    public static float bodyYaw(float cameraYaw) {
        return 90F - cameraYaw;
    }

    /**
     * Lets the player make waves (a wake, splashes) in a field the water shows.
     * */
    public void setWakeField(WakeField wakeField) {
        this.wakeField = wakeField;
    }

    public PlayerBody getBody() {
        return body;
    }

    public PlayerInput getInput() {
        return input;
    }

    public FollowCamera getFollowCamera() {
        return followCamera;
    }

    public PlayerAvatar getAvatar() {
        return avatar;
    }

    /**
     * @return The avatar's animator, or null without an avatar.
     * */
    public AvatarAnimator getAnimator() {
        return animator;
    }

    /**
     * @return Where the body is drawn this frame: its center, between the last two steps.
     * */
    public Vector3f getRenderPosition() {
        return renderPosition;
    }
}
