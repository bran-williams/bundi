package com.branwilliams.cubes.player;

import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.player.model.AnimationClip;
import com.branwilliams.cubes.player.model.Pose;
import com.branwilliams.cubes.player.model.Skeleton;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Poses the avatar from what its body is doing, and plants its feet on the terrain.
 * <ul>
 *     <li>On the ground: the rest pose standing, then the walk clip, blending into the run clip as the body speeds up
 *     from walking to running speed. Walk and run play from one shared phase, so the feet stay in step through the
 *     blend, as fast as the body moves (measured against how fast each clip's planted feet travel) so the feet slide
 *     as little as the clips allow.</li>
 *     <li>In water: the swim clip, blending into the fast swim as the body speeds up to its sprinting swim speed, in
 *     step the same way.</li>
 *     <li>Jumping: the jump clip, from just before its takeoff (the body is already rising, so most of the crouch is
 *     skipped). In the air its pose follows the body's vertical speed, from the takeoff through the top of the jump to
 *     the moment before landing; on landing it plays the clip's landing. Falling off a ledge uses its falling poses.
 *     The clip lifts the body by itself, which is cancelled in the air: the physics does the lifting.</li>
 *     <li>Leg IK, on the ground: each foot looks for the terrain below it and is put on it, at the height the clip
 *     lifts it to. The body is lowered when a foot can't otherwise reach, legs stretch to reach (as the clips stretch
 *     them), and planted feet tilt to the slope. Swimming or in the air, the clips move the legs freely.</li>
 * </ul>
 * All clips cross-fade. Everything is computed in the model's scene space (see {@link AvatarModel}), and the skinning
 * matrices map into model space.
 */
public class AvatarAnimator {

    /**
     * What the avatar can be doing. Each has a clip, except standing, which is the rest pose.
     */
    public enum Motion {
        IDLE,
        WALK,
        RUN,
        SWIM,
        SWIM_FAST,
        JUMP
    }

    private static final Logger log = LoggerFactory.getLogger(AvatarAnimator.class);

    /** How long clips take to cross-fade, in seconds. */
    private static final float FADE_TIME = 0.2F;

    /** How long the jump clip takes to fade in and out: quickly, as jumps are quick. */
    private static final float JUMP_FADE_TIME = 0.1F;

    /** How long the leg IK takes to blend in and out, in seconds. */
    private static final float IK_FADE_TIME = 0.15F;

    /** Speeds from 0 to this, in world units per second, blend from standing into walking. */
    private static final float WALK_BLEND_SPEED = 0.3F;

    private static final float MIN_RATE = 0.6F;

    /** Walk and run play no faster than this; beyond it, the feet slide. */
    private static final float MAX_RATE = 3F;

    /** In the air this long without jumping, the body is falling; less is a hop over a bump. */
    private static final float FALL_DELAY = 0.15F;

    /** A jump's clip starts this long before its takeoff: the end of the crouch. */
    private static final float JUMP_LEAD = 0.1F;

    /** Legs stretch between these fractions of their rest length; the clips use 0.71 to 1.08. */
    private static final float MIN_STRETCH = 0.7F;

    private static final float MAX_STRETCH = 1.15F;

    /** The body is lowered rather than stretching legs past their rest length. */
    private static final float COMFORT_STRETCH = 1F;

    /** The body is lowered at most this fraction of a leg's rest length. */
    private static final float MAX_DROP = 0.6F;

    /** The body is raised at most this fraction of a leg's rest length, for ground higher under both feet. */
    private static final float MAX_RAISE = 0.3F;

    /** How far above the body's feet a foot looks for ground (a step up), in world units. Within the body's sphere. */
    private static final float REACH_UP = 0.25F;

    /** How far below the body's feet a foot looks for ground (a step down), in world units. */
    private static final float REACH_DOWN = 0.6F;

    /** How quickly the ground under each foot and the body's drop follow changes, per second. */
    private static final float GROUND_SMOOTHING = 20F;

