package com.branwilliams.cubes.player.model;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A looping skeletal animation: keyframed translations, rotations and scales of some joints. Joints without a track
 * keep the pose they are sampled over.
 * <br/><br/>
 * Loops come in two kinds. When the last key repeats the first, the clip loops over the keys' span. When it doesn't
 * (a cycle of distinct frames, as Blender exports frames 1 to N of an N frame cycle), the last key blends back into
 * the first over one more key interval.
 */
public final class AnimationClip {

    public enum Interpolation {
        LINEAR,
        STEP,
        CUBICSPLINE
    }

    public enum Path {
        TRANSLATION,
        ROTATION,
        SCALE
    }

    /**
     * Keys for one property of one joint.
     *
     * @param values {@code components} floats per key; for {@link Interpolation#CUBICSPLINE}, an in-tangent, the
     *               value and an out-tangent per key.
     */
    public record Track(int joint, Path path, float[] times, float[] values, Interpolation interpolation) {

        int components() {
            return path == Path.ROTATION ? 4 : 3;
        }
    }

    private static final float SEAMLESS_TOLERANCE = 1e-3F;

    private final String name;

    private final Track[] tracks;

    private final float start;

    private final float duration;

    // Scratch values for sampling.
    private final float[] a = new float[4], b = new float[4], out = new float[4];

    private final Quaternionf qa = new Quaternionf(), qb = new Quaternionf();

    public AnimationClip(String name, Track[] tracks) {
        this.name = name;
        this.tracks = tracks;
        float start = Float.POSITIVE_INFINITY, end = Float.NEGATIVE_INFINITY, interval = Float.POSITIVE_INFINITY;
        for (Track track : tracks) {
            start = Math.min(start, track.times[0]);
            end = Math.max(end, track.times[track.times.length - 1]);
            for (int k = 1; k < track.times.length; k++) {
                interval = Math.min(interval, track.times[k] - track.times[k - 1]);
            }
        }
        if (tracks.length == 0) {
            start = end = 0F;
        }
        this.start = start;
        float span = end - start;
        boolean seamless = isSeamless(tracks);
        this.duration = seamless || !Float.isFinite(interval) ? Math.max(span, 1e-3F) : span + interval;
    }

