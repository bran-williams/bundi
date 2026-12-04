package com.branwilliams.cubes.player.model;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A local transform (translation, rotation, scale) for each joint of a {@link Skeleton}.
 */
public final class Pose {

    public final Vector3f[] translations;

    public final Quaternionf[] rotations;

    public final Vector3f[] scales;

    public Pose(int jointCount) {
        translations = new Vector3f[jointCount];
        rotations = new Quaternionf[jointCount];
        scales = new Vector3f[jointCount];
        for (int i = 0; i < jointCount; i++) {
            translations[i] = new Vector3f();
            rotations[i] = new Quaternionf();
            scales[i] = new Vector3f(1F);
        }
    }

    public int size() {
        return translations.length;
    }

    public Pose set(Pose other) {
        for (int i = 0; i < size(); i++) {
            translations[i].set(other.translations[i]);
            rotations[i].set(other.rotations[i]);
            scales[i].set(other.scales[i]);
        }
        return this;
    }

    /**
     * Starts a weighted blend: every transform is zeroed, ready for {@link #accumulate}.
     * */
    public Pose clearForBlend() {
        for (int i = 0; i < size(); i++) {
            translations[i].zero();
            rotations[i].set(0F, 0F, 0F, 0F);
            scales[i].zero();
        }
        return this;
    }

    /**
     * Adds a pose with a weight. Rotations are summed on the same hemisphere so that q and -q (the same rotation) add
     * up rather than cancel.
     * */
    public Pose accumulate(Pose pose, float weight) {
        for (int i = 0; i < size(); i++) {
            translations[i].fma(weight, pose.translations[i]);
            scales[i].fma(weight, pose.scales[i]);
            Quaternionf q = pose.rotations[i];
            Quaternionf sum = rotations[i];
            float sign = sum.x * q.x + sum.y * q.y + sum.z * q.z + sum.w * q.w < 0F ? -weight : weight;
            sum.set(sum.x + q.x * sign, sum.y + q.y * sign, sum.z + q.z * sign, sum.w + q.w * sign);
        }
        return this;
    }

    /**
     * Ends a weighted blend whose weights sum to {@code totalWeight}.
     * */
    public Pose finishBlend(float totalWeight) {
        float inverse = 1F / totalWeight;
        for (int i = 0; i < size(); i++) {
            translations[i].mul(inverse);
            scales[i].mul(inverse);
            rotations[i].normalize();
        }
        return this;
    }
}
