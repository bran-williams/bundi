package com.branwilliams.cubes.player;

import com.branwilliams.cubes.player.model.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Inverse kinematics for a leg made of one stretchable bone, as the goose's legs are: the hip's bone runs to the
 * ankle and changes length by scaling (the walk and swim clips stretch it the same way), and the ankle's bone is the
 * foot.
 * <br/><br/>
 * The hip's bone is turned to point at the target and scaled to reach it, within limits; the foot keeps its own
 * orientation and size, moves with the ankle, and can be tilted (e.g. onto a slope). All positions are in the
 * skeleton's space.
 */
public final class LegIk {

    /**
     * @param restLength The hip bone's length in the rest pose: stretch limits are relative to it.
     */
    public record Chain(int hip, int ankle, int toe, float restLength) {}

    private LegIk() {}

    /**
     * Moves the leg's ankle to the target (or as near as the stretch limits allow) and tilts the foot.
     *
     * @param globals The joints' transforms, changed in place: the hip, and everything below it.
     * @param footTilt A rotation for the foot, about the ankle.
     * @return Where the ankle ended up.
     * */
    public static Vector3f solve(Skeleton skeleton, Matrix4f[] globals, Chain chain, Vector3f target,
                                 Quaternionf footTilt, float minStretch, float maxStretch) {
        Vector3f hip = globals[chain.hip()].getTranslation(new Vector3f());
        Vector3f ankle = globals[chain.ankle()].getTranslation(new Vector3f());
        Vector3f bone = new Vector3f(ankle).sub(hip);
        Vector3f wanted = new Vector3f(target).sub(hip);
        float length = bone.length();
        float wantedLength = wanted.length();
        if (length < 1e-9F || wantedLength < 1e-9F) {
            return ankle;
        }
        float reach = Math.max(chain.restLength() * minStretch,
                Math.min(chain.restLength() * maxStretch, wantedLength));
        bone.div(length);
        wanted.div(wantedLength);
        Quaternionf aim = new Quaternionf().rotationTo(bone, wanted);
        float stretch = reach / length;
        Vector3f newAnkle = new Vector3f(wanted).mul(reach).add(hip);

        // About the hip: turn and stretch the leg. About the ankle: move the foot rigidly and tilt it.
        Matrix4f hipDelta = new Matrix4f().translation(hip).rotate(aim).scale(stretch).translate(-hip.x, -hip.y,
                -hip.z);
        Matrix4f ankleDelta = new Matrix4f().translation(newAnkle).rotate(footTilt).translate(-ankle.x, -ankle.y,
                -ankle.z);
        for (int j = 0; j < globals.length; j++) {
            if (skeleton.isInSubtree(j, chain.ankle())) {
                ankleDelta.mul(globals[j], globals[j]);
            } else if (skeleton.isInSubtree(j, chain.hip())) {
                hipDelta.mul(globals[j], globals[j]);
            }
        }
        return newAnkle;
    }

    /**
     * @return How far the hip must be lowered (along -Y) for a target to be within reach; 0 if it already is. If the
     * target is too far to the side to reach at any height, lowering the hip to the target's height gets closest.
     * */
    public static float dropToReach(Vector3f hip, Vector3f target, float reach) {
        float dx = target.x - hip.x, dy = target.y - hip.y, dz = target.z - hip.z;
        if (dx * dx + dy * dy + dz * dz <= reach * reach) {
            return 0F;
        }
        // Lowering by d: |(dx, dy + d, dz)| = reach.
        float side = reach * reach - (dx * dx + dz * dz);
        if (side < 0F) {
            return Math.max(0F, -dy);
        }
        return Math.max(0F, -dy - (float) Math.sqrt(side));
    }

    /**
     * @return How far the hip can be lowered (along -Y) before a target becomes nearer than {@code minReach}, so the
     * leg would have to shorten past its limit. Negative if it already is: the hip must rise. Infinite if the target is
     * far enough to the side never to be too near.
     * */
    public static float dropBeforeTooNear(Vector3f hip, Vector3f target, float minReach) {
        float dx = target.x - hip.x, dz = target.z - hip.z;
        float side = minReach * minReach - (dx * dx + dz * dz);
        if (side <= 0F) {
            return Float.POSITIVE_INFINITY;
        }
        // The hip stays at least this far above the target.
        return (hip.y - target.y) - (float) Math.sqrt(side);
    }
}
