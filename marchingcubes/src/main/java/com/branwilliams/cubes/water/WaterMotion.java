package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.GridKey;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * How water is moving, for drawing it: a velocity per moving point, and an impact strength where falling water lands.
 * Both are sparse (only points that moved or were hit recently are stored), smoothed over ticks, and decay to nothing
 * when the water stops. They are presentation only: nothing here feeds back into the simulation's rules.
 * <br/><br/>
 * A velocity is packed in an int: x, down and z speeds as signed bytes in 1/{@value #SCALE} cells per second, so up
 * to about 2 cells per second each way. An impact is a strength from 0 to 255.
 */
public final class WaterMotion {

    /** Stored units per cell per second. */
    public static final float SCALE = 60F;

    /** The fastest speed stored, in cells per second. */
    public static final float MAX_SPEED = 127F / SCALE;

    /** How quickly velocities follow what the water does: about half a second at 20 ticks a second. */
    private static final float SMOOTHING = 0.1F;

    /** How much of an impact remains after a tick. */
    private static final float IMPACT_DECAY = 0.85F;

    /** Told about points whose motion started, continued or stopped. */
    public interface Listener {

        /** The point is moving, or was hit, this tick. */
        void moving(int x, int y, int z);

        /** The point's motion has faded to nothing. */
        void stopped(int x, int y, int z);
    }

    private LongIntMap velocities = new LongIntMap(256);

    private LongIntMap nextVelocities = new LongIntMap(256);

    /** What each point did this tick, packed like a velocity. */
    private final LongIntMap samples = new LongIntMap(256);

    private LongIntMap impacts = new LongIntMap(64);

    private LongIntMap nextImpacts = new LongIntMap(64);

    /** Impacts recorded this tick, by strength. */
    private final LongIntMap hits = new LongIntMap(64);

    /**
     * Amounts the mesh shows for points whose water changed recently: they ease toward the real amounts, so the
     * surface moves smoothly instead of stepping every tick.
     * */
    private LongIntMap shown = new LongIntMap(256);

    private LongIntMap nextShown = new LongIntMap(256);

    /** How much of the gap to the real amount the shown amount closes each tick: a half-life of about 0.15 s. */
    private static final float EASE = 0.21F;

    /** Within this of the real amount, the shown amount snaps to it. */
    private static final int SNAP = 24;

    /**
     * Drawing states with hysteresis, for points near a threshold: {@link #KNOWN} once worked out, plus
     * {@link #DRAWN} for a thin sheet being drawn and {@link #FALLING} for a point drawn as falling.
     * */
    private final LongIntMap states = new LongIntMap(256);

    public static final int DRAWN = 1, FALLING = 2, KNOWN = 4;

    /** A thin sheet starts drawing at this depth and stops below {@link #HIDE_DEPTH}, in cells. */
    public static final float SHOW_DEPTH = 0.2F, HIDE_DEPTH = 0.15F;

    /** A point starts falling when the point below holds less than this, and stops above {@link #STOP_FALLING}. */
    public static final int START_FALLING = WATER_FULL * 2 / 5, STOP_FALLING = WATER_FULL * 3 / 5;

    // --- Packing

    public static int pack(float x, float down, float z) {
        return (quantize(x) & 0xFF) << 16 | (quantize(down) & 0xFF) << 8 | (quantize(z) & 0xFF);
    }

    private static byte quantize(float speed) {
        return (byte) Math.round(Math.max(-127F, Math.min(127F, speed * SCALE)));
    }

    /** @return The speed along x, in cells per second. */
    public static float x(int packed) {
        return (byte) (packed >> 16) / SCALE;
    }

    /** @return The falling speed, in cells per second (negative when rising). */
    public static float down(int packed) {
        return (byte) (packed >> 8) / SCALE;
    }

    /** @return The speed along z, in cells per second. */
    public static float z(int packed) {
        return (byte) packed / SCALE;
    }

    // --- Recording, during a tick

    /**
     * Records what a point did this tick.
     *
     * @param amount The water it held when the tick began.
     * @param sideX The water it moved along x (signed), sideZ along z, down downward (negative for up).
     * @param ticksPerSecond Converts a fraction moved per tick into cells per second.
     * */
    void sample(long key, int amount, int sideX, int down, int sideZ, double ticksPerSecond) {
        if (amount <= 0 || (sideX == 0 && down == 0 && sideZ == 0)) {
            return;
        }
        float scale = (float) (ticksPerSecond / amount);
        int packed = pack(sideX * scale, down * scale, sideZ * scale);
        samples.add(key, packed - samples.get(key));
    }

    /**
     * Records falling water landing at a point.
     *
     * @param strength 0 to 1.
     * */
    void hit(long key, float strength) {
        int value = Math.round(Math.max(0F, Math.min(1F, strength)) * 255F);
        int existing = hits.get(key);
        if (value > existing) {
            hits.add(key, value - existing);
        }
    }

    // --- At the end of a tick

    /**
     * Folds this tick's samples and hits into the smoothed values, decays what wasn't refreshed, and tells the
     * listener which points are moving and which stopped.
     * */
    void finishTick(Listener listener) {
        nextVelocities.clear();
        for (int i = 0; i < velocities.size(); i++) {
            long key = velocities.keyAt(i);
            blend(key, velocities.valueAt(i), samples.get(key), listener);
        }
        for (int i = 0; i < samples.size(); i++) {
            long key = samples.keyAt(i);
            if (!velocities.contains(key)) {
                blend(key, 0, samples.valueAt(i), listener);
            }
        }
        LongIntMap swap = velocities;
        velocities = nextVelocities;
        nextVelocities = swap;
        samples.clear();

        nextImpacts.clear();
        for (int i = 0; i < impacts.size(); i++) {
            long key = impacts.keyAt(i);
            decayImpact(key, Math.max(impacts.valueAt(i), hits.get(key)), listener);
        }
        for (int i = 0; i < hits.size(); i++) {
            long key = hits.keyAt(i);
            if (!impacts.contains(key)) {
                decayImpact(key, hits.valueAt(i), listener);
            }
        }
        swap = impacts;
        impacts = nextImpacts;
        nextImpacts = swap;
        hits.clear();
    }

    private void blend(long key, int previous, int sample, Listener listener) {
        int x = approach((byte) (previous >> 16), (byte) (sample >> 16));
        int down = approach((byte) (previous >> 8), (byte) (sample >> 8));
        int z = approach((byte) previous, (byte) sample);
        int packed = (x & 0xFF) << 16 | (down & 0xFF) << 8 | (z & 0xFF);
        int ix = GridKey.x(key), iy = GridKey.y(key), iz = GridKey.z(key);
        if (packed == 0) {
            listener.stopped(ix, iy, iz);
            return;
        }
        nextVelocities.add(key, packed);
        listener.moving(ix, iy, iz);
    }

    /**
     * @return A stored speed moved part of the way toward a sample, and always at least one unit, so a fading
     * velocity reaches zero instead of rounding back to where it was.
     * */
    private static int approach(int previous, int sample) {
        if (previous == sample) {
            return previous;
        }
        int next = Math.round(previous + (sample - previous) * SMOOTHING);
        if (next == previous) {
            next += Integer.signum(sample - previous);
        }
        return next;
    }

    private void decayImpact(long key, int strength, Listener listener) {
        int decayed = hits.get(key) == strength ? strength : Math.round(strength * IMPACT_DECAY);
        int ix = GridKey.x(key), iy = GridKey.y(key), iz = GridKey.z(key);
        if (decayed < 8) {
            listener.stopped(ix, iy, iz);
            return;
        }
        nextImpacts.add(key, decayed);
        listener.moving(ix, iy, iz);
    }

    // --- Shown amounts and drawing states

    /**
     * A point's water is about to change from {@code previous}: from now on the mesh eases from it.
     * */
    void changed(long key, int previous) {
        if (!shown.contains(key)) {
            shown.add(key, previous);
        }
    }

    /**
     * Moves every shown amount part of the way to the real one, and works out the drawing states of the points
     * involved (and of the points above them, whose falling depends on them).
     * */
    void ease(WaterAccess access, Listener listener) {
        nextShown.clear();
        for (int i = 0; i < shown.size(); i++) {
            long key = shown.keyAt(i);
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            int actual = access.getWater(x, y, z);
            if (actual == WaterAccess.ABSENT) {
                continue;
            }
            int value = shown.valueAt(i);
            value += Math.round((actual - value) * EASE);
            if (Math.abs(actual - value) > SNAP) {
                nextShown.add(key, value);
                listener.moving(x, y, z);
            } else {
                listener.moving(x, y, z);
            }
        }
        LongIntMap swap = shown;
        shown = nextShown;
        nextShown = swap;
        for (int i = 0; i < swap.size(); i++) {
            long key = swap.keyAt(i);
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            updateState(access, x, y, z);
            updateState(access, x, y + 1, z);
        }
    }

    /**
     * @return The amount the mesh shows at a point: easing toward the real one, or the real one.
     * */
    public int shownAt(WaterAccess access, int x, int y, int z) {
        long key = GridKey.pack(x, y, z);
        return shown.contains(key) ? shown.get(key) : Math.max(0, access.getWater(x, y, z));
    }

    private void updateState(WaterAccess access, int x, int y, int z) {
        long key = GridKey.pack(x, y, z);
        int state = states.get(key);
        int amount = shownAt(access, x, y, z);
        int next = KNOWN;
        if (amount > 0 && access.isOpen(x, y, z)) {
            // Falling, with hysteresis on the water below.
            boolean belowOpen = y > 0 && access.isOpen(x, y - 1, z);
            int below = belowOpen ? shownAt(access, x, y - 1, z) : 0;
            boolean falling = (state & FALLING) != 0;
            if (!belowOpen || below > STOP_FALLING) {
                falling = false;
            } else if (below < START_FALLING) {
                falling = true;
            } else if ((state & KNOWN) == 0) {
                falling = below < WATER_FULL / 2;
            }
            if (falling) {
                next |= FALLING;
            }
            // A thin sheet on the ground, with hysteresis on its depth.
            float ground = access.groundHeight(x, y, z);
            if (!Float.isNaN(ground)) {
                float depth = Math.min(1F, amount / (float) WATER_FULL) * (y + 0.5F - ground);
                boolean drawn = (state & DRAWN) != 0;
                if (depth >= SHOW_DEPTH) {
                    drawn = true;
                } else if (depth < HIDE_DEPTH) {
                    drawn = false;
                }
                if (drawn) {
                    next |= DRAWN;
                }
            }
        }
        if (next != state) {
            states.add(key, next - state);
        }
    }

    /**
     * @return A point's drawing state ({@link #KNOWN}, {@link #DRAWN}, {@link #FALLING} bits), 0 if never worked out.
     * */
    public int stateAt(int x, int y, int z) {
        return states.get(GridKey.pack(x, y, z));
    }

    /** Visits each point with a shown amount: its key and the amount. */
    public void forEachShown(KeyValueVisitor visitor) {
        for (int i = 0; i < shown.size(); i++) {
            visitor.visit(shown.keyAt(i), shown.valueAt(i));
        }
    }

    // --- Reading

    /**
     * @return The packed velocity at a point, or 0 if it is still.
     * */
    public int velocityAt(int x, int y, int z) {
        return velocities.get(GridKey.pack(x, y, z));
    }

    /**
     * @return The impact strength at a point, 0 to 255.
     * */
    public int impactAt(int x, int y, int z) {
        return impacts.get(GridKey.pack(x, y, z));
    }

    /** Visits each moving point: its key and packed velocity. */
    public void forEachVelocity(KeyValueVisitor visitor) {
        for (int i = 0; i < velocities.size(); i++) {
            visitor.visit(velocities.keyAt(i), velocities.valueAt(i));
        }
    }

    /** Visits each recent impact: its key and strength. */
    public void forEachImpact(KeyValueVisitor visitor) {
        for (int i = 0; i < impacts.size(); i++) {
            visitor.visit(impacts.keyAt(i), impacts.valueAt(i));
        }
    }

    public int getMovingCount() {
        return velocities.size();
    }

    public interface KeyValueVisitor {
        void visit(long key, int value);
    }
}
