package com.branwilliams.cubes.player;

import com.branwilliams.cubes.water.WakeField;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class PlayerWakeTest {

    private static final float STEP = Player.STEP;

    /** Ground at y = 2, water up to 6.5. */
    private static FieldCollisionWorld lake() {
        return new FieldCollisionWorld((x, y, z) -> 2F - y).withWaterSurface(6.5F);
    }

    /**
     * A body, its wake and the water's field, stepped together.
     */
    private static final class Swimmer {
        final FieldCollisionWorld world;
        final PlayerBody body = new PlayerBody();
        final PlayerWake wake = new PlayerWake();
        final WakeField field = new WakeField();
        final PlayerInput input = new PlayerInput();
        /** The highest wave since the last {@link #resetPeak()}. */
        float peak;

        Swimmer(FieldCollisionWorld world, float x, float y, float z) {
            this.world = world;
            body.setPosition(x, y, z);
        }

        Swimmer run(float seconds) {
            for (int i = 0; i < Math.round(seconds / STEP); i++) {
                body.step(world, input, STEP);
                wake.step(body, field, STEP);
                peak = Math.max(peak, field.getPeak());
            }
            return this;
        }

        Swimmer resetPeak() {
            peak = 0F;
            return this;
        }

        /** The strongest wave in a box, relative to the body: forward along +Z. */
        float strongest(float fromSide, float toSide, float fromAhead, float toAhead) {
            float best = 0F;
            float x = body.getPosition().x, z = body.getPosition().z;
            for (float side = fromSide; side <= toSide; side += 0.05F) {
                for (float ahead = fromAhead; ahead <= toAhead; ahead += 0.05F) {
                    best = Math.max(best, Math.abs(field.heightAt(x + side, z + ahead)));
                }
            }
            return best;
        }
    }

    @Test
    public void testLandingMakesRings() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 12F, 8.6F).run(1.6F);

        assertTrue(swimmer.field.isActive());
        assertEquals(6.5F, swimmer.field.getSurface(), 1e-4F);
        // Rings: as strong to each side as ahead and behind (the hull is longer than it is wide, so roughly).
        float x = swimmer.body.getPosition().x, z = swimmer.body.getPosition().z;
        float[] strongest = new float[4];
        float[][] directions = {{1F, 0F}, {-1F, 0F}, {0F, 1F}, {0F, -1F}};
        for (int d = 0; d < 4; d++) {
            for (float r = 0.8F; r <= 3F; r += 0.02F) {
                strongest[d] = Math.max(strongest[d], Math.abs(swimmer.field.heightAt(x + directions[d][0] * r,
                        z + directions[d][1] * r)));
            }
        }
        float low = Math.min(Math.min(strongest[0], strongest[1]), Math.min(strongest[2], strongest[3]));
        float high = Math.max(Math.max(strongest[0], strongest[1]), Math.max(strongest[2], strongest[3]));
        assertTrue(low > 0.02F, "a splash: " + low);
        assertTrue(low > high * 0.6F, "round: " + low + " to " + high);
    }

    @Test
    public void testHigherLandingsSplashHarder() {
        float low = new Swimmer(lake(), 8.3F, 7.5F, 8.6F).run(2F).peak;
        float high = new Swimmer(lake(), 8.3F, 12F, 8.6F).run(2.5F).peak;
        assertTrue(high > low * 1.3F, "from 12: " + high + ", from 7.5: " + low);
    }

    @Test
    public void testSwimmingLeavesAWakeBehindNotAhead() {
        for (boolean sprint : new boolean[] {false, true}) {
            Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(10F);
            swimmer.input.moveZ = 1F;
            swimmer.input.sprint = sprint;
            swimmer.run(3F);

            float behind = swimmer.strongest(-2.5F, 2.5F, -3F, -1F);
            float ahead = swimmer.strongest(-2.5F, 2.5F, 1F, 2.5F);
            assertTrue(behind > 0.01F, "a wake: " + behind + (sprint ? " sprinting" : ""));
            assertTrue(ahead < behind * 0.3F, "ahead " + ahead + ", behind " + behind + (sprint ? " sprinting" : ""));
        }
    }

    @Test
    public void testSprintingLeavesAFoamTrailBehind() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(10F);
        swimmer.input.moveZ = 1F;
        swimmer.input.sprint = true;
        swimmer.run(3F);

        float x = swimmer.body.getPosition().x, z = swimmer.body.getPosition().z;
        float behind = 0F, ahead = 0F;
        for (float back = 0.5F; back <= 3F; back += 0.05F) {
            behind = Math.max(behind, swimmer.field.foamAt(x, z - back));
            ahead = Math.max(ahead, swimmer.field.foamAt(x, z + back + 0.5F));
        }
        assertTrue(behind > 0.2F, "a trail: " + behind);
        assertEquals(0F, ahead, 1e-4F, "none ahead");
    }

    @Test
    public void testAHardLandingFoams() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 12F, 8.6F).run(1.4F);
        assertTrue(swimmer.field.foamAt(8.3F, 8.6F) > 0.4F, "foam " + swimmer.field.foamAt(8.3F, 8.6F));
    }

    @Test
    public void testFloatingStillMakesNoFoam() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(4F);
        // Long after settling in, calm water: no foam.
        swimmer.run(10F);
        assertEquals(0F, swimmer.field.getPeakFoam(), 1e-3F);
    }

    @Test
    public void testFloatingStillMakesFaintWaves() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(10F);
        float peak = 0F;
        for (int i = 0; i < 300; i++) {
            swimmer.run(STEP);
            peak = Math.max(peak, swimmer.field.getPeak());
        }
        assertTrue(swimmer.field.isActive(), "the feet keep paddling");
        assertTrue(peak > 0.002F && peak < 0.04F, "faint: " + peak);
    }

    @Test
    public void testDryLandMakesNoWaves() {
        Swimmer walker = new Swimmer(new FieldCollisionWorld((x, y, z) -> 3.4F - y), 8.3F, 6F, 8.6F);
        walker.input.moveX = 1F;
        walker.input.jump = true;
        walker.run(3F);
        assertFalse(walker.field.isActive());
    }

    @Test
    public void testJumpingOutLeavesWaves() {
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(10F).resetPeak().run(1F);
        float floating = swimmer.peak;
        swimmer.input.jump = true;
        swimmer.resetPeak().run(0.3F);
        assertEquals(PlayerBody.MovementState.AIRBORNE, swimmer.body.getState());
        assertTrue(swimmer.peak > floating * 2F, "floating " + floating + ", leaving " + swimmer.peak);
    }

    @Test
    public void testWadingLeavesAFainterWakeThanSwimming() {
        Swimmer wader = new Swimmer(new FieldCollisionWorld((x, y, z) -> 3.4F - y).withWaterSurface(3.55F),
                8.3F, 3.71F, 8.6F).run(1F);
        wader.input.moveZ = 1F;
        wader.run(2F);
        Swimmer swimmer = new Swimmer(lake(), 8.3F, 7F, 8.6F).run(10F);
        swimmer.input.moveZ = 1F;
        swimmer.run(2F);

        float wading = wader.strongest(-2.5F, 2.5F, -3F, -1F);
        float swimming = swimmer.strongest(-2.5F, 2.5F, -3F, -1F);
        assertTrue(wading > 0.002F, "wading makes a wake: " + wading);
        assertTrue(wading < swimming, "wading " + wading + ", swimming " + swimming);
    }
}
