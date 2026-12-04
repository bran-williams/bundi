package com.branwilliams.cubes.lighting;

import static com.branwilliams.bundi.engine.util.PackedLight.*;

/**
 * Spreads and drains light with breadth-first flood fills, one queue pair per channel (sky, red, green, blue), in
 * the manner of the voxel module's {@code LightmapUpdater} but on primitive queues.
 * <br/><br/>
 * <b>Rules.</b> Each channel spreads independently into transparent points and loses one level per step: a neighbor
 * is raised to {@code level - 1} if it is darker than that. Sky light at full strength ({@link
 * com.branwilliams.bundi.engine.util.PackedLight#MAX}) carries straight down without losing a level, so open sky
 * lights everything below it down to the ground, and caves and overhangs fall off from their openings.
 * <br/><br/>
 * <b>Removal</b> drains first: starting from the changed point with its old level, a neighbor that got its light from
 * there (it is darker, or it is the full-sky point directly below a full-sky point) is cleared and drained in turn;
 * a neighbor that is as bright or brighter has its own source, so it is queued to refill the hole. Emitters keep
 * their emission when drained.
 * <br/><br/>
 * Work carries over between calls to {@link #run(long)}, so the engine can run with a time budget.
 */
public class LightEngine {

    private static final int[] DX = {1, -1, 0, 0, 0, 0};

    private static final int[] DY = {0, 0, 1, -1, 0, 0};

    private static final int[] DZ = {0, 0, 0, 0, 1, -1};

    private static final int DOWN = 3;

    /** How many nodes are processed between checks of the deadline. */
    private static final int DEADLINE_CHECK_INTERVAL = 1024;

    private final LightAccess access;

    private final LightQueue[] removals = new LightQueue[CHANNELS];

    private final LightQueue[] additions = new LightQueue[CHANNELS];

    private long processed;

    public LightEngine(LightAccess access) {
        this.access = access;
        for (int c = 0; c < CHANNELS; c++) {
            removals[c] = new LightQueue(1024);
            additions[c] = new LightQueue(4096);
        }
    }

    public LightAccess getAccess() {
        return access;
    }

    /**
     * Queues the point to spread its current level of a channel to its neighbors.
     * */
    public void enqueueAddition(int x, int y, int z, int channel) {
        additions[channel].push(x, y, z, 0);
    }

    /**
     * Queues the point to spread every channel.
     * */
    public void enqueueAddition(int x, int y, int z) {
        for (int c = 0; c < CHANNELS; c++) {
            additions[c].push(x, y, z, 0);
        }
    }

    /**
     * Queues the point to drain the light that spread from its old level of a channel. Set its new level first.
     * */
    public void enqueueRemoval(int x, int y, int z, int channel, int oldLevel) {
        removals[channel].push(x, y, z, oldLevel);
    }

    /**
     * Sets a point's light and queues whatever that changes: a drain for each channel that got darker, and a spread
     * for each channel that is lit.
     * */
    public void changePointLight(int x, int y, int z, int newLight) {
        int oldLight = access.getLight(x, y, z);
        if (oldLight == LightAccess.ABSENT) {
            return;
        }
        access.setLight(x, y, z, newLight);
        for (int c = 0; c < CHANNELS; c++) {
            int oldLevel = get(oldLight, c);
            int newLevel = get(newLight, c);
            if (newLevel < oldLevel) {
                enqueueRemoval(x, y, z, c, oldLevel);
            }
            if (newLevel > 0 && newLevel != oldLevel) {
                enqueueAddition(x, y, z, c);
            }
        }
    }

    /**
     * A point turned solid: it blocks light now, and keeps only its own emission.
     * */
    public void pointBecameOpaque(int x, int y, int z) {
        changePointLight(x, y, z, access.getEmission(x, y, z));
    }

    /**
     * A point turned empty: it loses any emission, and its neighbors' light flows in.
     * */
    public void pointBecameTransparent(int x, int y, int z) {
        changePointLight(x, y, z, 0);
        for (int d = 0; d < 6; d++) {
            enqueueAddition(x + DX[d], y + DY[d], z + DZ[d]);
        }
    }

    /**
     * A solid point's emission changed (its material was painted).
     * */
    public void emissionChanged(int x, int y, int z) {
        if (!access.isTransparent(x, y, z)) {
            changePointLight(x, y, z, access.getEmission(x, y, z));
        }
    }

