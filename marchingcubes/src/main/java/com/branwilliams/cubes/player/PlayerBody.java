package com.branwilliams.cubes.player;

import com.branwilliams.cubes.math.RaycastResult;
import org.joml.Vector3f;

/**
 * The player's body: a sphere moved kinematically through the marching cubes terrain, walking, jumping, gliding
 * and floating in water.
 * <ul>
 *     <li>Collision is against the surface exactly as it is rendered: rays from the sphere's center (in 26 directions
 *     and down the density gradient) find the surface around it, and the sphere is pushed out of the deepest contact
 *     until it is clear. Movement is split into steps shorter than half the radius so it can't tunnel.</li>
 *     <li>On walkable ground (no steeper than {@link Settings#maxGroundAngle}) the body sticks to the ground, and is
 *     snapped down slopes and small steps instead of launching off them. Steeper ground is a wall that it slides down.</li>
 *     <li>Water pushes up in proportion to how much of the body is under it, so the body floats with
 *     {@link Settings#floatSubmersion} of itself submerged, and bobs as the water drags on it.</li>
 *     <li>Where the terrain hasn't loaded yet the world reads as empty, so the body waits instead of falling.</li>
 * </ul>
 * {@link #getPosition()} is the sphere's center; the feet are {@link Settings#radius} below it.
 */
public class PlayerBody {

    /**
     * What the body is doing, for animation.
     */
    public enum MovementState {
        STANDING,
        WALKING,
        RUNNING,
        AIRBORNE,
        SWIMMING
    }

    /**
     * Tuning, in world units and seconds.
     */
    public static final class Settings {
        public float radius = 0.3F;
        public float walkSpeed = 2.5F;
        public float runSpeed = 5F;
        public float swimSpeed = 1.8F;
        /** Swimming with the run button held. */
        public float swimSprintSpeed = 3F;
        public float groundAcceleration = 30F;
        public float airAcceleration = 6F;
        public float waterAcceleration = 5F;
        public float gravity = 18F;
        public float maxFallSpeed = 30F;
        public float jumpSpeed = 6F;
        /** Holding jump while falling flaps the wings: the body falls no faster than this. */
        public float glideFallSpeed = 2.5F;
        /** Ground steeper than this, in degrees, is a wall. */
        public float maxGroundAngle = 50F;
        /** How far the body is pulled down to stay on the ground when it walks down slopes and off small steps. */
        public float groundSnap = 0.35F;
        /** The fraction of the body under water when it floats. */
        public float floatSubmersion = 0.45F;
        /** How quickly water slows vertical motion, per second. */
        public float waterDrag = 3F;
        /** The fraction of the body under water at which it swims rather than wades. */
        public float swimSubmersion = 0.3F;
        /** How fast the body turns to face where it is going, in degrees per second. */
        public float turnSpeed = 720F;
    }

    /** How far contacts are pushed apart beyond touching. */
    private static final float SKIN = 0.001F;

    /** A gap to the ground at most this wide still counts as standing on it. */
    private static final float GROUND_EPSILON = 0.04F;

    private static final int MAX_ITERATIONS = 4;

    private static final int MAX_SUBSTEPS = 16;

    /** Below this height the body has fallen out of the world, and is put back on the surface. */
    private static final float OUT_OF_WORLD_Y = -16F;

    private static final Vector3f DOWN = new Vector3f(0F, -1F, 0F);

    /** The directions probed for contacts: toward the 26 neighbors of a grid cell. */
    private static final Vector3f[] PROBES = createProbes();

    private final Settings settings;

    private final float minGroundNormalY;

    private final Vector3f position = new Vector3f();

    private final Vector3f previousPosition = new Vector3f();

    private final Vector3f velocity = new Vector3f();

    private final Vector3f groundNormal = new Vector3f(0F, 1F, 0F);

    /** The direction the body faces in degrees: 0 faces +Z, 90 faces +X. */
    private float yaw;

    private float previousYaw;

    private boolean grounded;

    /** Set by contact resolution when a contact is walkable ground. */
    private boolean groundContact;

    /** True while the body moves standing on the ground this step: steep contacts are then walls. */
    private boolean standingStep;

