package com.branwilliams.cubes.water;

/**
 * Waves on the water around a moving body (the player), simulated on a small height field that follows it: the wave
 * equation on a {@link #SIZE} x {@link #SIZE} grid of {@link #CELL}-unit cells, stepped with the physics.
 * <br/><br/>
 * Bodies disturb it rather than drawing patterns on it, so every shape comes from how they move: a body moving
 * faster than the waves spread ({@link #WAVE_SPEED}) leaves a V-shaped wake (a Mach cone, narrower the faster it
 * goes), a turn leaves a curved one, a drop leaves a ring, and waves stay where they were made as the body moves on.
 * <ul>
 *     <li>{@link #addDisplacement} pushes the surface down (or lets it back up) under an oval: a hull. Adding only the
 *     change in a hull's displacement each step means a body at rest makes no waves; moving, it pushes water down
 *     ahead and releases it behind.</li>
 *     <li>{@link #addImpulse} kicks the surface: a splash or a paddling foot.</li>
 *     <li>Foam gathers where the surface is steep (breaking crests) and where it is added ({@link #addFoam}: a bow
 *     wave, a splash). It doesn't travel with the waves: it stays where it was made and fades, so a fast swimmer leaves
 *     a trail of it.</li>
 * </ul>
 * The grid scrolls in whole cells to keep the body near its middle, and absorbs waves near its edges so they fade
 * rather than reflect. It covers one water surface at a time (one height); reaching water at another height starts it
 * afresh. Heights are in world units, a few hundredths: the water raises its surface by them and shades by their
 * slopes ({@link #writeTexels}).
 */
public final class WakeField {

    public static final int SIZE = 128;

    /** World units per cell: the grid covers SIZE * CELL = 16 units. */
    public static final float CELL = 0.125F;

    /** How fast waves spread, in world units per second: about the speed of real waves a few tenths long. */
    public static final float WAVE_SPEED = 0.8F;

    /** How quickly waves die away, per second. */
    static final float DAMPING = 0.6F;

    /**
     * How quickly the surface settles back to level, per second. Without it, a push that isn't matched by a lift
     * elsewhere (a splash, a hull arriving) would leave the water raised or lowered for good.
     */
    static final float RELAXATION = 0.25F;

    /** Waves are absorbed over this many cells at each edge. */
    static final int EDGE = 12;

    static final float EDGE_DAMPING = 8F;

    /** The grid scrolls once its middle is this many cells from the body. */
    static final int RECENTER = 8;

    /** Water more than this far above or below the field's surface is other water. */
    static final float SAME_SURFACE = 0.5F;

    /** Below this height everywhere (and this much foam), the field is still and stops stepping. */
    static final float QUIET = 1e-5F;

    static final float QUIET_FOAM = 1e-3F;

    /** The surface foams where it is steeper than this. */
    static final float FOAM_SLOPE = 0.45F;

    /** Foam gathered per second, per unit of slope beyond {@link #FOAM_SLOPE}. */
    static final float FOAM_PER_SLOPE = 4F;

    /** How quickly foam fades, per second. */
    static final float FOAM_FADE = 0.6F;

    /** The per-cell fields; scrolling swaps each with its scratch twin. */
    private float[] height = new float[SIZE * SIZE], velocity = new float[SIZE * SIZE], foam = new float[SIZE * SIZE];

    private float[] scratchHeight = new float[SIZE * SIZE], scratchVelocity = new float[SIZE * SIZE];

    private float[] scratchFoam = new float[SIZE * SIZE];

    /** Each cell's damping rate, per second: higher toward the edges. */
    private final float[] dampingRates = new float[SIZE * SIZE];

    private final float[] dampingFactors = new float[SIZE * SIZE];

    private float factorsFor = Float.NaN;

    /** The cell coordinates of grid cell (0, 0). */
    private int originX, originZ;

    private float surface = Float.NaN;

    private boolean active;

    private boolean disturbed;

    private float peak, peakFoam;

    /** Goes up with every change, so a copy (e.g. a texture) knows when it is stale. */
    private long version;