    private static final float DROP_SMOOTHING = 12F;

    /** Feet tilt to slopes up to this, in degrees. */
    private static final float MAX_TILT = 35F;

    /** A foot lifted by this fraction of the leg's length is no longer planted, and doesn't tilt. */
    private static final float PLANTED_LIFT = 0.25F;

    private static final Vector3f UP = new Vector3f(0F, 1F, 0F);

    private static final Motion[] MOTIONS = Motion.values();

    private final AvatarModel model;

    private final Skeleton skeleton;

    /** The clip of each motion; null for standing, and for a jump the model doesn't have. */
    private final AnimationClip[] clips = new AnimationClip[MOTIONS.length];

    /** World units per second that the walk and run clips cover at normal speed. */
    private final float walkGroundSpeed, runGroundSpeed;

    /** When the jump clip's feet leave the ground, its body is highest, and its feet land, in seconds into it. */
    private final float jumpTakeoff, jumpApex, jumpLanding;

    /** The skeleton's root joint (the body), or -1. */
    private final int root;

    /** The root's height in the rest pose, in scene space. */
    private final float restRootY;

    private final LegIk.Chain[] legs;

    /** How high each ankle is above the model's floor at rest, in scene units. */
    private final float[] restAnkleHeights;

    /** The model's floor in scene space. */
    private final float floorY;

    private final Pose[] poses = new Pose[MOTIONS.length];

    private final Pose pose;

    private final Matrix4f[] globals;

    private final Matrix4f[] skin;

    private final float[] weights = new float[MOTIONS.length];

    private final float[] targetWeights = new float[MOTIONS.length];

    /** How far through their cycles walk and run are, 0 to 1; likewise swim and fast swim. */
    private float stridePhase, swimPhase;

    private float walkRate, runRate;

    /** True while the jump clip plays: from a jump (or a fall) until its landing is over. */
    private boolean jumping;

    private boolean landing;

    private float jumpTime;

    private int jumpsSeen;

    private float airTime;

    /** How much of the jump clip's own lifting of the body is cancelled, 0 to 1: all of it in the air. */
    private float liftCancel;

    private float ikWeight;

    /** How far the body is lowered for the feet to reach, in scene units. */
    private float drop;

    private final float[] groundHeights;

    private final Vector3f[] groundNormals;

    private final boolean[] groundKnown;

    // Scratch.
    private final Matrix4f sceneToWorld = new Matrix4f(), worldToScene = new Matrix4f();

    private final Quaternionf inverseYaw = new Quaternionf();

    private final Vector3f[] targets;

    private final float[] lifts;

    private final Vector3f rootPosition = new Vector3f();

