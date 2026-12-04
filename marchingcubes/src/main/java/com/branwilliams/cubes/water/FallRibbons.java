package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.world.SectionField;

import java.util.Arrays;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * Draws water falling in the open (falling points with no wall beside them; see {@link WaterMesher}) as thin,
 * two-sided geometry rather than as part of the level field, where marching cubes on a one-cell grid could only make
 * it prisms with flat caps.
 * <ul>
 *     <li><b>Curtains:</b> in each layer, falling points side by side are joined by vertical quads through their
 *     centers, a cell high: a ribbon. Only a group's outline is drawn, so a fall two or more points thick is a
 *     ribbon around its edge, with no walls inside it. Points touching only at a corner are joined diagonally.</li>
 *     <li><b>Ends:</b> a ribbon's free end tapers out a little further and fades away there (coverage 0).</li>
 *     <li><b>Lone streams:</b> a point with no falling neighbor is a thin tube whose radius grows with its
 *     water.</li>
 *     <li><b>Top:</b> where a fall starts, it rises to the surface of the water feeding it (the sheet, lip or pool
 *     beside or above; at most {@link #RISE} above its cell), leaning back toward it, and fades in from nothing
 *     there: it comes out of that water rather than hanging below it with an edge, or standing above it.</li>
 *     <li><b>Against the ground:</b> where it runs down the ground beside it (a wall, a ball's shoulder), it hugs
 *     it, until it falls clear (see {@link WaterMesher.Field#hug}).</li>
 *     <li><b>Bottom:</b> where a fall ends, it reaches on down through open space (water stepping down, a thin
 *     sheet, its splash) into the pool or ground it lands on, at most {@link #MAX_REACH} cells, and is white water
 *     for {@link #LANDING_FOAM} cells above that.</li>
 * </ul>
 * A section draws the points it owns (x, y and z in [0, cells)), and the quads from them to their neighbors in the
 * positive directions, so neighboring sections meet without gaps or doubles. Vertices are marked as falls in the open
 * in {@link WaterVertexElements#STREAM} (w = 2): the shader draws them from both sides, like sheets, and frays their
 * edges, cutting gaps that show what is behind them.
 */
final class FallRibbons {

    /** How far the top of a fall leans back toward the water feeding it, in cells. */
    static final float PULLBACK = 0.6F;

    /** How far above its first point's cell a fall starts, at most (rising into the water feeding it), in cells. */
    static final float RISE = 1F;

    /** How far a ribbon's free end reaches past its last point, fading out, at least, in cells. */
    static final float TAPER = 0.45F;

    /** How far a fall reaches into the pool or ground it lands on, in cells. */
    static final float SINK = 0.3F;

    /** How far a fall reaches below its last point, at most, in cells. */
    static final int MAX_REACH = 4;

    /** The sides of a lone stream's tube. */
    private static final int TUBE_SIDES = 6;

    /** The thinnest lone stream drawn, as a radius in cells. */
    static final float MIN_RADIUS = 0.08F;

    /** How far up from where it lands a fall is white water, in cells (see {@link WaterVertexElements#FLOW}'s w). */
    static final float LANDING_FOAM = 1.5F;

    private FallRibbons() {}

    /** The four neighbors a point joins toward (the other four join toward it). */
    private static final int[][] FORWARD = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    static WaterMeshData build(WaterMesher.Field values) {
        SectionField field = values.field();
        Builder out = new Builder(values);
        int minY = Math.max(0, field.getMinCellY());
        for (int x = 0; x < field.getCellsX(); x++) {
            for (int z = 0; z < field.getCellsZ(); z++) {
                for (int y = minY; y < field.getCellsY(); y++) {
                    if (!values.isFreeFall(x, y, z)) {
                        continue;
                    }
                    int links = 0;
                    int[] only = null;
                    for (int[] side : AROUND) {
                        if (joined(values, x, y, z, side[0], side[1])) {
                            links++;
                            only = side;
                            if (isForward(side) && drawn(values, x, y, z, side[0], side[1])) {
                                out.quad(x, y, z, x + side[0], z + side[1]);
                            }
                        }
                    }
                    if (links == 0) {
                        out.tube(x, y, z);
                    } else if (links == 1) {
                        // The end of a ribbon: taper out away from its neighbor.
                        out.taper(x, y, z, -only[0], -only[1]);
                    }
                }
            }
        }
        return out.finish();
    }

    /** @return True if the ribbon runs between the two columns in this layer too. */
    private static boolean continuesIn(WaterMesher.Field values, int x, int y, int z, int dx, int dz) {
        return values.isFreeFall(x, y, z) && joined(values, x, y, z, dx, dz) && drawn(values, x, y, z, dx, dz);
    }

    private static boolean isForward(int[] side) {
        for (int[] forward : FORWARD) {
            if (forward[0] == side[0] && forward[1] == side[1]) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return True if two falling points in a layer belong to the same ribbon: side by side, or touching only at a
     * corner (neither point between them falls).
     * */
    private static boolean joined(WaterMesher.Field values, int x, int y, int z, int dx, int dz) {
        if (!values.isFreeFall(x + dx, y, z + dz)) {
            return false;
        }
        if (dx != 0 && dz != 0) {
            return !values.isFreeFall(x + dx, y, z) && !values.isFreeFall(x, y, z + dz);
        }
        return true;
    }

    /**
     * @return True if the quad between two joined points is on the outline of their group: the points on at least
     * one side of it don't both fall. Quads inside a thick fall aren't drawn.
     * */
    private static boolean drawn(WaterMesher.Field values, int x, int y, int z, int dx, int dz) {
        if (dx != 0 && dz != 0) {
            return true;
        }
        // The two sides, across the line between the points.
        int px = dz, pz = dx;
        boolean plus = values.isFreeFall(x + px, y, z + pz) && values.isFreeFall(x + dx + px, y, z + dz + pz);
        boolean minus = values.isFreeFall(x - px, y, z - pz) && values.isFreeFall(x + dx - px, y, z + dz - pz);
        return !(plus && minus);
    }

    /** Collects the geometry. */
    private static final class Builder {

        private final WaterMesher.Field values;

        private final SectionField field;

        private float[] positions = new float[256 * 3], normals = new float[256 * 3], lights = new float[256 * 4];

        private float[] flows = new float[256 * 4], streams = new float[256 * 4];

        private int[] indices = new int[256];

        private int vertices, indexCount;

        private final float[] flow = new float[4], hug = new float[2];

        Builder(WaterMesher.Field values) {
            this.values = values;
            this.field = values.field();
        }

        private boolean continues(int x, int y, int z, int dx, int dz) {
            return continuesIn(values, x, y, z, dx, dz);
        }

        /**
         * @return The height a point's span ends at, below. Where the fall ends, it carries on down through open
         * space holding less than half a cell (water stepping down, a thin sheet, the splash where it lands) until it
         * meets a pool, and ends a little under its surface, or the ground, and ends a little in it; or, at most
         * {@link #MAX_REACH} cells down, in the air.
         * */
        private float bottom(int x, int y, int z) {
            if (values.isFreeFall(x, y - 1, z)) {
                return y - 0.5F;
            }
            int down = 1;
            while (down < MAX_REACH && field.contains(x, y - down, z) && field.isOpen(x, y - down, z)
                    && field.water(x, y - down, z) < WATER_FULL / 2) {
                down++;
            }
            int stop = y - down;
            if (field.contains(x, stop, z) && field.contains(x, stop + 1, z) && field.isOpen(x, stop + 1, z)) {
                if (field.isOpen(x, stop, z)) {
                    if (field.water(x, stop, z) >= WATER_FULL / 2) {
                        // A pool: its surface is this point's fill above its bottom.
                        return stop - 0.5F + Math.min(1F, field.water(x, stop, z) / (float) WATER_FULL) - SINK;
                    }
                } else {
                    return values.groundUnder(x, stop + 1, z) - SINK;
                }
            }
            return stop + 0.5F;
        }

        /**
         * @return The height a point's span ends at, above. Where the fall starts, at the surface of the water feeding
         * it (its own, or the highest beside or above it that isn't falling in the open), so it comes up out of that
         * water, but at most {@link #RISE} above its point's cell and no lower than a little into it.
         * */
        private float top(int x, int y, int z) {
            if (!isTop(x, y, z)) {
                return y + 0.5F;
            }
            float surface = y - 0.5F + fill(x, y, z);
            for (int dy = 0; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int nx = x + dx, ny = y + dy, nz = z + dz;
                        if ((dx != 0 || dz != 0 || dy != 0) && field.contains(nx, ny, nz) && field.isOpen(nx, ny, nz)
                                && field.water(nx, ny, nz) > 0 && !values.isFreeFall(nx, ny, nz)) {
                            surface = Math.max(surface, ny - 0.5F + fill(nx, ny, nz));
                        }
                    }
                }
            }
            return Math.max(y - 0.2F, Math.min(y + 0.5F + RISE, surface + 0.2F));
        }

        private float fill(int x, int y, int z) {
            return Math.min(1F, field.water(x, y, z) / (float) WATER_FULL);
        }

        /** @return True if the fall starts at this point: nothing falls in the open above it. */
        private boolean isTop(int x, int y, int z) {
            return !values.isFreeFall(x, y + 1, z);
        }

        /**
         * @return Where a point's span is at its top (x, z offset from the point): leaned back toward the water
         * feeding it if the fall starts here.
         * */
        private float[] topOffset(int x, int y, int z) {
            if (!isTop(x, y, z)) {
                return new float[2];
            }
            float ax = 0F, az = 0F, weight = 0F;
            for (int dy = 0; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if ((dx == 0 && dz == 0) || !field.contains(x + dx, y + dy, z + dz)) {
                            continue;
                        }
                        // Water beside or above that isn't falling in the open: what feeds this fall.
                        if (field.water(x + dx, y + dy, z + dz) > 0 && field.isOpen(x + dx, y + dy, z + dz)
                                && !values.isFreeFall(x + dx, y + dy, z + dz)) {
                            float w = 1F / (dx * dx + dz * dz);
                            ax += dx * w;
                            az += dz * w;
                            weight += w;
                        }
                    }
                }
            }
            float length = (float) Math.sqrt(ax * ax + az * az);
            if (weight <= 0F || length < 1e-4F) {
                return new float[2];
            }
            return new float[]{ax / length * PULLBACK, az / length * PULLBACK};
        }

        /**
         * A vertical quad from point (x, y, z) to its neighbor (bx, y, bz). Its bottom (or top) edge fades out where
         * the layer below (or above) doesn't carry the ribbon on between the same two columns, so a fall whose
         * outline changes from layer to layer has soft steps rather than hard edges in the air. Where the fall starts
         * or ends, the edge stays: it meets the water feeding it, or reaches into the water it lands in.
         * */
        void quad(int x, int y, int z, int bx, int bz) {
            float[] ta = topOffset(x, y, z), tb = topOffset(bx, y, bz);
            float a0 = bottom(x, y, z), b0 = bottom(bx, y, bz);
            int dx = bx - x, dz = bz - z;
            boolean below = continues(x, y - 1, z, dx, dz), above = continues(x, y + 1, z, dx, dz);
            float a0c = below || !values.isFreeFall(x, y - 1, z) ? 1F : 0F;
            float b0c = below || !values.isFreeFall(bx, y - 1, bz) ? 1F : 0F;
            // Where a fall starts, its rise fades in from nothing; elsewhere, an edge the layer above doesn't carry on
            // fades out.
            float a1c = above && !isTop(x, y, z) ? 1F : 0F;
            float b1c = above && !isTop(bx, y, bz) ? 1F : 0F;
            // A ribbon's end is already half faded: its taper fades on from there.
            float ea = endFade(x, y, z), eb = endFade(bx, y, bz);
            a0c *= ea;
            a1c *= ea;
            b0c *= eb;
            b1c *= eb;
            // Horizontal normal across the quad.
            float length = (float) Math.sqrt(dx * dx + dz * dz);
            float nx = -dz / length, nz = dx / length;
            float[] na = pointNormal(x, y, z, nx, nz), nb = pointNormal(bx, y, bz, nx, nz);
            strip(new float[]{x, a0, z, a0c, x + ta[0], top(x, y, z), z + ta[1], a1c}, na, x, z,
                    new float[]{bx, b0, bz, b0c, bx + tb[0], top(bx, y, bz), bz + tb[1], b1c}, nb, bx, bz, y);
        }

        /**
         * A vertical strip between two sides, each from its bottom (x, y, z, coverage) to its top (the same), in
         * rows no more than a cell high: its vertices each hug the ground beside them, so a strip several cells high
         * (a fall's rise, or its last cell reaching down) bends round a curved wall rather than cutting into it.
         * Taking its light and water from the points (ax, y, az) and (bx, y, bz).
         * */
        private void strip(float[] a, float[] na, int ax, int az, float[] b, float[] nb, int bx, int bz, int y) {
            int rows = Math.max(1, (int) Math.ceil(Math.max(a[5] - a[1], b[5] - b[1]) - 1e-3F));
            int base = vertices;
            for (int row = 0; row <= rows; row++) {
                float t = row / (float) rows;
                vertex(lerp(a[0], a[4], t), lerp(a[1], a[5], t), lerp(a[2], a[6], t), na[0], na[1], ax, y, az,
                        lerp(a[3], a[7], t));
                vertex(lerp(b[0], b[4], t), lerp(b[1], b[5], t), lerp(b[2], b[6], t), nb[0], nb[1], bx, y, bz,
                        lerp(b[3], b[7], t));
            }
            for (int row = 0; row < rows; row++) {
                int v = base + row * 2;
                triangle(v, v + 1, v + 3);
                triangle(v, v + 3, v + 2);
            }
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        /**
         * @return The ribbon's normal at a point (x, z): its quads' normals there averaged, each turned to the side
         * of (nx, nz), so a ribbon bending at a point shades smoothly round it rather than in flat panels. Quads at
         * right angles to (nx, nz) (a thick fall's corner) are left out: which side is which is ambiguous there.
         * */
        private float[] pointNormal(int x, int y, int z, float nx, float nz) {
            float sx = 0F, sz = 0F;
            for (int[] side : AROUND) {
                if (!joined(values, x, y, z, side[0], side[1]) || !drawn(values, x, y, z, side[0], side[1])) {
                    continue;
                }
                float length = (float) Math.sqrt(side[0] * side[0] + side[1] * side[1]);
                float qx = -side[1] / length, qz = side[0] / length;
                float facing = qx * nx + qz * nz;
                if (Math.abs(facing) < 0.3F) {
                    continue;
                }
                sx += Math.signum(facing) * qx;
                sz += Math.signum(facing) * qz;
            }
            float length = (float) Math.sqrt(sx * sx + sz * sz);
            return length < 1e-3F ? new float[]{nx, nz} : new float[]{sx / length, sz / length};
        }

        /**
         * @return The height the fall through a point lands at (the bottom of its run), or -infinity if that is more
         * than a few cells below.
         * */
        private float landing(int x, int y, int z) {
            int at = y;
            while (values.isFreeFall(x, at - 1, z)) {
                at--;
                if (y - at > 3) {
                    return Float.NEGATIVE_INFINITY;
                }
            }
            return bottom(x, at, z);
        }

        /**
         * @return How much a fall's column at (x, z) runs down the ground at a height: whether its points touch the
         * ground beside them (see {@link WaterMesher.Field#clinging}), blended linearly between the points around the
         * height.
         * */
        private float clingAt(int x, int z, float py) {
            int below = (int) Math.floor(py);
            float t = py - below;
            return (1F - t) * (values.clinging(x, below, z) ? 1F : 0F) + t * (values.clinging(x, below + 1, z) ? 1F : 0F);
        }

        /** @return How much of a ribbon shows at a point: half at its free end (one neighbor), all elsewhere. */
        private float endFade(int x, int y, int z) {
            int links = 0;
            for (int[] side : AROUND) {
                if (joined(values, x, y, z, side[0], side[1])) {
                    links++;
                }
            }
            return links == 1 ? 0.5F : 1F;
        }

        /** The free end of a ribbon at a point: a quad out along (dx, dz), fading to nothing at its tip. */
        void taper(int x, int y, int z, int dx, int dz) {
            float reach = TAPER + 0.5F * (float) Math.sqrt(values.carried(x, y, z));
            float length = (float) Math.sqrt(dx * dx + dz * dz);
            float ux = dx / length * reach, uz = dz / length * reach;
            float nx = -uz / reach, nz = ux / reach;
            float[] top = topOffset(x, y, z);
            float b = bottom(x, y, z), t = top(x, y, z);
            float[] normal = {nx, nz};
            strip(new float[]{x, b, z, values.isFreeFall(x, y - 1, z) ? 0.5F : 1F, x + top[0], t, z + top[1],
                            isTop(x, y, z) ? 0F : 0.5F}, normal, x, z,
                    new float[]{x + ux, b, z + uz, 0F, x + ux + top[0], t, z + uz + top[1], 0F}, normal, x, z, y);
        }

        /** A lone stream at a point: a tube as wide as the square root of its water. */
        void tube(int x, int y, int z) {
            float radius = Math.max(MIN_RADIUS, Math.min(0.5F, 0.5F * (float) Math.sqrt(values.carried(x, y, z))));
            float[] top = topOffset(x, y, z);
            float b = bottom(x, y, z);
            int base = vertices;
            for (int side = 0; side <= TUBE_SIDES; side++) {
                double angle = 2 * Math.PI * side / TUBE_SIDES;
                float cx = (float) Math.cos(angle), cz = (float) Math.sin(angle);
                vertex(x + cx * radius, b, z + cz * radius, cx, cz, x, y, z, 1F);
                vertex(x + top[0] + cx * radius, top(x, y, z), z + top[1] + cz * radius, cx, cz, x, y, z,
                        isTop(x, y, z) ? 0F : 1F);
            }
            for (int side = 0; side < TUBE_SIDES; side++) {
                int v = base + side * 2;
                triangle(v, v + 2, v + 3);
                triangle(v, v + 3, v + 1);
            }
        }

        /**
         * Adds a vertex at section-local (px, py, pz) with a horizontal normal, taking its light, fall and water from
         * the point (x, y, z).
         * */
        private void vertex(float px, float py, float pz, float nx, float nz, int x, int y, int z, float coverage) {
            grow();
            float cube = field.getCubeSize();
            // Against the ground beside it, where that is near and the water runs down it: blended between the
            // column's points above and below this height (so the fall's layers still meet), each hugging if it
            // touches the ground. Water leaving a lip over an undercut falls clear rather than following the face
            // back.
            float cling = clingAt(x, z, py);
            if (cling > 0F) {
                values.hug(px, py, pz, hug);
                px += hug[0] * cling;
                pz += hug[1] * cling;
            }
            int v = vertices++;
            positions[v * 3] = px * cube;
            positions[v * 3 + 1] = py * cube;
            positions[v * 3 + 2] = pz * cube;
            normals[v * 3] = nx;
            normals[v * 3 + 2] = nz;
            int light = field.light(x, y, z);
            lights[v * 4] = PackedLight.sky(light) / (float) PackedLight.MAX;
            lights[v * 4 + 1] = PackedLight.red(light) / (float) PackedLight.MAX;
            lights[v * 4 + 2] = PackedLight.green(light) / (float) PackedLight.MAX;
            lights[v * 4 + 3] = PackedLight.blue(light) / (float) PackedLight.MAX;
            WaterMesher.flowAt(field, px, Math.max(py, y - 0.5F), pz, flow, 0);
            System.arraycopy(flow, 0, flows, v * 4, 4);
            // Falling, whatever the smoothed velocity says: the shader streaks it.
            flows[v * 4 + 2] = 1F;
            // White water where it lands, fading out a little way up.
            float landed = 1F - (py - landing(x, y, z)) / LANDING_FOAM;
            flows[v * 4 + 3] = Math.max(flows[v * 4 + 3], Math.max(0F, Math.min(1F, landed)));
            // How far it has fallen, continuous down the fall: the point's count is at its middle.
            streams[v * 4] = Math.max(1F, values.fallen(x, y, z) + (y - py));
            streams[v * 4 + 1] = values.carried(x, y, z);
            streams[v * 4 + 2] = coverage;
            // A sheet (drawn from both sides, its edges frayed), and a fall in the open (2: gaps in it show the water
            // behind).
            streams[v * 4 + 3] = 2F;
        }

        private void triangle(int a, int b, int c) {
            if (indexCount + 3 > indices.length) {
                indices = Arrays.copyOf(indices, indices.length * 2);
            }
            indices[indexCount++] = a;
            indices[indexCount++] = b;
            indices[indexCount++] = c;
        }

        private void grow() {
            if ((vertices + 1) * 3 > positions.length) {
                int capacity = positions.length / 3 * 2;
                positions = Arrays.copyOf(positions, capacity * 3);
                normals = Arrays.copyOf(normals, capacity * 3);
                lights = Arrays.copyOf(lights, capacity * 4);
                flows = Arrays.copyOf(flows, capacity * 4);
                streams = Arrays.copyOf(streams, capacity * 4);
            }
        }

        WaterMeshData finish() {
            if (indexCount == 0) {
                return WaterMeshData.EMPTY;
            }
            return new WaterMeshData(Arrays.copyOf(positions, vertices * 3), Arrays.copyOf(normals, vertices * 3),
                    Arrays.copyOf(lights, vertices * 4), Arrays.copyOf(flows, vertices * 4),
                    Arrays.copyOf(streams, vertices * 4), Arrays.copyOf(indices, indexCount), vertices,
                    indexCount / 3);
        }
    }
}
