package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.GridKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.LongConsumer;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * Moves water between empty grid points with a mass-conserving cellular automaton, in the manner of the light
 * engine: only active points are processed, settled water costs nothing, and the work runs on the main thread with a
 * time budget that carries over between frames.
 * <br/><br/>
 * <b>A tick</b> (20 a second) reads every active point's neighborhood as it was when the tick began, adds the moves up
 * per point, and applies them all at the end. So the result doesn't depend on the order points are processed in, and
 * integer amounts keep the total exact. A tick may span several frames; the world's water doesn't change until it
 * finishes.
 * <br/><br/>
 * <b>Rules</b> for a point holding water, in order, each limited to what is left:
 * <ol>
 *     <li><b>Fall:</b> into the open point below. If it holds less than half a cell, everything that fits falls at
 *     once, so falling water moves a cell per tick as a packet. Otherwise the flow is damped as below.</li>
 *     <li><b>Diagonal step down:</b> only when the point below is ground. Into a point one step over and one down,
 *     when the point beside is ground too but the face between them is open (see
 *     {@link WaterAccess#isFaceOpen}): the smooth terrain shows a gap the six neighbors miss. Decided as a fall,
 *     shared among the open targets.</li>
 *     <li><b>Sideways,</b> only for supported water (the point below is ground or holds at least half a cell), from
 *     what is left. A neighbor over open space can't hold water: it takes up to half the difference, shared among
 *     such neighbors (a spill). Other neighbors take a tenth of the difference each, but water thinner than
 *     {@link #SPREAD_MIN} doesn't spread onto a dry one: trickles stay rivulets and puddles hold together.</li>
 *     <li><b>Up:</b> only compressed water moves up: water under water may hold a little more than a full cell, and
 *     the excess rises. That is what lets water in connected vessels settle at one level.</li>
 *     <li><b>Dry out:</b> isolated films.</li>
 * </ol>
 * Every flow is damped: every point updates at once from the same state, and moving the whole difference would
 * overshoot, so neighbors would trade water back and forth forever. A point gives each of its four sides a tenth of
 * the difference (half of what would even the pair out, shared four ways), falling water half of what would even the
 * pair out, and compressed points a quarter of it, since a point inside a column trades with the points above and
 * below it at once. With those, an alternating pattern shrinks every tick. (Damping only the bigger flows isn't
 * enough: the small ones overshoot and grow until they are big enough to be damped, and the water never settles.)
 * <br/><br/>
 * Sideways differences under {@link #MIN_SIDE_DIFFERENCE} don't move, so wide still water stops instead of trading
 * single units forever. The level it leaves is uneven by a fraction of a percent of a cell.
 * <br/><br/>
 * Amounts too small to move ({@link #DRY_AMOUNT}) evaporate when nothing else happens to them, so thin films don't
 * creep forever. Water is otherwise only lost when terrain seals it in with nowhere to go, or (never expected) when a
 * point would pass the storage limit. Every loss is counted, so
 * {@code total = initial + poured - drained - evaporated - sealed - overflow} holds exactly.
 */
public class WaterSimulation {

    /** How much more than a full cell a point may hold per full cell above it. */
    public static final int COMPRESSION = WATER_FULL / 50;

    /** Amounts at or below this evaporate when they can't move. */
    public static final int DRY_AMOUNT = WATER_FULL / 256;

    /** Sideways differences smaller than this don't flow. */
    public static final int MIN_SIDE_DIFFERENCE = 10;

    /**
     * Water thinner than this doesn't spread sideways onto a dry point (it still spills downhill, and joins wet
     * neighbors): trickles stay narrow rivulets and puddles stop spreading, as surface tension holds them.
     * */
    public static final int SPREAD_MIN = WATER_FULL / 8;

    public static final double DEFAULT_TICK_SECONDS = 1.0 / 20.0;

    private static final int[] SIDE_X = {1, -1, 0, 0};

    private static final int[] SIDE_Z = {0, 0, 1, -1};

    /** How many points are processed between checks of the deadline. */
    private static final int DEADLINE_CHECK_INTERVAL = 256;

    private static final int MAX_SPLASHES = 16;

    /** How many open points pushed-out water may search for room. */
    private static final int DISPLACE_SEARCH = 64;

    /** How far a displaced point may be filled past its rest amount; the excess rises on the following ticks. */
    private static final int DISPLACE_SLACK = WATER_FULL;

    /** The most a point can store. */
    public static final int MAX_AMOUNT = Short.MAX_VALUE;

    private static final Logger LOG = LoggerFactory.getLogger(WaterSimulation.class);

    private final WaterAccess access;

    /** Springs: points refilled to a full cell at the end of every tick, packed by {@link GridKey}. */
    private final java.util.Set<Long> springs = new java.util.LinkedHashSet<>();

    /** Velocities and impacts, for drawing. */
    private final WaterMotion motion = new WaterMotion();

    private final WaterMotion.Listener motionListener;

    /** Points to process in the next tick. */
    private LongIntMap active = new LongIntMap(1024);

    /** The points being processed in the current tick. */
    private long[] current = new long[1024];

    private int currentSize;

    private int cursor;

    private boolean ticking;

    /** The net change per point in the current tick. */
    private final LongIntMap deltas = new LongIntMap(1024);

    private double secondsPerTick = DEFAULT_TICK_SECONDS;

    private double accumulated;

    private long ticks;

    private long evaporated;

    private long sealed;

    private long overflow;

    private long poured;

    private long drained;

    private boolean overflowLogged;

    private int lastTickPoints;

    /** Time spent on the tick in progress (it may span frames). */
    private long currentTickNanos;

    /** Processing time per point, smoothed over ticks. */
    private double nanosPerPoint;

    /** When the last ticks finished (System.nanoTime), for the tick rate. */
    private final long[] tickFinishes = new long[64];

    private int tickFinishCursor;

    /** Where falling water landed on water during the last tick (the strongest), packed by {@link GridKey}. */
    private final long[] splashKeys = new long[MAX_SPLASHES];

    /** How much water landed at each splash. */
    private final int[] splashFlows = new int[MAX_SPLASHES];

    private int splashCount;

    /** The smallest flow that counts as a splash. */
    public static final int MIN_SPLASH_FLOW = WATER_FULL / 32;

    public WaterSimulation(WaterAccess access) {
        this.access = access;
        this.motionListener = new WaterMotion.Listener() {
            @Override
            public void moving(int x, int y, int z) {
                access.waterMoving(x, y, z);
            }

            @Override
            public void stopped(int x, int y, int z) {
                access.waterStopped(x, y, z);
            }
        };
    }

    // --- Waking

    /**
     * Queues a point to be processed in the next tick.
     * */
    public void wake(int x, int y, int z) {
        if (y >= 0) {
            active.addKey(GridKey.pack(x, y, z));
        }
    }

    /**
     * Queues a point and its six neighbors.
     * */
    public void wakeAround(int x, int y, int z) {
        wake(x, y, z);
        wake(x + 1, y, z);
        wake(x - 1, y, z);
        wake(x, y + 1, z);
        wake(x, y - 1, z);
        wake(x, y, z + 1);
        wake(x, y, z - 1);
    }

    /**
     * @return True if the water at a point would move if it were processed. Used to wake only what matters when
     * columns load.
     * */
    public boolean couldMove(int x, int y, int z) {
        int amount = access.getWater(x, y, z);
        if (amount <= 0) {
            return false;
        }
        // The same tests as the rules (computeMoves), without moving anything.
        boolean belowOpen = y > 0 && access.isOpen(x, y - 1, z);
        int below = belowOpen ? access.getWater(x, y - 1, z) : 0;
        if (belowOpen && fallFlow(amount, below) > 0) {
            return true;
        }
        if (y > 0 && !belowOpen) {
            for (int side = 0; side < 4; side++) {
                if (isDiagonalTarget(x, y, z, SIDE_X[side], SIDE_Z[side])
                        && fallFlow(amount, access.getWater(x + SIDE_X[side], y - 1, z + SIDE_Z[side])) > 0) {
                    return true;
                }
            }
        }
        if (!belowOpen || below >= WATER_FULL / 2) {
            float ground = amount < WATER_FULL / 2 ? access.groundHeight(x, y, z) : Float.NaN;
            int spills = 0;
            for (int side = 0; side < 4; side++) {
                int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
                if (access.isOpen(nx, y, nz) && (isSpill(nx, y, nz) || isDownhill(ground, nx, y, nz))) {
                    spills++;
                }
            }
            for (int side = 0; side < 4; side++) {
                int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
                if (!access.isOpen(nx, y, nz)) {
                    continue;
                }
                int neighbor = access.getWater(nx, y, nz);
                boolean spill = isSpill(nx, y, nz) || isDownhill(ground, nx, y, nz);
                if (!spill && neighbor <= 0 && amount < spreadThreshold(spills)) {
                    continue;
                }
                int flow = spill ? spillFlow(amount, neighbor, spills) : sideFlow(amount, neighbor);
                if (flow > 0) {
                    return true;
                }
            }
        }
        return access.isOpen(x, y + 1, z) && upFlow(amount, access.getWater(x, y + 1, z)) > 0;
    }

    // --- Edits

    /**
     * A point turned solid or empty. A point that turned solid pushes its water to the open point above it (or
     * beside it); one that turned empty lets water flow in.
     * */
    public void opacityChanged(int x, int y, int z, boolean solid) {
        if (solid) {
            int amount = access.getWater(x, y, z);
            if (amount > 0) {
                access.setWater(x, y, z, 0);
                displace(x, y, z, amount);
            }
        }
        wakeAround(x, y, z);
    }

    private static final int[][] DISPLACE_ORDER = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};

    /**
     * Puts water that was pushed out of a point into the open points around it: a breadth-first search, the point
     * above first, then the sides, then below. Each point takes up to its rest amount for its depth plus a cell of
     * slack (the excess rises on the following ticks). Whatever finds no room within the search is counted as sealed.
     * */
    private void displace(int x, int y, int z, int amount) {
        LongIntMap visited = new LongIntMap(DISPLACE_SEARCH * 2);
        long[] queue = new long[DISPLACE_SEARCH * 6 + 6];
        int head = 0, tail = 0;
        visited.addKey(GridKey.pack(x, y, z));
        queue[tail++] = GridKey.pack(x, y, z);
        int searched = 0;
        while (head < tail && amount > 0 && searched < DISPLACE_SEARCH) {
            long key = queue[head++];
            int px = GridKey.x(key), py = GridKey.y(key), pz = GridKey.z(key);
            for (int[] step : DISPLACE_ORDER) {
                int tx = px + step[0], ty = py + step[1], tz = pz + step[2];
                if (ty < 0 || !access.isOpen(tx, ty, tz)) {
                    continue;
                }
                long target = GridKey.pack(tx, ty, tz);
                if (!visited.addKey(target)) {
                    continue;
                }
                searched++;
                int existing = access.getWater(tx, ty, tz);
                int room = Math.min(MAX_AMOUNT, restAmount(tx, ty, tz) + DISPLACE_SLACK) - existing;
                if (room > 0) {
                    int placed = Math.min(room, amount);
                    access.setWater(tx, ty, tz, existing + placed);
                    wakeAround(tx, ty, tz);
                    amount -= placed;
                    if (amount == 0) {
                        return;
                    }
                }
                if (tail < queue.length) {
                    queue[tail++] = target;
                }
                if (searched >= DISPLACE_SEARCH) {
                    break;
                }
            }
        }
        // Sealed in: no room nearby.
        sealed += amount;
    }

    /**
     * @return What an open point holds at rest under the water directly above it: a full cell plus the compression of
     * each wet point above.
     * */
    int restAmount(int x, int y, int z) {
        int depth = 0;
        while (depth < 256 && access.getWater(x, y + depth + 1, z) > 0) {
            depth++;
        }
        return WATER_FULL + depth * COMPRESSION;
    }

    /**
     * Adds water to an open point, up to a full cell.
     *
     * @return The amount added.
     * */
    public int pour(int x, int y, int z, int amount) {
        if (!access.isOpen(x, y, z)) {
            return 0;
        }
        int existing = access.getWater(x, y, z);
        int added = Math.max(0, Math.min(amount, WATER_FULL - existing));
        if (added > 0) {
            access.setWater(x, y, z, existing + added);
            wakeAround(x, y, z);
            poured += added;
        }
        return added;
    }

    /**
     * Removes water from a point.
     *
     * @return The amount removed.
     * */
    public int drain(int x, int y, int z, int amount) {
        int existing = access.getWater(x, y, z);
        int removed = Math.max(0, Math.min(amount, existing));
        if (removed > 0) {
            access.setWater(x, y, z, existing - removed);
            wakeAround(x, y, z);
            drained += removed;
        }
        return removed;
    }

    // --- Springs

    /**
     * Makes a point a spring: from the next tick on, it is refilled to a full cell at the end of every tick (what it
     * adds counts as poured).
     * */
    public void addSpring(int x, int y, int z) {
        springs.add(GridKey.pack(x, y, z));
        wakeAround(x, y, z);
    }

    public void removeSpring(int x, int y, int z) {
        springs.remove(GridKey.pack(x, y, z));
    }

    public boolean isSpring(int x, int y, int z) {
        return springs.contains(GridKey.pack(x, y, z));
    }

    public int getSpringCount() {
        return springs.size();
    }

    private void refillSprings() {
        for (long key : springs) {
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            int existing = access.getWater(x, y, z);
            if (existing == WaterAccess.ABSENT || existing >= WATER_FULL || !access.isOpen(x, y, z)) {
                continue;
            }
            access.setWater(x, y, z, WATER_FULL);
            poured += WATER_FULL - existing;
            wakeAround(x, y, z);
        }
    }

    // --- Running

    /**
     * Advances the simulation by real time, running as many ticks as are due, for up to the budget.
     *
     * @return True if no tick is left unfinished.
     * */
    public boolean update(double deltaSeconds, long budgetNanos) {
        // Never fall more than two ticks behind: a slow frame shouldn't cause a burst of catching up.
        accumulated = Math.min(accumulated + deltaSeconds, secondsPerTick * 2);
        long deadline = System.nanoTime() + budgetNanos;
        while (true) {
            if (!ticking) {
                if (accumulated < secondsPerTick) {
                    return true;
                }
                accumulated -= secondsPerTick;
                startTick();
            }
            if (!process(deadline)) {
                return false;
            }
            finishTick();
        }
    }

    /**
     * Runs one whole tick, however long it takes. For tests and tools.
     * */
    public void tick() {
        if (!ticking) {
            startTick();
        }
        process(Long.MAX_VALUE);
        finishTick();
    }

    /**
     * Processes some of a tick's points and stops, as a frame whose budget ran out would. For tests.
     * */
    void tickPartly(int points) {
        if (!ticking) {
            startTick();
        }
        int end = Math.min(currentSize, cursor + points);
        while (cursor < end) {
            computeMoves(current[cursor++]);
        }
    }

    /**
     * Finishes a tick in progress now, however long it takes. Called before a column leaves the world: a tick's moves
     * are applied together at its end, and moves into or out of a column that left would otherwise be lost or
     * duplicated.
     * */
    public void completeTick() {
        if (ticking) {
            process(Long.MAX_VALUE);
            finishTick();
        }
    }

    /**
     * Runs ticks until nothing is active, up to a limit.
     *
     * @return The number of ticks run.
     * */
    public int runUntilSettled(int maxTicks) {
        int count = 0;
        while ((ticking || active.size() > 0) && count < maxTicks) {
            tick();
            count++;
        }
        return count;
    }

    private void startTick() {
        currentSize = active.size();
        if (current.length < currentSize) {
            current = new long[Integer.highestOneBit(currentSize) << 1];
        }
        for (int i = 0; i < currentSize; i++) {
            current[i] = active.keyAt(i);
        }
        active.clear();
        deltas.clear();
        splashCount = 0;
        cursor = 0;
        ticking = true;
    }

    private boolean process(long deadline) {
        long start = System.nanoTime();
        try {
            while (cursor < currentSize) {
                if (cursor % DEADLINE_CHECK_INTERVAL == 0 && deadline != Long.MAX_VALUE
                        && System.nanoTime() > deadline) {
                    return false;
                }
                computeMoves(current[cursor++]);
            }
            return true;
        } finally {
            currentTickNanos += System.nanoTime() - start;
        }
    }

    /**
     * @return How much of a total amount shared by two stacked points the lower one should hold: everything up to a
     * full cell, then a little more than the upper one (compression).
     * */
    static int stableLower(int total) {
        if (total <= WATER_FULL) {
            return WATER_FULL;
        }
        if (total < 2 * WATER_FULL + COMPRESSION) {
            return (int) (((long) WATER_FULL * WATER_FULL + (long) total * COMPRESSION) / (WATER_FULL + COMPRESSION));
        }
        return (total + COMPRESSION) / 2;
    }

    private void computeMoves(long key) {
        int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
        int amount = access.getWater(x, y, z);
        if (amount <= 0) {
            return;
        }
        int remaining = amount;
        boolean moved = false;

        // 1. Fall.
        boolean belowOpen = y > 0 && access.isOpen(x, y - 1, z);
        int below = belowOpen ? access.getWater(x, y - 1, z) : 0;
        int movedX = 0, movedDown = 0, movedZ = 0;
        if (belowOpen) {
            int flow = Math.min(remaining, fallFlow(remaining, below));
            if (flow > 0) {
                move(key, x, y - 1, z, flow);
                remaining -= flow;
                moved = true;
                movedDown += flow;
                if (isLanding(x, y - 1, z, below, flow)) {
                    splash(x, y - 1, z, flow);
                }
            }
        }

        // 2. Diagonal steps down, out of pockets the six neighbors would trap water in.
        if (y > 0 && !belowOpen && remaining > 0) {
            int targets = 0;
            for (int side = 0; side < 4; side++) {
                if (isDiagonalTarget(x, y, z, SIDE_X[side], SIDE_Z[side])) {
                    targets++;
                }
            }
            if (targets > 0) {
                int share = remaining / targets;
                for (int side = 0; side < 4 && share > 0; side++) {
                    int tx = x + SIDE_X[side], tz = z + SIDE_Z[side];
                    if (!isDiagonalTarget(x, y, z, SIDE_X[side], SIDE_Z[side])) {
                        continue;
                    }
                    int target = access.getWater(tx, y - 1, tz);
                    int flow = Math.min(share, fallFlow(share, target));
                    if (flow > 0) {
                        move(key, tx, y - 1, tz, flow);
                        remaining -= flow;
                        moved = true;
                        movedDown += flow;
                        movedX += flow * SIDE_X[side];
                        movedZ += flow * SIDE_Z[side];
                        if (isLanding(tx, y - 1, tz, target, flow)) {
                            splash(tx, y - 1, tz, flow);
                        }
                    }
                }
            }
        }

        // 3. Sideways, only for supported water: water in free fall doesn't spread.
        if (remaining > 0 && (!belowOpen || below >= WATER_FULL / 2)) {
            int left = remaining;
            float ground = left < WATER_FULL / 2 ? access.groundHeight(x, y, z) : Float.NaN;
            int spills = 0;
            for (int side = 0; side < 4; side++) {
                int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
                if (access.isOpen(nx, y, nz) && (isSpill(nx, y, nz) || isDownhill(ground, nx, y, nz))) {
                    spills++;
                }
            }
            for (int side = 0; side < 4 && remaining > 0; side++) {
                int nx = x + SIDE_X[side], nz = z + SIDE_Z[side];
                if (!access.isOpen(nx, y, nz)) {
                    continue;
                }
                int neighbor = access.getWater(nx, y, nz);
                boolean spill = isSpill(nx, y, nz) || isDownhill(ground, nx, y, nz);
                if (!spill && neighbor <= 0 && left < spreadThreshold(spills)) {
                    // Too thin to spread onto dry ground that isn't downhill.
                    continue;
                }
                int flow = spill ? spillFlow(left, neighbor, spills) : sideFlow(left, neighbor);
                flow = Math.min(remaining, flow);
                if (flow > 0) {
                    move(key, nx, y, nz, flow);
                    remaining -= flow;
                    moved = true;
                    movedX += flow * SIDE_X[side];
                    movedZ += flow * SIDE_Z[side];
                }
            }
        }

        // 4. Up: only compressed water.
        if (access.isOpen(x, y + 1, z)) {
            int flow = upFlow(remaining, access.getWater(x, y + 1, z));
            if (flow > 0) {
                move(key, x, y + 1, z, flow);
                remaining -= flow;
                moved = true;
                movedDown -= flow;
            }
        }
        if (moved) {
            motion.sample(key, amount, movedX, movedDown, movedZ, 1.0 / secondsPerTick);
        }

        // 5. Dry out.
        if (!moved && amount <= DRY_AMOUNT && isIsolatedFilm(x, y, z, amount)) {
            deltas.add(key, -amount);
            evaporated += amount;
        }
    }

    /**
     * @return True if water can step from a point one over (dx, dz) and one down: the point below the source and the
     * point beside it are ground, the target is open, and the face between them is open.
     * */
    private boolean isDiagonalTarget(int x, int y, int z, int dx, int dz) {
        return access.isOpen(x + dx, y - 1, z + dz) && !access.isOpen(x + dx, y, z + dz)
                && access.isFaceOpen(x, y, z, dx, dz);
    }

    /**
     * @return How much water a point needs to spread onto a dry neighbor that isn't downhill: {@link #SPREAD_MIN},
     * or half a cell if it has somewhere downhill to go (water runs downhill first, and spreads sideways only when
     * the channel overflows), so a trickle stays a rivulet instead of fanning out.
     * */
    private static int spreadThreshold(int outlets) {
        return outlets > 0 ? WATER_FULL / 2 : SPREAD_MIN;
    }

    /** How much lower a neighbor's ground must be for thin water to run onto it, in cells. */
    private static final float DOWNHILL = 0.05F;

    /**
     * @return True if shallow water at a point whose ground is at {@code ground} (NaN for deep water, or no ground)
     * runs onto a neighbor: its ground is lower, though on the grid both points are at the same height. Treated like
     * a spill, so a trickle follows the smooth slope instead of stranding on the grid's flat steps.
     * */
    private boolean isDownhill(float ground, int x, int y, int z) {
        if (Float.isNaN(ground)) {
            return false;
        }
        float neighbor = access.groundHeight(x, y, z);
        return !Float.isNaN(neighbor) && neighbor < ground - DOWNHILL;
    }

    /**
     * @return True if an open point can't hold water: the point below it is open and holds less than half a cell, so
     * anything it gets falls on.
     * */
    private boolean isSpill(int x, int y, int z) {
        return y > 0 && access.isOpen(x, y - 1, z) && access.getWater(x, y - 1, z) < WATER_FULL / 2;
    }

    /**
     * @return True if no neighbor holds more water than the point: it isn't the edge of spreading water, and nothing
     * feeds it.
     * */
    private boolean isIsolatedFilm(int x, int y, int z, int amount) {
        for (int side = 0; side < 4; side++) {
            if (access.getWater(x + SIDE_X[side], y, z + SIDE_Z[side]) > amount) {
                return false;
            }
        }
        return access.getWater(x, y + 1, z) <= 0 && access.getWater(x, y - 1, z) <= 0;
    }

    /**
     * @return How much of a point's water falls into the open point below (rule 1): everything that fits when that
     * point holds less than half a cell, otherwise the damped flow.
     * */
    private static int fallFlow(int amount, int below) {
        if (below < WATER_FULL / 2) {
            return Math.min(amount, Math.max(0, stableLower(amount + below) - below));
        }
        return downFlow(amount, below);
    }

    /**
     * @return How much flows to a neighbor that spills (it is over open space): up to half the difference, shared
     * among the spilling neighbors. It drops whatever it gets next tick, so nothing can flow back to overshoot.
     * */
    private static int spillFlow(int amount, int neighbor, int spills) {
        int difference = amount - neighbor;
        return difference <= 1 ? 0 : difference / (2 * Math.max(1, spills));
    }

    /**
     * @return How much of a point's water flows into the open point below, damped.
     * */
    private static int downFlow(int amount, int below) {
        int flow = stableLower(amount + below) - below;
        // Into a compressed point, the exchange is between two points that also trade with their other neighbors.
        return below >= WATER_FULL ? dampCompressed(flow) : damp(flow);
    }

    /**
     * @return How much of a point's water flows to a horizontal neighbor: a tenth of the difference.
     * */
    private static int sideFlow(int amount, int neighbor) {
        int difference = amount - neighbor;
        return difference < MIN_SIDE_DIFFERENCE ? 0 : difference / 10;
    }

    /**
     * @return How much of a point's water rises into the open point above: only compressed water does.
     * */
    private static int upFlow(int amount, int above) {
        if (amount <= WATER_FULL) {
            return 0;
        }
        return Math.max(0, Math.min(amount - WATER_FULL, dampCompressed(amount - stableLower(amount + above))));
    }

    /**
     * Halves a flow: every point updates at once from the same state, and moving the full difference overshoots, so
     * neighbors would swap water back and forth instead of settling. A single unit still moves, so small amounts
     * finish falling.
     * */
    private static int damp(int flow) {
        return flow > 1 ? flow / 2 : flow;
    }

    /**
     * Quarters flows between compressed points, which trade with the points above and below them in the same tick.
     * Rounded up, so a column's pressure evens out to the unit: rounding down would leave a few units wrong per level,
     * and over a deep column that adds up to a cell of difference between connected vessels. It never moves more than
     * the flow, which is what evens out the pair, so it can't overshoot.
     * */
    private static int dampCompressed(int flow) {
        return flow <= 0 ? flow : (flow + 3) / 4;
    }

    private void move(long fromKey, int toX, int toY, int toZ, int amount) {
        deltas.add(fromKey, -amount);
        deltas.add(GridKey.pack(toX, toY, toZ), amount);
    }

    /**
     * @return True if water moving down into a point (x, y, z) is landing on a water surface: the point is a surface
     * (at least half a cell, less than a full one, resting on ground or full water) and enough lands. Compressed water trading places
     * under a surface doesn't count (the point is full), and neither does a stream in the air (the point isn't resting
     * on anything).
     * */
    private boolean isLanding(int x, int y, int z, int receiver, int flow) {
        if (flow < MIN_SPLASH_FLOW || receiver < WATER_FULL / 2 || receiver >= WATER_FULL || y < 1) {
            return false;
        }
        return !access.isOpen(x, y - 1, z) || access.getWater(x, y - 1, z) >= WATER_FULL;
    }

    /**
     * Records a splash, keeping the strongest {@value #MAX_SPLASHES} of the tick.
     * */
    private void splash(int x, int y, int z, int flow) {
        motion.hit(GridKey.pack(x, y, z), 2F * flow / WATER_FULL);
        int slot = splashCount;
        if (splashCount == MAX_SPLASHES) {
            slot = 0;
            for (int i = 1; i < MAX_SPLASHES; i++) {
                if (splashFlows[i] < splashFlows[slot]) {
                    slot = i;
                }
            }
            if (splashFlows[slot] >= flow) {
                return;
            }
        } else {
            splashCount++;
        }
        splashKeys[slot] = GridKey.pack(x, y, z);
        splashFlows[slot] = flow;
    }

    private void finishTick() {
        long start = System.nanoTime();
        for (int i = 0; i < deltas.size(); i++) {
            int delta = deltas.valueAt(i);
            if (delta == 0) {
                continue;
            }
            long key = deltas.keyAt(i);
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            int existing = access.getWater(x, y, z);
            if (existing == WaterAccess.ABSENT) {
                // Its column unloaded during the tick.
                continue;
            }
            motion.changed(key, existing);
            int updated = existing + delta;
            if (updated > MAX_AMOUNT) {
                overflow += updated - MAX_AMOUNT;
                updated = MAX_AMOUNT;
                if (!overflowLogged) {
                    overflowLogged = true;
                    LOG.warn("Water at {}, {}, {} passed the storage limit; the excess is counted as overflow", x, y,
                            z);
                }
            }
            access.setWater(x, y, z, Math.max(0, updated));
            wakeAround(x, y, z);
        }
        refillSprings();
        motion.ease(access, motionListener);
        motion.finishTick(motionListener);
        lastTickPoints = currentSize;
        ticking = false;
        ticks++;
        long now = System.nanoTime();
        currentTickNanos += now - start;
        if (currentSize > 0) {
            double perPoint = currentTickNanos / (double) currentSize;
            nanosPerPoint = nanosPerPoint == 0 ? perPoint : nanosPerPoint * 0.9 + perPoint * 0.1;
        }
        currentTickNanos = 0;
        tickFinishes[tickFinishCursor] = now;
        tickFinishCursor = (tickFinishCursor + 1) % tickFinishes.length;
    }

    // --- Settings and stats

    public void setSecondsPerTick(double secondsPerTick) {
        this.secondsPerTick = secondsPerTick;
    }

    /**
     * @return Points waiting for the next tick.
     * */
    public int getActiveCount() {
        return active.size();
    }

    /**
     * @return Ticks finished in the last second of real time.
     * */
    public int getTicksPerSecond() {
        long now = System.nanoTime();
        int count = 0;
        for (long finish : tickFinishes) {
            if (finish != 0 && now - finish <= 1_000_000_000L) {
                count++;
            }
        }
        return count;
    }

    /**
     * @return The average processing time per point, in microseconds.
     * */
    public double getMicrosPerPoint() {
        return nanosPerPoint / 1000.0;
    }

    /**
     * @return True if the simulation is behind: a tick is still unfinished when the next one is due.
     * */
    public boolean isBehind() {
        return ticking && accumulated >= secondsPerTick;
    }

    /**
     * @return The size of the table of active points (it grows in a flood and shrinks after).
     * */
    public int getActiveCapacity() {
        return active.capacity();
    }

    /**
     * @return Points processed by the last finished tick.
     * */
    public int getLastTickPoints() {
        return lastTickPoints;
    }

    public long getTicks() {
        return ticks;
    }

    /**
     * @return All water lost: evaporated, sealed in and overflow.
     * */
    public long getLost() {
        return evaporated + sealed + overflow;
    }

    /**
     * @return Water lost as isolated films that dried up.
     * */
    public long getEvaporated() {
        return evaporated;
    }

    /**
     * @return Water pushed out by terrain that found no room nearby.
     * */
    public long getSealed() {
        return sealed;
    }

    /**
     * @return Water cut off at the storage limit. Expected to stay 0.
     * */
    public long getOverflow() {
        return overflow;
    }

    /**
     * @return Water added by {@link #pour}.
     * */
    public long getPoured() {
        return poured;
    }

    /**
     * @return Water removed by {@link #drain}.
     * */
    public long getDrained() {
        return drained;
    }

    /**
     * Visits the points waiting for the next tick, packed by {@link GridKey}.
     * */
    public void forEachActive(LongConsumer visitor) {
        for (int i = 0; i < active.size(); i++) {
            visitor.accept(active.keyAt(i));
        }
    }

    /**
     * @return True if nothing is active or mid-tick.
     * */
    public boolean isSettled() {
        return !ticking && active.size() == 0;
    }

    /**
     * @return How many splashes the last tick recorded.
     * */
    public int getSplashCount() {
        return splashCount;
    }

    /**
     * @return Where a splash landed (the point that received the water), packed by {@link GridKey}.
     * */
    public long getSplashKey(int index) {
        return splashKeys[index];
    }

    /**
     * @return How much water landed at a splash.
     * */
    public int getSplashFlow(int index) {
        return splashFlows[index];
    }

    /**
     * @return How the water is moving, for drawing it.
     * */
    public WaterMotion getMotion() {
        return motion;
    }

    public WaterAccess getAccess() {
        return access;
    }}