    public WakeField() {
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                float inside = Math.max(0F, (EDGE - edgeDistance(x, z)) / (float) EDGE);
                dampingRates[z * SIZE + x] = DAMPING + EDGE_DAMPING * inside * inside;
            }
        }
    }

    private static int edgeDistance(int x, int z) {
        return Math.min(Math.min(x, SIZE - 1 - x), Math.min(z, SIZE - 1 - z));
    }

    /**
     * Keeps the grid around a body on a water surface.
     *
     * @param surfaceHeight The height of the water the body is on, or NaN out of the water (the waves it made carry
     *                      on).
     * */
    public void follow(float x, float z, float surfaceHeight) {
        if (!Float.isNaN(surfaceHeight) && (Float.isNaN(surface) || Math.abs(surfaceHeight - surface) > SAME_SURFACE)) {
            clear();
            surface = surfaceHeight;
            originX = cell(x) - SIZE / 2;
            originZ = cell(z) - SIZE / 2;
            return;
        }
        int wantX = cell(x) - SIZE / 2, wantZ = cell(z) - SIZE / 2;
        if (Math.abs(wantX - originX) > RECENTER || Math.abs(wantZ - originZ) > RECENTER) {
            shift(wantX - originX, wantZ - originZ);
            originX = wantX;
            originZ = wantZ;
        }
    }

    private static int cell(float coordinate) {
        return (int) Math.floor(coordinate / CELL);
    }

    /**
     * Moves the grid by whole cells, keeping the waves and foam where they are in the world.
     * */
    private void shift(int dx, int dz) {
        shift(height, scratchHeight, dx, dz);
        shift(velocity, scratchVelocity, dx, dz);
        shift(foam, scratchFoam, dx, dz);
        float[] swap = height;
        height = scratchHeight;
        scratchHeight = swap;
        swap = velocity;
        velocity = scratchVelocity;
        scratchVelocity = swap;
        swap = foam;
        foam = scratchFoam;
        scratchFoam = swap;
        version++;
    }

    private void shift(float[] from, float[] to, int dx, int dz) {
        java.util.Arrays.fill(to, 0F);
        if (!active) {
            return;
        }
        for (int z = 0; z < SIZE; z++) {
            int fromZ = z + dz;
            if (fromZ < 0 || fromZ >= SIZE) {
                continue;
            }
            for (int x = 0; x < SIZE; x++) {
                int fromX = x + dx;
                if (fromX >= 0 && fromX < SIZE) {
                    to[z * SIZE + x] = from[fromZ * SIZE + fromX];
                }
            }
        }
    }

    public void clear() {
        java.util.Arrays.fill(height, 0F);
        java.util.Arrays.fill(velocity, 0F);
        java.util.Arrays.fill(foam, 0F);
        active = false;
        peak = 0F;
        peakFoam = 0F;
        version++;
    }

    /**
     * Raises the surface under an oval by {@code amount} at its middle, falling smoothly to 0 at its rim. A negative
     * amount pushes it down.
     *
     * @param directionX The oval's long axis (it need not be normalized).
     * @param halfLength Half the oval's length along its axis.
     * @param halfWidth Half its width across.
     * */
    public void addDisplacement(float x, float z, float directionX, float directionZ, float halfLength, float halfWidth,
                                float amount) {
        stamp(height, x, z, directionX, directionZ, halfLength, halfWidth, amount);
    }

    /**
     * Kicks the surface under a circle, most at its middle: a negative amount pushes it down (a splash).
     *
     * @param amount The change in vertical speed at the middle, in units per second.
     * */
    public void addImpulse(float x, float z, float radius, float amount) {
        stamp(velocity, x, z, 1F, 0F, radius, radius, amount);
    }

    /**
     * Adds foam under a circle, most at its middle. Foam is 0 (none) to 1 (white).
     * */
    public void addFoam(float x, float z, float radius, float amount) {
        stamp(foam, x, z, 1F, 0F, radius, radius, amount);
    }

    private void stamp(float[] field, float x, float z, float directionX, float directionZ, float halfLength,
                       float halfWidth, float amount) {
        if (Float.isNaN(surface) || amount == 0F) {
            return;
        }
        float length = (float) Math.sqrt(directionX * directionX + directionZ * directionZ);
        float ax = length > 1e-6F ? directionX / length : 1F, az = length > 1e-6F ? directionZ / length : 0F;
        float reach = Math.max(halfLength, halfWidth);
        int x0 = Math.max(0, cell(x - reach) - originX), x1 = Math.min(SIZE - 1, cell(x + reach) - originX);
        int z0 = Math.max(0, cell(z - reach) - originZ), z1 = Math.min(SIZE - 1, cell(z + reach) - originZ);
        for (int gz = z0; gz <= z1; gz++) {
            float dz = (originZ + gz + 0.5F) * CELL - z;
            for (int gx = x0; gx <= x1; gx++) {
                float dx = (originX + gx + 0.5F) * CELL - x;
                float along = (dx * ax + dz * az) / halfLength;
                float across = (dz * ax - dx * az) / halfWidth;
                float r2 = along * along + across * across;
                if (r2 < 1F) {
                    float falloff = (1F - r2) * (1F - r2);
                    field[gz * SIZE + gx] += amount * falloff;
                }
            }
        }
        active = true;
        disturbed = true;
    }

    /**
     * Advances the waves and the foam.
     * */
    public void step(float deltaTime) {
        if (!active) {
            return;
        }
        if (deltaTime != factorsFor) {
            for (int i = 0; i < dampingFactors.length; i++) {
                dampingFactors[i] = (float) Math.exp(-dampingRates[i] * deltaTime);
            }
            factorsFor = deltaTime;
        }
        // Semi-implicit Euler: stable while WAVE_SPEED * deltaTime / CELL < 1 / sqrt(2).
        float stiffness = WAVE_SPEED * WAVE_SPEED / (CELL * CELL) * deltaTime;
        for (int z = 0; z < SIZE; z++) {
            int row = z * SIZE;
            for (int x = 0; x < SIZE; x++) {
                int i = row + x;
                float h = height[i];
                float left = x > 0 ? height[i - 1] : 0F, right = x < SIZE - 1 ? height[i + 1] : 0F;
                float back = z > 0 ? height[i - SIZE] : 0F, front = z < SIZE - 1 ? height[i + SIZE] : 0F;
                velocity[i] = (velocity[i] + stiffness * (left + right + back + front - 4F * h)) * dampingFactors[i];
            }
        }
        float settle = (float) Math.exp(-RELAXATION * deltaTime);
        float highest = 0F;
        for (int i = 0; i < height.length; i++) {
            height[i] = (height[i] + velocity[i] * deltaTime) * settle;
            highest = Math.max(highest, Math.abs(height[i]));
        }
        peak = highest;
        stepFoam(deltaTime);
        if (!disturbed && peak < QUIET && peakFoam < QUIET_FOAM) {
            clear();
        }
        disturbed = false;
        version++;
    }

    /**
     * Steep crests foam; all foam fades.
     * */
    private void stepFoam(float deltaTime) {
        float fade = (float) Math.exp(-FOAM_FADE * deltaTime);
        float most = 0F;
        for (int z = 1; z < SIZE - 1; z++) {
            for (int x = 1; x < SIZE - 1; x++) {
                int i = z * SIZE + x;
                float sx = (height[i + 1] - height[i - 1]) / (2F * CELL);
                float sz = (height[i + SIZE] - height[i - SIZE]) / (2F * CELL);
                float steepness = (float) Math.sqrt(sx * sx + sz * sz);
                float made = Math.max(0F, steepness - FOAM_SLOPE) * FOAM_PER_SLOPE * deltaTime;
                foam[i] = Math.min(1F, (foam[i] + made) * fade);
                most = Math.max(most, foam[i]);
            }
        }
        peakFoam = most;
    }

    /**
     * @return The surface's height offset at a world position (bilinear between cell middles); 0 off the grid.
     * */
    public float heightAt(float x, float z) {
        return sample(height, x, z);
    }

    /**
     * @return The foam at a world position, 0 to 1; 0 off the grid.
     * */
    public float foamAt(float x, float z) {
        return Math.min(1F, sample(foam, x, z));
    }

    private float sample(float[] field, float x, float z) {
        float gx = x / CELL - originX - 0.5F, gz = z / CELL - originZ - 0.5F;
        int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
        float tx = gx - ix, tz = gz - iz;
        float v00 = cell(field, ix, iz), v10 = cell(field, ix + 1, iz);
        float v01 = cell(field, ix, iz + 1), v11 = cell(field, ix + 1, iz + 1);
        return (v00 + (v10 - v00) * tx) * (1F - tz) + (v01 + (v11 - v01) * tx) * tz;
    }

    private static float cell(float[] field, int x, int z) {
        return x < 0 || z < 0 || x >= SIZE || z >= SIZE ? 0F : field[z * SIZE + x];
    }

    /**
     * Writes each cell (rows along z) as four values: the surface's slopes dh/dx and dh/dz, its height, and its foam.
     * All fade to 0 at the grid's edges so its border doesn't show.
     *
     * @param dest At least SIZE * SIZE * 4 floats.
     * */
    public void writeTexels(float[] dest) {
        float scale = 1F / (2F * CELL);
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int i = z * SIZE + x;
                float fade = Math.min(1F, edgeDistance(x, z) / (float) EDGE);
                fade = fade * fade * (3F - 2F * fade);
                dest[i * 4] = (cell(height, x + 1, z) - cell(height, x - 1, z)) * scale * fade;
                dest[i * 4 + 1] = (cell(height, x, z + 1) - cell(height, x, z - 1)) * scale * fade;
                dest[i * 4 + 2] = height[i] * fade;
                dest[i * 4 + 3] = Math.min(1F, foam[i]) * fade;
            }
        }
    }

    /**
     * @return True while there are waves or foam (or a body disturbing the water) to simulate and show.
     * */
    public boolean isActive() {
        return active;
    }

    /**
     * @return The highest wave last step, in world units.
     * */
    public float getPeak() {
        return peak;
    }

    /**
     * @return The most foam anywhere last step, 0 to 1.
     * */
    public float getPeakFoam() {
        return peakFoam;
    }

    /**
     * @return The height of the water the field is on, or NaN before any.
     * */
    public float getSurface() {
        return surface;
    }

    /**
     * @return The world x of the grid's corner (the edge of cell 0). Likewise {@link #getOriginZ()}.
     * */
    public float getOriginX() {
        return originX * CELL;
    }

    public float getOriginZ() {
        return originZ * CELL;
    }

    /**
     * @return How wide the grid is, in world units.
     * */
    public static float getWorldSize() {
        return SIZE * CELL;
    }

    /**
     * @return A number that changes whenever the waves (or the grid's place) do.
     * */
    public long getVersion() {
        return version;
    }
}
