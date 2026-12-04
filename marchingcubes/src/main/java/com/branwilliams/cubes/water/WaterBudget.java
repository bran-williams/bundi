package com.branwilliams.cubes.water;

/**
 * How long the water simulation may run each frame. The base budget is 1.5 ms. When the simulation falls behind (a
 * tick is still unfinished when the next one is due), it may use the frame's spare time, up to 4 ms, keeping a
 * millisecond in hand. When it keeps up, the budget steps back down. A frame that overran its target drops it to the
 * base at once: the GPU can be what's slow, and its time doesn't show in the frame's work.
 */
public final class WaterBudget {

    public static final long BASE_NANOS = 1_500_000L;

    public static final long MAX_NANOS = 4_000_000L;

    /** Spare time kept in hand when the budget grows. */
    public static final long MARGIN_NANOS = 1_000_000L;

    /** How much the budget falls per frame once the simulation keeps up. */
    public static final long STEP_DOWN_NANOS = 250_000L;

    /** A frame longer than its target by this factor counts as overrun. */
    private static final double OVERRUN = 1.2;

    private long budgetNanos = BASE_NANOS;

    /**
     * Updates the budget after a frame.
     *
     * @param targetNanos The frame time aimed for (the monitor's refresh interval).
     * @param frameNanos How long the last frame took, all told.
     * @param workNanos How much of it was the frame's own work (before the buffer swap).
     * @param waterNanos How much of that work was the water simulation.
     * @param behind True if the simulation has a tick overdue.
     * @return The budget for the next frame.
     * */
    public long update(long targetNanos, long frameNanos, long workNanos, long waterNanos, boolean behind) {
        if (frameNanos > targetNanos * OVERRUN) {
            budgetNanos = BASE_NANOS;
        } else if (behind) {
            long otherWork = Math.max(0, workNanos - waterNanos);
            long spare = targetNanos - otherWork - MARGIN_NANOS;
            budgetNanos = Math.max(BASE_NANOS, Math.min(MAX_NANOS, spare));
        } else {
            budgetNanos = Math.max(BASE_NANOS, budgetNanos - STEP_DOWN_NANOS);
        }
        return budgetNanos;
    }

    public long getBudgetNanos() {
        return budgetNanos;
    }
}