    public AvatarAnimator(AvatarModel model) {
        this.model = model;
        this.skeleton = model.getSkeleton();
        AnimationClip walk = model.getClip(GooseRig.WALK), swim = model.getClip(GooseRig.SWIM);
        clips[Motion.WALK.ordinal()] = walk;
        clips[Motion.RUN.ordinal()] = orElse(model.getClip(GooseRig.RUN), walk);
        clips[Motion.SWIM.ordinal()] = swim;
        clips[Motion.SWIM_FAST.ordinal()] = orElse(model.getClip(GooseRig.SWIM_FAST), swim);
        clips[Motion.JUMP.ordinal()] = model.getClip(GooseRig.JUMP);
        for (String name : List.of(GooseRig.WALK, GooseRig.RUN, GooseRig.SWIM, GooseRig.SWIM_FAST, GooseRig.JUMP)) {
            if (model.getClip(name) == null) {
                log.warn("The model has no clip {}; it has {}", name, model.getClips().keySet());
            }
        }
        this.floorY = -model.getNormalization().m31() / model.getScale();
        for (int i = 0; i < poses.length; i++) {
            poses[i] = new Pose(skeleton.size());
        }
        this.pose = new Pose(skeleton.size()).set(skeleton.getRestPose());
        this.globals = skeleton.newMatrices();
        this.skin = skeleton.newMatrices();
        weights[Motion.IDLE.ordinal()] = 1F;

        Matrix4f[] rest = skeleton.newMatrices();
        skeleton.computeGlobals(skeleton.getRestPose(), rest);
        int rootJoint = -1;
        for (int i = 0; i < skeleton.size() && rootJoint < 0; i++) {
            if (skeleton.getParent(i) < 0) {
                rootJoint = i;
            }
        }
        this.root = rootJoint;
        this.restRootY = root < 0 ? 0F : rest[root].m31();

        List<GooseRig.Leg> rigLegs = GooseRig.LEGS;
        LegIk.Chain[] chains = new LegIk.Chain[rigLegs.size()];
        float[] heights = new float[rigLegs.size()];
        int found = 0;
        for (GooseRig.Leg leg : rigLegs) {
            int hip = skeleton.indexOf(leg.hip()), ankle = skeleton.indexOf(leg.ankle());
            int toe = skeleton.indexOf(leg.toe());
            if (hip < 0 || ankle < 0 || toe < 0 || skeleton.getParent(ankle) != hip) {
                log.warn("The model has no leg {}; its feet won't follow the ground", leg);
                continue;
            }
            Vector3f hipPosition = rest[hip].getTranslation(new Vector3f());
            Vector3f anklePosition = rest[ankle].getTranslation(new Vector3f());
            chains[found] = new LegIk.Chain(hip, ankle, toe, hipPosition.distance(anklePosition));
            heights[found] = anklePosition.y - floorY;
            found++;
        }
        this.legs = java.util.Arrays.copyOf(chains, found);
        this.restAnkleHeights = java.util.Arrays.copyOf(heights, found);
        this.groundHeights = new float[found];
        this.groundNormals = new Vector3f[found];
        this.groundKnown = new boolean[found];
        this.targets = new Vector3f[found];
        this.lifts = new float[found];
        for (int i = 0; i < found; i++) {
            groundNormals[i] = new Vector3f(UP);
            targets[i] = new Vector3f();
        }

        this.walkGroundSpeed = groundSpeed(clip(Motion.WALK));
        this.runGroundSpeed = groundSpeed(clip(Motion.RUN));
        float[] markers = jumpMarkers(clip(Motion.JUMP), rest);
        this.jumpTakeoff = markers[0];
        this.jumpApex = markers[1];
        this.jumpLanding = markers[2];
        updateSkin();
    }

    private static AnimationClip orElse(AnimationClip clip, AnimationClip fallback) {
        return clip != null ? clip : fallback;
    }

    private AnimationClip clip(Motion motion) {
        return clips[motion.ordinal()];
    }

    /**
     * @return World units per second the clip's planted feet travel; 1 if it has none.
     * */
    private float groundSpeed(AnimationClip clip) {
        if (clip == null || legs.length == 0) {
            return 1F;
        }
        int[] ankles = new int[legs.length];
        for (int i = 0; i < legs.length; i++) {
            ankles[i] = legs[i].ankle();
        }
        float speed = clip.estimateGroundSpeed(skeleton, skeleton.getRestPose(), ankles) * model.getScale();
        return speed > 1e-4F ? speed : 1F;
    }

