package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class WakeFieldTest {

    private static final float STEP = 1F / 60F;

    private static final float SURFACE = 5F;

    /** A hull the goose's size, pressed in as a floating goose presses. */
    private static final float HALF_LENGTH = 0.42F, HALF_WIDTH = 0.24F, DEPTH = 0.08F;

    /** The middle of a cell, so shapes stamped there are symmetric on the grid. */
    private static final float MIDDLE = WakeField.CELL * 0.5F;

    private static void run(WakeField field, float seconds) {
        for (int i = 0; i < Math.round(seconds / STEP); i++) {
            field.step(STEP);
        }
    }

    /**
     * Moves a hull in a straight line, as {@link com.branwilliams.cubes.player.PlayerWake} does: each step the last
     * step's hollow is filled back in and the new one pressed.
     *
     * @return Where the hull ends up: x, z.
     * */
    private static float[] moveHull(WakeField field, float x, float z, float velocityX, float velocityZ,
                                    float seconds, boolean pressed) {
        float px = x, pz = z;
        for (int i = 0; i < Math.round(seconds / STEP); i++) {
            float nx = px + velocityX * STEP, nz = pz + velocityZ * STEP;
            field.follow(nx, nz, SURFACE);
            if (pressed) {
                field.addDisplacement(px, pz, velocityX, velocityZ, HALF_LENGTH, HALF_WIDTH, DEPTH);
            }
            field.addDisplacement(nx, nz, velocityX, velocityZ, HALF_LENGTH, HALF_WIDTH, -DEPTH);
            pressed = true;
            px = nx;
            pz = nz;
            field.step(STEP);
        }
        return new float[] {px, pz};
    }

    /**
     * Scans out from a point and finds the strongest wave.
     *
     * @return Its distance from the point, and its height (absolute).
     * */
    private static float[] strongest(WakeField field, float x, float z, float directionX, float directionZ,
                                     float from, float to) {
        float best = 0F, at = from;
        for (float r = from; r <= to; r += 0.02F) {
            float h = Math.abs(field.heightAt(x + directionX * r, z + directionZ * r));
            if (h > best) {
                best = h;
                at = r;
            }
        }
        return new float[] {at, best};
    }

    @Test
    public void testADropSpreadsAsARoundRing() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        field.addImpulse(MIDDLE, MIDDLE, 0.4F, -1F);
        float seconds = 2F;
        run(field, seconds);

        float radii = 0F, lowest = Float.MAX_VALUE, highest = 0F;
        int directions = 8;
        for (int d = 0; d < directions; d++) {
            double angle = Math.PI * 2 * d / directions;
            float[] wave = strongest(field, MIDDLE, MIDDLE, (float) Math.cos(angle), (float) Math.sin(angle), 0.6F, 4F);
            radii += wave[0];
            lowest = Math.min(lowest, wave[1]);
            highest = Math.max(highest, wave[1]);
        }
        float radius = radii / directions;
        // The front has travelled at the wave speed, the same in every direction.
        assertEquals(WakeField.WAVE_SPEED * seconds, radius, 0.45F);
        assertTrue(lowest > highest * 0.75F, "as strong every way: " + lowest + " to " + highest);
    }

    /**
     * @return The half-angle of the wake behind a hull, in degrees, measured at several distances behind it.
     * */
    private static float wakeAngle(WakeField field, float hullX, float hullZ) {
        float total = 0F;
        int samples = 0;
        for (float behind = 1.5F; behind <= 2.5F; behind += 0.5F) {
            float[] left = strongest(field, hullX - behind, hullZ, 0F, 1F, 0.1F, 2.5F);
            float[] right = strongest(field, hullX - behind, hullZ, 0F, -1F, 0.1F, 2.5F);
            assertEquals(left[0], right[0], 0.1F, "symmetric " + behind + " behind");
            total += (float) Math.toDegrees(Math.atan2((left[0] + right[0]) * 0.5F, behind));
            samples++;
        }
        return total / samples;
    }

    @Test
    public void testAMovingHullLeavesAVBehindIt() {
        WakeField field = new WakeField();
        float speed = 3F;
        float[] hull = moveHull(field, MIDDLE, MIDDLE, speed, 0F, 3F, false);

        // A Mach cone, narrower than WAVE_SPEED alone would make it: on the grid, as on real water, short waves
        // travel slower, and a hull the goose's size makes short waves.
        float angle = wakeAngle(field, hull[0], hull[1]);
        float waveSpeed = speed * (float) Math.sin(Math.toRadians(angle));
        assertTrue(angle > 6F && angle < 20F, "half-angle " + angle);
        assertTrue(waveSpeed > 0.4F && waveSpeed <= WakeField.WAVE_SPEED, "spreading at " + waveSpeed);

        // Behind, the arms; ahead, calm water.
        float behind = strongest(field, hull[0] - 2F, hull[1], 0F, 1F, 0.1F, 2.5F)[1];
        float ahead = Math.max(strongest(field, hull[0] + 1F, hull[1], 0F, 1F, 0F, 2F)[1],
                strongest(field, hull[0] + 1.5F, hull[1], 0F, -1F, 0F, 2F)[1]);
        assertTrue(ahead < behind * 0.25F, "ahead " + ahead + ", behind " + behind);
    }

    @Test
    public void testASlowerHullLeavesAWiderV() {
        WakeField fast = new WakeField(), slow = new WakeField();
        float[] fastHull = moveHull(fast, MIDDLE, MIDDLE, 3F, 0F, 3F, false);
        float[] slowHull = moveHull(slow, MIDDLE, MIDDLE, 1.8F, 0F, 4F, false);
        float fastAngle = wakeAngle(fast, fastHull[0], fastHull[1]);
        float slowAngle = wakeAngle(slow, slowHull[0], slowHull[1]);

        assertTrue(slowAngle > fastAngle + 5F, "slow " + slowAngle + ", fast " + fastAngle);
        // A Mach cone: sin(half-angle) * speed is the waves' speed, the same whatever the hull's speed.
        float fastWaves = 3F * (float) Math.sin(Math.toRadians(fastAngle));
        float slowWaves = 1.8F * (float) Math.sin(Math.toRadians(slowAngle));
        assertEquals(fastWaves, slowWaves, 0.12F);
    }

    @Test
    public void testATurnsWakeStaysWhereItWasMade() {
        WakeField field = new WakeField();
        float[] corner = moveHull(field, MIDDLE, MIDDLE, 2.5F, 0F, 2F, false);
        float[] end = moveHull(field, corner[0], corner[1], 0F, 2.5F, 1F, true);

        // The first leg's arms are still beside its path, which the hull has left.
        float[] beside = strongest(field, corner[0] - 2F, corner[1], 0F, -1F, 0.1F, 2F);
        assertTrue(beside[1] > 0.004F, "wake left along the first leg: " + beside[1]);
        // And the new leg has its own, behind the hull.
        float[] behindNow = strongest(field, end[0], end[1] - 1.5F, -1F, 0F, 0.1F, 2F);
        assertTrue(behindNow[1] > 0.004F, "wake behind the second leg: " + behindNow[1]);
    }

    @Test
    public void testScrollingKeepsTheWavesInPlace() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        field.addImpulse(MIDDLE, MIDDLE, 0.4F, -1F);
        run(field, 0.5F);
        float[][] points = {{0.3F, 0.1F}, {-0.2F, 0.4F}, {0.5F, -0.5F}};
        float[] before = new float[points.length];
        for (int i = 0; i < points.length; i++) {
            before[i] = field.heightAt(points[i][0], points[i][1]);
        }
        float originBefore = field.getOriginX();

        // Far enough to scroll, close enough to keep the points on the grid.
        field.follow(3F, 2F, SURFACE);
        assertNotEquals(originBefore, field.getOriginX());
        for (int i = 0; i < points.length; i++) {
            assertEquals(before[i], field.heightAt(points[i][0], points[i][1]), 1e-6F);
        }
    }

    @Test
    public void testWavesDieAwayAndTheFieldGoesQuiet() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        field.addImpulse(MIDDLE, MIDDLE, 0.4F, -1F);
        run(field, 1F);
        assertTrue(field.isActive());
        float early = field.getPeak();
        run(field, 30F);

        assertFalse(field.isActive());
        assertEquals(0F, field.getPeak());
        assertTrue(early > 0.01F);
    }

    @Test
    public void testSlopesFadeOutAtTheEdges() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        // A drop near the grid's -x edge.
        float edge = field.getOriginX() + WakeField.CELL * 4;
        field.addImpulse(edge, MIDDLE, 0.4F, -1F);
        run(field, 0.3F);

        field.addFoam(edge, MIDDLE, 0.4F, 1F);
        float[] texels = new float[WakeField.SIZE * WakeField.SIZE * 4];
        field.writeTexels(texels);
        boolean any = false;
        for (int z = 0; z < WakeField.SIZE; z++) {
            int i = z * WakeField.SIZE;
            for (int channel = 0; channel < 4; channel++) {
                assertEquals(0F, texels[i * 4 + channel], 0F, "channel " + channel);
            }
            any |= texels[(i + WakeField.EDGE) * 4] != 0F;
        }
        assertTrue(any, "slopes show away from the edge");
    }

    @Test
    public void testTexelsHoldSlopesHeightAndFoam() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        field.addDisplacement(MIDDLE, MIDDLE, 1F, 0F, 0.6F, 0.6F, 0.2F);
        field.addFoam(MIDDLE + 1F, MIDDLE, 0.3F, 0.7F);
        float[] texels = new float[WakeField.SIZE * WakeField.SIZE * 4];
        field.writeTexels(texels);

        int middle = WakeField.SIZE / 2;
        int i = middle * WakeField.SIZE + middle;
        assertEquals(field.heightAt(MIDDLE, MIDDLE), texels[i * 4 + 2], 1e-6F, "height");
        assertEquals(0.2F, texels[i * 4 + 2], 0.01F);
        // Rising toward the middle from either side.
        assertTrue(texels[(i - 3) * 4] > 0F && texels[(i + 3) * 4] < 0F, "dh/dx");
        assertTrue(texels[(i - 3 * WakeField.SIZE) * 4 + 1] > 0F, "dh/dz");
        int foamed = i + 8;
        assertEquals(field.foamAt(MIDDLE + 1F, MIDDLE), texels[foamed * 4 + 3], 1e-6F, "foam");
        assertTrue(texels[foamed * 4 + 3] > 0.5F);
    }

    @Test
    public void testSteepWavesFoamAndFoamStaysAndFades() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        // A hard splash: its crests are steep.
        field.addImpulse(MIDDLE, MIDDLE, 0.45F, -2.5F);
        run(field, 0.4F);
        assertTrue(field.getPeakFoam() > 0.1F, "the splash foamed: " + field.getPeakFoam());

        // Gentle waves don't foam.
        WakeField gentle = new WakeField();
        gentle.follow(MIDDLE, MIDDLE, SURFACE);
        gentle.addImpulse(MIDDLE, MIDDLE, 0.45F, -0.2F);
        run(gentle, 1F);
        assertEquals(0F, gentle.getPeakFoam(), 1e-6F);

        // Added foam doesn't spread with the waves: it fades where it is.
        WakeField still = new WakeField();
        still.follow(MIDDLE, MIDDLE, SURFACE);
        still.addFoam(MIDDLE, MIDDLE, 0.3F, 1F);
        float before = still.foamAt(MIDDLE, MIDDLE);
        run(still, 1F);
        assertEquals(before * (float) Math.exp(-WakeField.FOAM_FADE), still.foamAt(MIDDLE, MIDDLE), 0.01F);
        assertEquals(0F, still.foamAt(MIDDLE + 0.6F, MIDDLE), 1e-6F);
        run(still, 20F);
        assertFalse(still.isActive(), "faded away");
    }

    @Test
    public void testOtherWaterStartsAfresh() {
        WakeField field = new WakeField();
        field.follow(MIDDLE, MIDDLE, SURFACE);
        field.addImpulse(MIDDLE, MIDDLE, 0.4F, -1F);
        run(field, 0.2F);
        // A little higher is the same water; a pool well above is not.
        field.follow(MIDDLE, MIDDLE, SURFACE + 0.2F);
        assertTrue(field.isActive());
        field.follow(MIDDLE, MIDDLE, SURFACE + 2F);
        assertFalse(field.isActive());
        assertEquals(SURFACE + 2F, field.getSurface());
        assertEquals(0F, field.heightAt(MIDDLE, MIDDLE));
    }

    @Test
    public void testStaysCalmUnderEndlessDisturbance() {
        WakeField field = new WakeField();
        float x = MIDDLE, z = MIDDLE;
        float speed = 3F, turnRate = 1.2F;
        float previousX = x, previousZ = z, previousAngle = 0F;
        float highest = 0F;
        for (int i = 0; i < Math.round(30F / STEP); i++) {
            float angle = i * STEP * turnRate;
            x += (float) Math.cos(angle) * speed * STEP;
            z += (float) Math.sin(angle) * speed * STEP;
            field.follow(x, z, SURFACE);
            if (i > 0) {
                field.addDisplacement(previousX, previousZ, (float) Math.cos(previousAngle),
                        (float) Math.sin(previousAngle), HALF_LENGTH, HALF_WIDTH, DEPTH);
            }
            field.addDisplacement(x, z, (float) Math.cos(angle), (float) Math.sin(angle), HALF_LENGTH, HALF_WIDTH,
                    -DEPTH);
            previousX = x;
            previousZ = z;
            previousAngle = angle;
            field.step(STEP);
            assertTrue(Float.isFinite(field.getPeak()));
            highest = Math.max(highest, field.getPeak());
        }
        // Circling over its own wake for half a minute, the water stays within a few times the hull's depth.
        assertTrue(highest < DEPTH * 4F, "peak " + highest);
    }
}