    /**
     * @return True if any queue has work.
     * */
    public boolean hasWork() {
        for (int c = 0; c < CHANNELS; c++) {
            if (!removals[c].isEmpty() || !additions[c].isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return The number of queued nodes across all channels.
     * */
    public int queuedNodes() {
        int total = 0;
        for (int c = 0; c < CHANNELS; c++) {
            total += removals[c].size() + additions[c].size();
        }
        return total;
    }

    /**
     * @return The number of nodes processed since the engine was created.
     * */
    public long getProcessed() {
        return processed;
    }

    /**
     * Drops all queued work.
     * */
    public void clear() {
        for (int c = 0; c < CHANNELS; c++) {
            removals[c].clear();
            additions[c].clear();
        }
    }

    public void runToCompletion() {
        run(Long.MAX_VALUE);
    }

    /**
     * Processes queued work until there is none or {@link System#nanoTime()} passes the deadline. Removals run before
     * additions, since draining queues refills.
     *
     * @return True if all work is done.
     * */
    public boolean run(long deadlineNanos) {
        while (hasWork()) {
            for (int c = 0; c < CHANNELS; c++) {
                if (!drain(c, deadlineNanos)) {
                    return false;
                }
            }
            for (int c = 0; c < CHANNELS; c++) {
                if (!spread(c, deadlineNanos)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean pastDeadline(long deadlineNanos) {
        return ++processed % DEADLINE_CHECK_INTERVAL == 0 && deadlineNanos != Long.MAX_VALUE
                && System.nanoTime() > deadlineNanos;
    }

    private boolean drain(int channel, long deadlineNanos) {
        LightQueue queue = removals[channel];
        LightQueue refill = additions[channel];
        while (!queue.isEmpty()) {
            if (pastDeadline(deadlineNanos)) {
                return false;
            }
            long position = queue.peekPosition();
            int oldLevel = queue.peekLevel();
            queue.pop();
            int x = LightQueue.unpackX(position);
            int y = LightQueue.unpackY(position);
            int z = LightQueue.unpackZ(position);

            for (int d = 0; d < 6; d++) {
                int nx = x + DX[d], ny = y + DY[d], nz = z + DZ[d];
                int neighborLight = access.getLight(nx, ny, nz);
                if (neighborLight == LightAccess.ABSENT) {
                    continue;
                }
                int neighborLevel = get(neighborLight, channel);
                if (neighborLevel == 0) {
                    continue;
                }
                boolean fedByThisPoint = neighborLevel < oldLevel
                        || (channel == SKY && d == DOWN && oldLevel == MAX && neighborLevel == MAX);
                if (fedByThisPoint) {
                    int kept = channel == SKY ? 0 : get(access.getEmission(nx, ny, nz), channel);
                    access.setLight(nx, ny, nz, with(neighborLight, channel, kept));
                    queue.push(nx, ny, nz, neighborLevel);
                    if (kept > 0) {
                        refill.push(nx, ny, nz, 0);
                    }
                } else {
                    // As bright or brighter: it has its own source, which refills the hole.
                    refill.push(nx, ny, nz, 0);
                }
            }
        }
        return true;
    }

    private boolean spread(int channel, long deadlineNanos) {
        LightQueue queue = additions[channel];
        while (!queue.isEmpty()) {
            if (!removals[channel].isEmpty()) {
                // A drain was queued by the caller between runs; drain first.
                return true;
            }
            if (pastDeadline(deadlineNanos)) {
                return false;
            }
            long position = queue.peekPosition();
            queue.pop();
            int x = LightQueue.unpackX(position);
            int y = LightQueue.unpackY(position);
            int z = LightQueue.unpackZ(position);

            int light = access.getLight(x, y, z);
            if (light == LightAccess.ABSENT) {
                continue;
            }
            int level = get(light, channel);
            if (level <= 1) {
                continue;
            }
            for (int d = 0; d < 6; d++) {
                int nx = x + DX[d], ny = y + DY[d], nz = z + DZ[d];
                int spreadLevel = channel == SKY && d == DOWN && level == MAX ? MAX : level - 1;
                int neighborLight = access.getLight(nx, ny, nz);
                if (neighborLight == LightAccess.ABSENT || get(neighborLight, channel) >= spreadLevel
                        || !access.isTransparent(nx, ny, nz)) {
                    continue;
                }
                access.setLight(nx, ny, nz, with(neighborLight, channel, spreadLevel));
                queue.push(nx, ny, nz, 0);
            }
        }
        return true;
    }
}