    /**
     * Finds when the jump clip's feet leave the ground and land again (the first and last moments either ankle is
     * lifted by a tenth of its highest lift), and when the body is highest in between.
     *
     * @return The takeoff, top and landing times, in seconds into the clip.
     * */
    private float[] jumpMarkers(AnimationClip jump, Matrix4f[] rest) {
        if (jump == null || legs.length == 0 || root < 0) {
            return new float[] {0F, 0F, 0F};
        }
        int samples = 180;
        float step = jump.getDuration() / samples;
        float[] lift = new float[samples + 1], height = new float[samples + 1];
        float highest = 0F;
        Pose sampled = new Pose(skeleton.size());
        Matrix4f[] sampledGlobals = skeleton.newMatrices();
        for (int s = 0; s <= samples; s++) {
            jump.sample(Math.min(s * step, jump.getDuration() - 1e-4F), sampled.set(skeleton.getRestPose()));
            skeleton.computeGlobals(sampled, sampledGlobals);
            for (LegIk.Chain leg : legs) {
                lift[s] = Math.max(lift[s], sampledGlobals[leg.ankle()].m31() - rest[leg.ankle()].m31());
            }
            height[s] = sampledGlobals[root].m31();
            highest = Math.max(highest, lift[s]);
        }
        if (highest <= 1e-6F) {
            float duration = jump.getDuration();
            return new float[] {duration * 0.3F, duration * 0.5F, duration * 0.7F};
        }
        int takeoff = 0, landing = samples;
        while (takeoff < samples && lift[takeoff] < highest * 0.1F) {
            takeoff++;
        }
        while (landing > takeoff && lift[landing] < highest * 0.1F) {
            landing--;
        }
        int apex = takeoff;
        for (int s = takeoff; s <= landing; s++) {
            if (height[s] > height[apex]) {
                apex = s;
            }
        }
        return new float[] {takeoff * step, apex * step, Math.min(samples, landing + 1) * step};
    }

    /**
     * Poses the avatar for this frame.
     *
     * @param feet Where the avatar stands in the world: its model's origin.
     * @param yaw Which way it faces, in degrees (0 faces +Z).
     * @param world The terrain, or null for no leg IK.
     * @param deltaTime Seconds since the last frame; 0 holds the clips still.
     * */
    public void update(PlayerBody body, Vector3f feet, float yaw, CollisionWorld world, float deltaTime) {
        Vector3f velocity = body.getVelocity();
        float speed = (float) Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        PlayerBody.MovementState state = body.getState();
        PlayerBody.Settings settings = body.getSettings();
        boolean swimming = state == PlayerBody.MovementState.SWIMMING;
        boolean airborne = state == PlayerBody.MovementState.AIRBORNE;
        boolean onGround = !swimming && !airborne;
        float runFraction = fraction(speed, settings.walkSpeed, settings.runSpeed);
        float fastFraction = fraction(speed, settings.swimSpeed, settings.swimSprintSpeed);

        updateJump(body, speed, deltaTime);

        java.util.Arrays.fill(targetWeights, 0F);
        if (jumping) {
            targetWeights[Motion.JUMP.ordinal()] = 1F;
        } else if (swimming) {
            targetWeights[Motion.SWIM_FAST.ordinal()] = fastFraction;
            targetWeights[Motion.SWIM.ordinal()] = 1F - fastFraction;
        } else {
            float moving = Math.min(1F, speed / WALK_BLEND_SPEED);
            targetWeights[Motion.RUN.ordinal()] = moving * runFraction;
            targetWeights[Motion.WALK.ordinal()] = moving * (1F - runFraction);
            targetWeights[Motion.IDLE.ordinal()] = 1F - moving;
        }
        boolean quick = jumping || weights[Motion.JUMP.ordinal()] > 0F;
        float fade = deltaTime / (quick ? JUMP_FADE_TIME : FADE_TIME);
        for (int i = 0; i < weights.length; i++) {
            weights[i] = approach(weights[i], targetWeights[i], fade);
        }

        // Walk and run share one phase; so do swim and fast swim.
        walkRate = clamp(speed / walkGroundSpeed, MIN_RATE, MAX_RATE);
        runRate = clamp(speed / runGroundSpeed, MIN_RATE, MAX_RATE);
        stridePhase = wrap(stridePhase + deltaTime * lerp(walkRate / duration(Motion.WALK),
                runRate / duration(Motion.RUN), runFraction));
        float swimRate = clamp(0.6F + speed / settings.swimSpeed, 0.6F, 1.8F);
        float fastRate = clamp(speed / settings.swimSprintSpeed, MIN_RATE, 1.5F);
        swimPhase = wrap(swimPhase + deltaTime * lerp(swimRate / duration(Motion.SWIM),
                fastRate / duration(Motion.SWIM_FAST), fastFraction));
        liftCancel = approach(liftCancel, airborne ? 1F : 0F, deltaTime / JUMP_FADE_TIME);

        blendClips();
        skeleton.computeGlobals(pose, globals);

        ikWeight = approach(ikWeight, onGround && world != null ? 1F : 0F, deltaTime / IK_FADE_TIME);
        if (ikWeight > 1e-3F && legs.length > 0) {
            plantFeet(feet, yaw, world, deltaTime);
        } else {
            drop = 0F;
            java.util.Arrays.fill(groundKnown, false);
        }
        updateSkin();
    }