    private boolean jumpHeld;

    /** How many jumps the body has made, so watchers (e.g. animation) can notice a new one. */
    private int jumpCount;

    private float submersion;

    private float waterSurface = Float.NaN;

    private boolean waitingForTerrain = true;

    /** True until the body has been put on the surface, e.g. in a new world. */
    private boolean needsPlacement;

    private MovementState state = MovementState.STANDING;

    // Scratch vectors, so a step allocates little.
    private final Vector3f probe = new Vector3f();

    private final Vector3f contactNormal = new Vector3f();

    private final Vector3f stepStart = new Vector3f();

    public PlayerBody() {
        this(new Settings());
    }

    public PlayerBody(Settings settings) {
        this.settings = settings;
        this.minGroundNormalY = (float) Math.cos(Math.toRadians(settings.maxGroundAngle));
    }

    /**
     * Advances the body by one step.
     * */
    public void step(CollisionWorld world, PlayerInput input, float deltaTime) {
        previousPosition.set(position);
        previousYaw = yaw;
        if (!world.hasTerrain(position.x, position.z)) {
            waitingForTerrain = true;
            velocity.zero();
            return;
        }
        waitingForTerrain = false;
        if (position.y < OUT_OF_WORLD_Y) {
            needsPlacement = true;
        }
        if (needsPlacement) {
            if (placeOnSurface(world)) {
                previousPosition.set(position);
            }
            return;
        }
        if (isInsideSolid(world, position)) {
            unstick(world);
        }

        sampleWater(world);
        boolean jumpPressed = input.jump && !jumpHeld;
        jumpHeld = input.jump;
        boolean swimming = submersion >= settings.swimSubmersion;

        float speed = swimming ? (input.sprint ? settings.swimSprintSpeed : settings.swimSpeed)
                : input.sprint ? settings.runSpeed : settings.walkSpeed;
        float acceleration = swimming ? settings.waterAcceleration
                : grounded ? settings.groundAcceleration : settings.airAcceleration;
        accelerateHorizontally(input.moveX * speed, input.moveZ * speed, acceleration * deltaTime);
        turn(input.moveX, input.moveZ, deltaTime);

        // Standing on the ground, in water too shallow to float in.
        boolean standing = grounded && submersion < settings.floatSubmersion;
        boolean jumped = false;
        if (jumpPressed && (grounded || (submersion > 0.05F && submersion < 0.95F))) {
            velocity.y = settings.jumpSpeed;
            grounded = false;
            jumped = true;
            jumpCount++;
        } else if (standing) {
            // Ground snapping keeps the body on the ground; gravity would only make it creep down slopes.
            velocity.y = 0F;
        } else {
            float buoyancy = settings.gravity / settings.floatSubmersion * submersion;
            velocity.y += (buoyancy - settings.gravity) * deltaTime;
            if (submersion > 0F) {
                velocity.y *= (float) Math.exp(-settings.waterDrag * deltaTime);
            } else if (input.jump && velocity.y < -settings.glideFallSpeed) {
                velocity.y = Math.min(-settings.glideFallSpeed, velocity.y + 2F * settings.gravity * deltaTime);
            }
            velocity.y = Math.max(velocity.y, -settings.maxFallSpeed);
        }
        standingStep = standing && !jumped;

        boolean wasGrounded = grounded;
        groundContact = false;
        move(world, deltaTime);
        grounded = groundContact;
        // Walking up a slope leaves some upward velocity; it must not launch the body off the top.
        if (!jumped && (wasGrounded || velocity.y <= 0.01F)) {
            boolean snap = wasGrounded && submersion < settings.floatSubmersion;
            findGround(world, snap);
        }
        if (grounded && velocity.y < 0F) {
            velocity.y = 0F;
        }
        updateState();
    }

    /**
     * Moves by the velocity in steps shorter than half the radius, resolving contacts after each.
     * */
    private void move(CollisionWorld world, float deltaTime) {
        float distance = velocity.length() * deltaTime;
        int steps = Math.max(1, Math.min(MAX_SUBSTEPS, (int) Math.ceil(distance / (settings.radius * 0.5F))));
        float stepTime = deltaTime / steps;
        for (int i = 0; i < steps; i++) {
            stepStart.set(position);
            position.fma(stepTime, velocity);
            resolveContacts(world);
            if (isInsideSolid(world, position)) {
                // Pushed through a thin feature: stay where the step started.
                position.set(stepStart);
                velocity.zero();
                return;
            }
        }
    }

