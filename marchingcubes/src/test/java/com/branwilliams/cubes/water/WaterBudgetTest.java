package com.branwilliams.cubes.water;

import org.junit.jupiter.api.Test;

import static com.branwilliams.cubes.water.WaterBudget.*;
import static org.junit.jupiter.api.Assertions.*;

public class WaterBudgetTest {

    /** A 144 Hz frame. */
    private static final long TARGET = 6_944_000L;

    @Test
    public void testItStaysAtTheBaseWhenTheSimulationKeepsUp() {
        WaterBudget budget = new WaterBudget();
        for (int frame = 0; frame < 10; frame++) {
            assertEquals(BASE_NANOS, budget.update(TARGET, TARGET, 2_000_000L, 1_000_000L, false));
        }
    }

    @Test
    public void testItUsesTheSpareTimeWhenBehind() {
        WaterBudget budget = new WaterBudget();
        // 3 ms of other work in a 6.9 ms frame: up to 6.9 - 3 - 1 = 2.9 ms for the water.
        long next = budget.update(TARGET, TARGET, 4_500_000L, 1_500_000L, true);
        assertEquals(TARGET - 3_000_000L - MARGIN_NANOS, next);
        // Very little other work: capped at 4 ms.
        assertEquals(MAX_NANOS, budget.update(TARGET, TARGET, 1_600_000L, 1_500_000L, true));
        // A busy frame leaves no spare: back to the base.
        assertEquals(BASE_NANOS, budget.update(TARGET, TARGET, 7_000_000L, 1_000_000L, true));
    }

    @Test
    public void testItStepsDownOnceCaughtUp() {
        WaterBudget budget = new WaterBudget();
        budget.update(TARGET, TARGET, 1_600_000L, 1_500_000L, true);
        assertEquals(MAX_NANOS, budget.getBudgetNanos());
        assertEquals(MAX_NANOS - STEP_DOWN_NANOS, budget.update(TARGET, TARGET, 1_600_000L, 1_500_000L, false));
    }

    @Test
    public void testAnOverrunFrameDropsItToTheBase() {
        WaterBudget budget = new WaterBudget();
        budget.update(TARGET, TARGET, 1_600_000L, 1_500_000L, true);
        assertEquals(BASE_NANOS, budget.update(TARGET, TARGET * 2, 1_600_000L, 1_500_000L, true));
    }
}