    /**
     * Starts, advances and ends the jump clip.
     * */
    private void updateJump(PlayerBody body, float speed, float deltaTime) {
        AnimationClip jump = clip(Motion.JUMP);
        PlayerBody.MovementState state = body.getState();
        boolean airborne = state == PlayerBody.MovementState.AIRBORNE;
        airTime = airborne ? airTime + deltaTime : 0F;
        boolean jumped = body.getJumpCount() != jumpsSeen;
        jumpsSeen = body.getJumpCount();
        if (jump == null) {
            jumping = false;
            return;
        }
        if (jumped) {
            jumping = true;
            landing = false;
            jumpTime = Math.max(0F, jumpTakeoff - JUMP_LEAD);
        } else if (!jumping && airborne && airTime >= FALL_DELAY) {
            jumping = true;
            landing = false;
            jumpTime = jumpApex;
        }
        if (!jumping) {
            return;
        }
        if (airborne) {
            // Rising, the takeoff to the top; falling, the top to the moment before landing.
            float rise = body.getSettings().jumpSpeed;
            float vy = body.getVelocity().y;
            float flight = vy > 0F ? lerp(jumpTakeoff, jumpApex, clamp(1F - vy / rise, 0F, 1F))
                    : lerp(jumpApex, jumpLanding, clamp(-vy / rise, 0F, 1F));
            jumpTime = jumpTime < jumpTakeoff ? Math.min(jumpTakeoff, jumpTime + deltaTime)
                    : Math.max(jumpTime, flight);
        } else if (state == PlayerBody.MovementState.SWIMMING) {
            // Into the water: the swim takes over.
            jumping = false;
        } else {
            if (!landing) {
                landing = true;
                jumpTime = Math.max(jumpTime, jumpLanding);
            }
            jumpTime += deltaTime;
            // Moving off cuts the landing short.
            if (jumpTime >= jump.getDuration() || speed > WALK_BLEND_SPEED) {
                jumping = false;
            }
        }
    }

    private void blendClips() {
        Pose rest = skeleton.getRestPose();
        pose.clearForBlend();
        float total = 0F;
        for (Motion motion : MOTIONS) {
            float weight = weights[motion.ordinal()];
            AnimationClip clip = clip(motion);
            if (weight <= 1e-4F || (motion != Motion.IDLE && clip == null)) {
                continue;
            }
            Pose sampled = poses[motion.ordinal()].set(rest);
            switch (motion) {
                case WALK, RUN -> clip.sample(stridePhase * clip.getDuration(), sampled);
                case SWIM, SWIM_FAST -> clip.sample(swimPhase * clip.getDuration(), sampled);
                case JUMP -> {
                    clip.sample(Math.min(jumpTime, clip.getDuration() - 1e-4F), sampled);
                    cancelLift(sampled, liftCancel);
                }
                default -> {
                }
            }
            pose.accumulate(sampled, weight);
            total += weight;
        }
        if (total <= 1e-4F) {
            pose.set(rest);
        } else {
            pose.finishBlend(total);
        }
    }

    /**
     * Lowers the body (the root joint) by as much as the clip raises it above the rest pose, times the amount.
     * */
    private void cancelLift(Pose sampled, float amount) {
        if (amount <= 0F || root < 0) {
            return;
        }
        Matrix4f parent = skeleton.getRootParent(root);
        parent.transformPosition(rootPosition.set(sampled.translations[root]));
        float lift = rootPosition.y - restRootY;
        if (lift <= 0F) {
            return;
        }
        // The root's translation is in its parent's space (e.g. a rotated, scaled armature).
        Vector3f local = new Matrix3f(parent).invert().transform(new Vector3f(0F, -lift * amount, 0F));
        sampled.translations[root].add(local);
    }