    private static boolean isSeamless(Track[] tracks) {
        for (Track track : tracks) {
            int n = track.components();
            int keys = track.times.length;
            int stride = track.interpolation == Interpolation.CUBICSPLINE ? 3 * n : n;
            int offset = track.interpolation == Interpolation.CUBICSPLINE ? n : 0;
            float same = 0F, opposite = 0F;
            for (int c = 0; c < n; c++) {
                float first = track.values[offset + c];
                float last = track.values[(keys - 1) * stride + offset + c];
                same = Math.max(same, Math.abs(first - last));
                opposite = Math.max(opposite, Math.abs(first + last));
            }
            float difference = track.path == Path.ROTATION ? Math.min(same, opposite) : same;
            if (difference > SEAMLESS_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes the clip's transforms at a time into a pose. Joints without tracks are left as they are.
     *
     * @param time Seconds into the clip; it loops.
     * */
    public void sample(float time, Pose pose) {
        float t = start + (float) floorMod(time, duration);
        for (Track track : tracks) {
            sampleTrack(track, t);
            switch (track.path) {
                case TRANSLATION -> pose.translations[track.joint].set(out[0], out[1], out[2]);
                case SCALE -> pose.scales[track.joint].set(out[0], out[1], out[2]);
                case ROTATION -> pose.rotations[track.joint].set(out[0], out[1], out[2], out[3]).normalize();
            }
        }
    }

    private static double floorMod(double value, double period) {
        return value - Math.floor(value / period) * period;
    }

    private void sampleTrack(Track track, float t) {
        float[] times = track.times;
        int n = track.components();
        int last = times.length - 1;
        if (times.length == 1 || t <= times[0]) {
            value(track, 0, out);
            return;
        }
        int k0, k1;
        float u, dt;
        if (t >= times[last]) {
            // Between the last key and the loop's end: blend back into the first key.
            float wrap = start + duration - times[last];
            if (wrap <= 1e-6F) {
                value(track, last, out);
                return;
            }
            k0 = last;
            k1 = 0;
            dt = wrap;
            u = Math.min(1F, (t - times[last]) / wrap);
        } else {
            k0 = search(times, t);
            k1 = k0 + 1;
            dt = times[k1] - times[k0];
            u = (t - times[k0]) / dt;
        }
        if (track.interpolation == Interpolation.STEP) {
            value(track, k0, out);
            return;
        }
        if (track.interpolation == Interpolation.CUBICSPLINE) {
            hermite(track, k0, k1, u, dt, n);
            return;
        }
        value(track, k0, a);
        value(track, k1, b);
        if (track.path == Path.ROTATION) {
            qa.set(a[0], a[1], a[2], a[3]).slerp(qb.set(b[0], b[1], b[2], b[3]), u);
            out[0] = qa.x;
            out[1] = qa.y;
            out[2] = qa.z;
            out[3] = qa.w;
        } else {
            for (int c = 0; c < n; c++) {
                out[c] = a[c] + (b[c] - a[c]) * u;
            }
        }
    }

    /**
     * @return The key at or before t: times[k] <= t < times[k + 1].
     * */
    private static int search(float[] times, float t) {
        int low = 0, high = times.length - 2;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (times[mid] <= t) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }

    private static void value(Track track, int key, float[] dest) {
        int n = track.components();
        if (track.interpolation == Interpolation.CUBICSPLINE) {
            System.arraycopy(track.values, key * 3 * n + n, dest, 0, n);
        } else {
            System.arraycopy(track.values, key * n, dest, 0, n);
        }
    }

    private void hermite(Track track, int k0, int k1, float u, float dt, int n) {
        float u2 = u * u, u3 = u2 * u;
        float h00 = 2 * u3 - 3 * u2 + 1, h10 = u3 - 2 * u2 + u, h01 = -2 * u3 + 3 * u2, h11 = u3 - u2;
        float[] v = track.values;
        for (int c = 0; c < n; c++) {
            float p0 = v[k0 * 3 * n + n + c], m0 = v[k0 * 3 * n + 2 * n + c] * dt;
            float p1 = v[k1 * 3 * n + n + c], m1 = v[k1 * 3 * n + c] * dt;
            out[c] = h00 * p0 + h10 * m0 + h01 * p1 + h11 * m1;
        }
    }

    /**
     * Estimates how fast the clip walks: how fast planted feet travel backwards along +Z (the model's forward), in
     * the skeleton's scene units per second. Matching playback to this keeps feet from sliding.
     *
     * @param base The pose to sample the clip over (usually the rest pose).
     * @param feet The joints that touch the ground, e.g. the ankles.
     * @return The speed, or 0 if the feet never travel while planted.
     * */
    public float estimateGroundSpeed(Skeleton skeleton, Pose base, int... feet) {
        int samples = 96;
        float step = duration / samples;
        Pose pose = new Pose(skeleton.size());
        Matrix4f[] globals = skeleton.newMatrices();
        float[][] heights = new float[feet.length][samples + 1];
        float[][] forward = new float[feet.length][samples + 1];
        Vector3f position = new Vector3f();
        for (int s = 0; s <= samples; s++) {
            pose.set(base);
            sample(s * step, pose);
            skeleton.computeGlobals(pose, globals);
            for (int f = 0; f < feet.length; f++) {
                globals[feet[f]].getTranslation(position);
                heights[f][s] = position.y;
                forward[f][s] = position.z;
            }
        }
        float total = 0F;
        int legs = 0;
        for (int f = 0; f < feet.length; f++) {
            float low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY;
            for (float h : heights[f]) {
                low = Math.min(low, h);
                high = Math.max(high, h);
            }
            // Planted: within a small part of the foot's lift above its lowest point.
            float planted = low + Math.max(1e-6F, (high - low) * 0.1F);
            float travelled = 0F;
            int plantedSteps = 0;
            for (int s = 1; s <= samples; s++) {
                if (heights[f][s - 1] <= planted && heights[f][s] <= planted) {
                    travelled += forward[f][s - 1] - forward[f][s];
                    plantedSteps++;
                }
            }
            if (plantedSteps > 0 && travelled > 0F) {
                total += travelled / (plantedSteps * step);
                legs++;
            }
        }
        return legs == 0 ? 0F : total / legs;
    }

    public String getName() {
        return name;
    }

    /**
     * @return How long one loop takes, in seconds.
     * */
    public float getDuration() {
        return duration;
    }

    public Track[] getTracks() {
        return tracks;
    }
}