    /**
     * Pushes the body out of the deepest contact until it is clear (or out of iterations), removing the velocity into
     * each contact.
     * */
    private void resolveContacts(CollisionWorld world) {
        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            float penetration = findDeepestContact(world, contactNormal);
            if (penetration <= 0F) {
                return;
            }
            if (standingStep && contactNormal.y > 0F && contactNormal.y < minGroundNormalY) {
                // Too steep to walk on. Standing, gravity isn't pulling the body down it, so pushing out along
                // the normal would let walking climb it: push out sideways only, as from a vertical wall.
                float horizontal = (float) Math.sqrt(1F - contactNormal.y * contactNormal.y);
                penetration /= horizontal;
                contactNormal.y = 0F;
                contactNormal.normalize();
            }
            position.fma(penetration + SKIN, contactNormal);
            float into = velocity.dot(contactNormal);
            if (into < 0F) {
                velocity.fma(-into, contactNormal);
            }
            if (contactNormal.y >= minGroundNormalY) {
                groundContact = true;
                groundNormal.set(contactNormal);
            }
        }
    }

    /**
     * Probes for the surface within the radius.
     *
     * @param normal Receives the surface normal of the deepest contact.
     * @return How deep the deepest contact is, or 0 if nothing touches the body.
     * */
    private float findDeepestContact(CollisionWorld world, Vector3f normal) {
        if (!nearSurface(world, position)) {
            return 0F;
        }
        float radius = settings.radius;
        float deepest = 0F;
        for (int i = 0; i <= PROBES.length; i++) {
            if (i < PROBES.length) {
                probe.set(PROBES[i]);
            } else if (!densityGradient(world, position, probe)) {
                continue;
            }
            RaycastResult hit = world.raycast(position, probe, radius);
            if (hit == null) {
                continue;
            }
            // The distance from the center to the surface's tangent plane: exact for a flat surface whichever
            // direction found it.
            float facing = -probe.dot(hit.normal);
            if (facing <= 0F) {
                continue;
            }
            float penetration = radius - hit.distance * facing;
            if (penetration > deepest) {
                deepest = penetration;
                normal.set(hit.normal);
            }
        }
        return deepest;
    }

    /**
     * Looks for walkable ground just below the body, and (when snapping) pulls the body down onto it.
     * */
    private void findGround(CollisionWorld world, boolean snap) {
        float reach = settings.radius + (snap ? settings.groundSnap : GROUND_EPSILON);
        RaycastResult hit = world.raycast(position, DOWN, reach);
        if (hit == null || hit.normal.y < minGroundNormalY) {
            return;
        }
        float gap = hit.distance * hit.normal.y - settings.radius;
        if (gap > GROUND_EPSILON && !snap) {
            return;
        }
        if (gap > 0F) {
            // Lowering by d brings a plane with this normal d * normal.y closer.
            position.y -= (gap - SKIN) / hit.normal.y;
            resolveContacts(world);
        }
        grounded = true;
        groundNormal.set(hit.normal);
    }

    /**
     * Puts the body on the surface below it (the top of the world down), e.g. when spawning in a new world.
     *
     * @return True if there was a surface to stand on.
     * */
    public boolean placeOnSurface(CollisionWorld world) {
        float top = world.getTopY() + world.getCubeSize();
        Vector3f origin = new Vector3f(position.x, top, position.z);
        RaycastResult hit = world.raycast(origin, DOWN, top + 2F * world.getCubeSize());
        if (hit == null) {
            return false;
        }
        position.set(hit.position.x, hit.position.y + settings.radius / Math.max(0.5F, hit.normal.y) + SKIN,
                hit.position.z);
        velocity.zero();
        standingStep = false;
        resolveContacts(world);
        grounded = true;
        needsPlacement = false;
        return true;
    }

    /**
     * Moves up out of solid terrain, e.g. a saved position that has since been filled in.
     * */
    private void unstick(CollisionWorld world) {
        float step = world.getCubeSize() * 0.25F;
        float limit = world.getTopY() + settings.radius;
        while (position.y < limit && isInsideSolid(world, position)) {
            position.y += step;
        }
        velocity.zero();
        standingStep = false;
        resolveContacts(world);
    }

    private void sampleWater(CollisionWorld world) {
        float cube = world.getCubeSize();
        float bottom = position.y - settings.radius;
        int gx = Math.round(position.x / cube), gz = Math.round(position.z / cube);
        int gyTop = Math.round((position.y + settings.radius) / cube) + 1;
        int gyBottom = Math.round(bottom / cube) - 1;
        waterSurface = Float.NaN;
        // The topmost water around the body; a point's water fills its cell from the bottom.
        for (int gy = gyTop; gy >= gyBottom; gy--) {
            float fill = world.getWaterFraction(gx, gy, gz);
            if (fill > 0F) {
                waterSurface = (gy - 0.5F + fill) * cube;
                break;
            }
        }
        submersion = Float.isNaN(waterSurface) ? 0F
                : Math.max(0F, Math.min(1F, (waterSurface - bottom) / (2F * settings.radius)));
    }

    private void accelerateHorizontally(float targetX, float targetZ, float maxChange) {
        float dx = targetX - velocity.x, dz = targetZ - velocity.z;
        float length = (float) Math.sqrt(dx * dx + dz * dz);
        if (length <= maxChange) {
            velocity.x = targetX;
            velocity.z = targetZ;
        } else {
            velocity.x += dx / length * maxChange;
            velocity.z += dz / length * maxChange;
        }
    }

    private void turn(float moveX, float moveZ, float deltaTime) {
        if (moveX * moveX + moveZ * moveZ < 0.01F) {
            return;
        }
        float target = (float) Math.toDegrees(Math.atan2(moveX, moveZ));
        float difference = wrapDegrees(target - yaw);
        float maxTurn = settings.turnSpeed * deltaTime;
        yaw = wrapDegrees(yaw + Math.max(-maxTurn, Math.min(maxTurn, difference)));
    }

    private void updateState() {
        float horizontalSpeed = (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        if (submersion >= settings.swimSubmersion) {
            state = MovementState.SWIMMING;
        } else if (!grounded) {
            state = MovementState.AIRBORNE;
        } else if (horizontalSpeed > (settings.walkSpeed + settings.runSpeed) * 0.5F) {
            state = MovementState.RUNNING;
        } else if (horizontalSpeed > 0.2F) {
            state = MovementState.WALKING;
        } else {
            state = MovementState.STANDING;
        }
    }

    // --- Density field

    /**
     * @return False if every grid point of the cells around the body is empty: there is no surface to touch.
     * */
    private boolean nearSurface(CollisionWorld world, Vector3f center) {
        float cube = world.getCubeSize();
        float iso = world.getIsoLevel();
        // The grid points of every cell the body overlaps.
        float reach = settings.radius;
        int x0 = (int) Math.floor((center.x - reach) / cube), x1 = (int) Math.floor((center.x + reach) / cube) + 1;
        int y0 = (int) Math.floor((center.y - reach) / cube), y1 = (int) Math.floor((center.y + reach) / cube) + 1;
        int z0 = (int) Math.floor((center.z - reach) / cube), z1 = (int) Math.floor((center.z + reach) / cube) + 1;
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    if (world.getDensity(x, y, z) >= iso) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * @return The density at a world position, interpolated between grid points as marching cubes interpolates
     * along cell edges.
     * */
    static float sampleDensity(CollisionWorld world, float x, float y, float z) {
        float cube = world.getCubeSize();
        float gx = x / cube, gy = y / cube, gz = z / cube;
        int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy), iz = (int) Math.floor(gz);
        float tx = gx - ix, ty = gy - iy, tz = gz - iz;
        float c00 = lerp(world.getDensity(ix, iy, iz), world.getDensity(ix + 1, iy, iz), tx);
        float c10 = lerp(world.getDensity(ix, iy + 1, iz), world.getDensity(ix + 1, iy + 1, iz), tx);
        float c01 = lerp(world.getDensity(ix, iy, iz + 1), world.getDensity(ix + 1, iy, iz + 1), tx);
        float c11 = lerp(world.getDensity(ix, iy + 1, iz + 1), world.getDensity(ix + 1, iy + 1, iz + 1), tx);
        return lerp(lerp(c00, c10, ty), lerp(c01, c11, ty), tz);
    }

    private boolean isInsideSolid(CollisionWorld world, Vector3f point) {
        return sampleDensity(world, point.x, point.y, point.z) >= world.getIsoLevel();
    }

    /**
     * @param direction Receives the unit direction the density increases in: toward the nearest solid.
     * @return False where the field is flat.
     * */
    private static boolean densityGradient(CollisionWorld world, Vector3f point, Vector3f direction) {
        float h = world.getCubeSize() * 0.25F;
        direction.set(
                sampleDensity(world, point.x + h, point.y, point.z) - sampleDensity(world, point.x - h, point.y, point.z),
                sampleDensity(world, point.x, point.y + h, point.z) - sampleDensity(world, point.x, point.y - h, point.z),
                sampleDensity(world, point.x, point.y, point.z + h) - sampleDensity(world, point.x, point.y, point.z - h));
        float length = direction.length();
        if (length < 1e-6F) {
            return false;
        }
        direction.div(length);
        return true;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float wrapDegrees(float degrees) {
        degrees %= 360F;
        if (degrees > 180F) {
            degrees -= 360F;
        } else if (degrees <= -180F) {
            degrees += 360F;
        }
        return degrees;
    }

    private static Vector3f[] createProbes() {
        Vector3f[] probes = new Vector3f[26];
        int i = 0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    if (x != 0 || y != 0 || z != 0) {
                        probes[i++] = new Vector3f(x, y, z).normalize();
                    }
                }
            }
        }
        return probes;
    }

    // --- State

    /**
     * Teleports the body, e.g. to where it was saved.
     * */
    public void setPosition(float x, float y, float z) {
        position.set(x, y, z);
        previousPosition.set(position);
        velocity.zero();
        grounded = false;
    }

    /**
     * Puts the body on the surface below where it is once the terrain there is ready.
     * */
    public void requestPlacement() {
        needsPlacement = true;
    }

    public void setYaw(float yaw) {
        this.yaw = wrapDegrees(yaw);
        this.previousYaw = this.yaw;
    }

    /**
     * @return The sphere's center.
     * */
    public Vector3f getPosition() {
        return position;
    }

    /**
     * @param alpha How far from the previous step to the latest, 0 to 1.
     * @return The center between the last two steps, for drawing between them.
     * */
    public Vector3f getInterpolatedPosition(float alpha, Vector3f dest) {
        return previousPosition.lerp(position, alpha, dest);
    }

    /**
     * @return The facing between the last two steps, in degrees.
     * */
    public float getInterpolatedYaw(float alpha) {
        return previousYaw + wrapDegrees(yaw - previousYaw) * alpha;
    }

    public Vector3f getVelocity() {
        return velocity;
    }

    public float getYaw() {
        return yaw;
    }

    public float getRadius() {
        return settings.radius;
    }

    public Settings getSettings() {
        return settings;
    }

    public boolean isGrounded() {
        return grounded;
    }

    public Vector3f getGroundNormal() {
        return groundNormal;
    }

    /**
     * @return How much of the body is under water, 0 to 1.
     * */
    public float getSubmersion() {
        return submersion;
    }

    /**
     * @return The height of the water around the body, or NaN if it is not in water.
     * */
    public float getWaterSurface() {
        return waterSurface;
    }

    /**
     * @return True while the terrain under the body hasn't loaded, so it is held in place.
     * */
    public boolean isWaitingForTerrain() {
        return waitingForTerrain;
    }

    public boolean needsPlacement() {
        return needsPlacement;
    }

    /**
     * @return How many jumps the body has made; it goes up by one as each jump starts.
     * */
    public int getJumpCount() {
        return jumpCount;
    }

    public MovementState getState() {
        return state;
    }
}