    private float duration(Motion motion) {
        AnimationClip clip = clip(motion);
        return clip == null ? 1F : clip.getDuration();
    }

    private static float fraction(float value, float low, float high) {
        return high > low ? clamp((value - low) / (high - low), 0F, 1F) : 0F;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float wrap(float phase) {
        return phase - (float) Math.floor(phase);
    }

    /**
     * Finds the ground under each foot, lowers the body so every foot can reach it, and solves each leg.
     * */
    private void plantFeet(Vector3f feet, float yaw, CollisionWorld world, float deltaTime) {
        float scale = model.getScale();
        float yawRadians = (float) Math.toRadians(yaw);
        sceneToWorld.translation(feet).rotateY(yawRadians).mul(model.getNormalization());
        sceneToWorld.invert(worldToScene);
        inverseYaw.rotationY(-yawRadians);
        float smoothing = 1F - (float) Math.exp(-GROUND_SMOOTHING * deltaTime);

        // Lower the body as far as the lowest foot needs, but no further than the highest foot's leg can shorten.
        float wantedDrop = 0F, dropLimit = Float.POSITIVE_INFINITY;
        Vector3f ankle = new Vector3f(), ankleWorld = new Vector3f(), hip = new Vector3f();
        for (int i = 0; i < legs.length; i++) {
            LegIk.Chain leg = legs[i];
            globals[leg.ankle()].getTranslation(ankle);
            sceneToWorld.transformPosition(ankleWorld.set(ankle));
            lifts[i] = Math.max(0F, ankle.y - floorY - restAnkleHeights[i]);

            float groundY = feet.y;
            Vector3f normal = new Vector3f(UP);
            RaycastResult hit = world.raycast(new Vector3f(ankleWorld.x, feet.y + REACH_UP, ankleWorld.z),
                    new Vector3f(0F, -1F, 0F), REACH_UP + REACH_DOWN);
            if (hit != null) {
                groundY = hit.position.y;
                normal.set(hit.normal);
            }
            if (!groundKnown[i] || Math.abs(groundY - groundHeights[i]) > REACH_UP) {
                groundHeights[i] = groundY;
                groundNormals[i].set(normal);
                groundKnown[i] = true;
            } else {
                groundHeights[i] += (groundY - groundHeights[i]) * smoothing;
                groundNormals[i].lerp(normal, smoothing).normalize();
            }

            // On the ground, as high as the clip lifts the foot.
            float height = groundHeights[i] + (restAnkleHeights[i] + lifts[i]) * scale;
            worldToScene.transformPosition(targets[i].set(ankleWorld.x, height, ankleWorld.z));
            globals[leg.hip()].getTranslation(hip);
            wantedDrop = Math.max(wantedDrop, LegIk.dropToReach(hip, targets[i], leg.restLength() * COMFORT_STRETCH));
            dropLimit = Math.min(dropLimit, LegIk.dropBeforeTooNear(hip, targets[i], leg.restLength() * MIN_STRETCH));
        }
        // When both can't be had, a foot left hanging looks better than one sunk into the ground.
        wantedDrop = Math.min(wantedDrop, dropLimit);
        float legLength = legs[0].restLength();
        wantedDrop = Math.max(-legLength * MAX_RAISE, Math.min(legLength * MAX_DROP, wantedDrop));
        drop += (wantedDrop - drop) * (1F - (float) Math.exp(-DROP_SMOOTHING * deltaTime));

        // Lower the whole skeleton; the legs then reach back down.
        float lowered = drop * ikWeight;
        for (Matrix4f global : globals) {
            global.m31(global.m31() - lowered);
        }

        Vector3f target = new Vector3f();
        Vector3f groundNormal = new Vector3f();
        for (int i = 0; i < legs.length; i++) {
            LegIk.Chain leg = legs[i];
            globals[leg.ankle()].getTranslation(ankle);
            target.set(ankle).lerp(targets[i], ikWeight);
            float planted = ikWeight * (1F - smoothstep(lifts[i] / (leg.restLength() * PLANTED_LIFT)));
            inverseYaw.transform(groundNormal.set(groundNormals[i]));
            LegIk.solve(skeleton, globals, leg, target, tilt(groundNormal, planted), MIN_STRETCH, MAX_STRETCH);
        }
    }

    /**
     * @return The rotation that tilts a flat foot onto ground with this normal (limited to {@link #MAX_TILT}), scaled
     * by the weight.
     * */
    private static Quaternionf tilt(Vector3f normal, float weight) {
        Quaternionf tilt = new Quaternionf().rotationTo(UP, normal);
        float angle = tilt.angle();
        float limit = (float) Math.toRadians(MAX_TILT);
        float fraction = weight * (angle > limit ? limit / angle : 1F);
        return new Quaternionf().slerp(tilt, Math.max(0F, Math.min(1F, fraction)));
    }

    private void updateSkin() {
        Matrix4f normalization = model.getNormalization();
        for (int i = 0; i < skin.length; i++) {
            normalization.mul(globals[i], skin[i]).mul(skeleton.getInverseBind(i));
        }
    }

    private static float approach(float value, float target, float maxChange) {
        if (maxChange <= 0F) {
            return value;
        }
        return value < target ? Math.min(target, value + maxChange) : Math.max(target, value - maxChange);
    }

    private static float smoothstep(float x) {
        float t = Math.max(0F, Math.min(1F, x));
        return t * t * (3F - 2F * t);
    }

    /**
     * @return Each joint's skinning matrix, into model space.
     * */
    public Matrix4f[] getSkinMatrices() {
        return skin;
    }

    /**
     * @return Each joint's transform in scene space.
     * */
    public Matrix4f[] getGlobals() {
        return globals;
    }

    public AvatarModel getModel() {
        return model;
    }

    public LegIk.Chain[] getLegs() {
        return legs;
    }

    /**
     * @return How much of the pose a motion's clip makes up, 0 to 1.
     * */
    public float getWeight(Motion motion) {
        return weights[motion.ordinal()];
    }

    public float getIdleWeight() {
        return getWeight(Motion.IDLE);
    }

    public float getWalkWeight() {
        return getWeight(Motion.WALK);
    }

    public float getSwimWeight() {
        return getWeight(Motion.SWIM);
    }

    /**
     * @return How fast the walk clip plays, as a multiple of its normal speed. Likewise {@link #getRunRate()}.
     * */
    public float getWalkRate() {
        return walkRate;
    }

    public float getRunRate() {
        return runRate;
    }

    /**
     * @return The speed at which the walk clip's feet don't slide, in world units per second. Likewise
     * {@link #getRunGroundSpeed()}.
     * */
    public float getWalkGroundSpeed() {
        return walkGroundSpeed;
    }

    public float getRunGroundSpeed() {
        return runGroundSpeed;
    }

    /**
     * @return True while the jump clip plays: from a jump or a fall until its landing is over.
     * */
    public boolean isJumping() {
        return jumping;
    }

    /**
     * @return How far into the jump clip the pose is, in seconds.
     * */
    public float getJumpTime() {
        return jumpTime;
    }

    /**
     * @return When the jump clip's feet leave the ground, its body is highest, and its feet land, in seconds.
     * */
    public float[] getJumpMarkers() {
        return new float[] {jumpTakeoff, jumpApex, jumpLanding};
    }

    public float getIkWeight() {
        return ikWeight;
    }

    /**
     * @return How far the body is lowered for the feet to reach the ground, in world units; negative when raised.
     * */
    public float getDrop() {
        return drop * ikWeight * model.getScale();
    }
}
