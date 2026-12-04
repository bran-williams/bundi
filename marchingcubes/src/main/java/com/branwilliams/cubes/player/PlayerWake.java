package com.branwilliams.cubes.player;

import com.branwilliams.cubes.water.WakeField;
import org.joml.Vector3f;

/**
 * Disturbs the water's {@link WakeField} as the player moves through it; the field turns the disturbances into
 * waves, so their shapes follow the player's movement.
 * <ul>
 *     <li>The body is a hull: an oval the size of the goose, pressed into the water as deep as the body is under it.
 *     Moving, it pushes water down ahead and lets it up behind, which leaves a V-shaped wake (a curved one through a
 *     turn), with a bow wave at its point. Wading presses only a little, so it leaves a fainter wake.</li>
 *     <li>Landing in the water splashes: a kick as hard as the landing is fast, which spreads as rings. Leaving the
 *     water lets the hull's hollow fill back in, which rings too.</li>
 *     <li>Swimming, the feet paddle behind the body, left and right in turn, faster as it swims faster.</li>
 *     <li>Foam: at the bow when moving fast (and where the wake's crests break, which the field does itself), at a
 *     splash as much as the landing was hard, behind feet paddling hard, and where the body leaves the water.</li>
 * </ul>
 */
public class PlayerWake {

    /** The hull: about the goose's body, which is 0.85 long and 0.47 wide. */
    static final float HULL_HALF_LENGTH = 0.42F;

    static final float HULL_HALF_WIDTH = 0.24F;

    /** How deep the hull presses when the body floats, in the field's visual units. */
    static final float HULL_DEPTH = 0.14F;

    /** Entering the water slower than this, in world units per second, is wading in rather than landing. */
    static final float SPLASH_MIN_SPEED = 1F;

    static final float SPLASH_RADIUS = 0.45F;

    /** How hard a splash kicks the surface, per unit of landing speed. */
    static final float SPLASH_PER_SPEED = 0.4F;

    static final float SPLASH_MAX = 3.5F;

    static final float PADDLE_RADIUS = 0.18F;

    static final float PADDLE_STRENGTH = 0.6F;

    /** Where the feet paddle: this far behind the body's middle, and this far either side of it. */
    static final float PADDLE_BEHIND = 0.12F;

    static final float PADDLE_APART = 0.09F;

    /** Moving through the water faster than this, in world units per second, foams at the bow. */
    static final float BOW_FOAM_SPEED = 1.2F;

    /** Bow foam per second, per unit of speed beyond {@link #BOW_FOAM_SPEED}. */
    static final float BOW_FOAM_RATE = 1.5F;

    static final float BOW_FOAM_RADIUS = 0.2F;

    /** Splash foam per unit of landing speed, at most 1. */
    static final float SPLASH_FOAM_PER_SPEED = 0.12F;

    static final float SPLASH_FOAM_RADIUS = 0.6F;

    static final float EXIT_FOAM = 0.5F;

    private boolean hullStamped;

    private float hullX, hullZ, hullDirectionX, hullDirectionZ, hullDepth;

    /** The surface the hull was stamped on: if the field moves to other water, the old hull is gone. */
    private float hullSurface = Float.NaN;

    private boolean wasInWater;

    private float previousVerticalSpeed;

    private float untilStroke;

    private boolean leftFoot;

    /**
     * Disturbs the field for one step of the body, then steps the field.
     * */
    public void step(PlayerBody body, WakeField field, float deltaTime) {
        if (body.isWaitingForTerrain()) {
            field.step(deltaTime);
            return;
        }
        Vector3f position = body.getPosition();
        Vector3f velocity = body.getVelocity();
        float surface = body.getWaterSurface();
        float submersion = body.getSubmersion();
        boolean inWater = submersion > 0F && !Float.isNaN(surface);
        field.follow(position.x, position.z, inWater ? surface : Float.NaN);
        if (hullStamped && field.getSurface() != hullSurface) {
            hullStamped = false;
        }

        double yaw = Math.toRadians(body.getYaw());
        float directionX = (float) Math.sin(yaw), directionZ = (float) Math.cos(yaw);
        PlayerBody.Settings settings = body.getSettings();
        float depth = inWater ? HULL_DEPTH * Math.min(1.5F, submersion / settings.floatSubmersion) : 0F;

        // Replace last step's hollow with this step's: only the difference makes waves.
        if (hullStamped) {
            field.addDisplacement(hullX, hullZ, hullDirectionX, hullDirectionZ, HULL_HALF_LENGTH, HULL_HALF_WIDTH,
                    hullDepth);
            hullStamped = false;
        }
        if (depth > 0F) {
            field.addDisplacement(position.x, position.z, directionX, directionZ, HULL_HALF_LENGTH, HULL_HALF_WIDTH,
                    -depth);
            hullStamped = true;
            hullX = position.x;
            hullZ = position.z;
            hullDirectionX = directionX;
            hullDirectionZ = directionZ;
            hullDepth = depth;
            hullSurface = field.getSurface();
        }

        if (inWater && !wasInWater) {
            // The water slows the body as it enters, so the landing speed is the faster of the last two steps'.
            float impact = Math.max(-previousVerticalSpeed, -velocity.y);
            if (impact >= SPLASH_MIN_SPEED) {
                field.addImpulse(position.x, position.z, SPLASH_RADIUS,
                        -Math.min(SPLASH_MAX, impact * SPLASH_PER_SPEED));
                field.addFoam(position.x, position.z, SPLASH_FOAM_RADIUS,
                        Math.min(1F, impact * SPLASH_FOAM_PER_SPEED));
            }
        } else if (!inWater && wasInWater) {
            field.addFoam(position.x, position.z, HULL_HALF_LENGTH, EXIT_FOAM);
        }

        float speed = (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        if (inWater && speed > BOW_FOAM_SPEED) {
            // Where the bow parts the water.
            field.addFoam(position.x + directionX * HULL_HALF_LENGTH * 0.8F,
                    position.z + directionZ * HULL_HALF_LENGTH * 0.8F, BOW_FOAM_RADIUS,
                    (speed - BOW_FOAM_SPEED) * BOW_FOAM_RATE * deltaTime * Math.min(1F, depth / HULL_DEPTH));
        }

        if (inWater && submersion >= settings.swimSubmersion) {
            paddle(field, position, velocity, directionX, directionZ, settings, deltaTime);
        } else {
            untilStroke = 0F;
        }

        wasInWater = inWater;
        previousVerticalSpeed = velocity.y;
        field.step(deltaTime);
    }

    /**
     * Kicks the water behind the body, one foot then the other.
     * */
    private void paddle(WakeField field, Vector3f position, Vector3f velocity, float directionX, float directionZ,
                        PlayerBody.Settings settings, float deltaTime) {
        float speed = (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        float effort = Math.min(1F, speed / settings.swimSprintSpeed);
        untilStroke -= deltaTime;
        if (untilStroke > 0F) {
            return;
        }
        // Strokes per second, both feet: from a lazy paddle afloat to a sprint.
        untilStroke += 1F / (1.2F + 3F * effort);
        untilStroke = Math.max(untilStroke, 0F);
        float side = leftFoot ? 1F : -1F;
        leftFoot = !leftFoot;
        // Right is (z, -x) for a heading of (x, z) on the ground plane.
        float footX = position.x - directionX * PADDLE_BEHIND + directionZ * PADDLE_APART * side;
        float footZ = position.z - directionZ * PADDLE_BEHIND - directionX * PADDLE_APART * side;
        field.addImpulse(footX, footZ, PADDLE_RADIUS, -PADDLE_STRENGTH * (0.5F + effort));
        if (effort > 0.7F) {
            // Sprinting, the feet churn the water white.
            field.addFoam(footX, footZ, PADDLE_RADIUS, (effort - 0.7F) * 0.8F);
        }
    }
}
