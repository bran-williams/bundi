package com.branwilliams.cubes.water;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.world.SectionField;

import java.util.Arrays;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;

/**
 * Builds a section's water surface from a {@link SectionField} snapshot, on any thread.
 * <br/><br/>
 * Marching cubes (iso 0) over a field built from water <b>levels</b>, clipped by the terrain:
 * <ul>
 *     <li><b>Runs:</b> in each column, still water (wet points that aren't falling) forms vertical runs. A run's
 *     level is its top point's height less half a cell plus that point's fill. A run of one point resting on the
 *     ground fills up from the ground's actual height instead, so a thin sheet hugs a slope rather than hovering half
 *     a cell up.</li>
 *     <li><b>The level field</b> is a point's height below its level: a still-water point uses its run's level, a
 *     dry point just above a run uses that run's, a solid point beside or under a run takes the run's level (the
 *     terrain clip trims it), and a dry point over the ground next to water uses the ground's height. Linear
 *     interpolation then puts the surface exactly at each run's level on vertical edges, and slopes it down to lower
 *     neighbors or to the ground between columns, instead of standing walls.</li>
 *     <li><b>Sheets:</b> water running over the ground as a single layer (thin water, water moving over a slope,
 *     and water falling down a wall) isn't a level: it is drawn as a sheet laid on the terrain, built from the
 *     terrain's own surface under it and raised by the water's depth, fading out at its edges. It follows the ground
 *     however it is shaped, so a flow is one continuous surface from the water it leaves to the water it reaches.
 *     A level next to a sheet slopes down to the sheet's height.</li>
 *     <li><b>The terrain clip:</b> the field is limited by the terrain's open space, measured as a distance (from the
 *     density and its gradient) and moved {@link #GROUND_OVERLAP} into the ground. Faces the water shares with the
 *     ground then sit just inside it, hidden by the depth test, and the waterline lands on the smooth terrain.</li>
 *     <li><b>Falls:</b> water falling beside a wall is part of the sheet on the wall. Water falling in the open isn't
 *     part of the field at all: {@link FallRibbons} draws it as ribbons (curtains) and tubes (lone streams), joined
 *     to the water feeding them and reaching down into the water they land in.</li>
 * </ul>
 * Each vertex also gets the baked light of the air above the surface, its velocity, falling weight and impact from
 * the simulation (see {@link WaterVertexElements#FLOW}), and how far its water has fallen and how much it carries
 * (see {@link WaterVertexElements#STREAM}).
 */
public final class WaterMesher {

    /** How far the water's clip reaches into the ground, in cells. */
    static final float GROUND_OVERLAP = 0.1F;

    /**
     * Still water shallower than this over the ground isn't drawn as a level, in cells: it is drawn as a sheet on
     * the terrain instead.
     * */
    static final float MIN_DEPTH = 0.2F;

    /** How far a sheet sits off the terrain beyond its water's depth, in cells, so the ground doesn't show through. */
    static final float SHEET_LIFT = 0.07F;

    /** How far, in cells, the water of a point reaches over the terrain around it when drawn as a sheet. */
    private static final float SHEET_REACH = 1.5F;

    /**
     * Still water shallower than this, in cells, is a damp film: only wet ground. Sheets of still water fade in from
     * here to twice as deep; running water shows however thin it is.
     * */
    private static final float STILL_FILM = 0.04F;

    /** Water moving this fast, in cells per second, shows as a sheet in full however thin it is. */
    private static final float RUNNING_SPEED = 0.3F;

    /** A sheet covers terrain up to this far above its water's surface, in cells (it wets the foot of a bank). */
    private static final float SHEET_CLIMB = 0.2F;

    /**
     * Water falling down a wall stands at least this far off it, in cells: a fall is a curtain in front of the rock
     * (and clears the terrain's displacement).
     * */
    static final float FALL_STANDOFF = 0.3F;

    /** A fall in the open within this far of the ground beside it (in cells) hugs it; see {@link Field#hug}. */
    static final float HUG_START = 1F;

    /** ...fading out to this far. */
    static final float HUG_END = 1.6F;

    /** A lake's level spreads over shore whose ground is at least this far below it, in cells. */
    static final float SHORE_DEPTH = 0.06F;

    /** The field's range: wide enough that a level anywhere in a point's cell interpolates exactly. */
    private static final float RANGE = 2F;

    /** The thinnest stream drawn, as a radius in cells. */
    static final float MIN_STREAM_RADIUS = 0.08F;

    /** Falling this fast (cells per second) counts as fully falling. */
    private static final float FULL_FALL_SPEED = 1F;

    /** @see #vertexFlow(SectionField, float, float, float, float[], int) */
    static void flowAt(SectionField field, float px, float py, float pz, float[] out, int offset) {
        vertexFlow(field, px, py, pz, out, offset);
    }

    /** One scratch buffer per thread. */
    private final ThreadLocal<MeshData> scratch = ThreadLocal.withInitial(MeshData::new);

    /**
     * @return The water mesh, or {@link WaterMeshData#EMPTY} if the snapshot holds no water.
     * */
    public WaterMeshData build(SectionField field) {
        if (!field.hasWater()) {
            return WaterMeshData.EMPTY;
        }
        Field values = new Field(field);
        if (!values.anyWater && !values.anySheet && !values.anyFreeFall) {
            return WaterMeshData.EMPTY;
        }
        WaterMeshData levels = buildLevels(field, values);
        WaterMeshData sheets = values.anySheet ? values.buildSheets(scratch.get()) : WaterMeshData.EMPTY;
        WaterMeshData falls = values.anyFreeFall ? FallRibbons.build(values) : WaterMeshData.EMPTY;
        return join(join(levels, sheets), falls);
    }

    /**
     * @return The surface of still water and free streams.
     * */
    private WaterMeshData buildLevels(SectionField field, Field values) {
        MeshData mesh = MarchingCubesPolygonizer.polygonize(values::at, null, field::light, values::crossing,
                0, field.getMinCellY(), 0, field.getCellsX(), field.getCellsY(), field.getCellsZ(),
                field.getCubeSize(), 0F, NormalMode.GRADIENT, false, scratch.get());
        if (mesh.getTriangleCount() == 0) {
            return WaterMeshData.EMPTY;
        }
        float[] positions = mesh.copyPositions();
        float[] normals = mesh.copyNormals();
        float[] flows = new float[mesh.getVertexCount() * 4];
        float[] streams = new float[mesh.getVertexCount() * 4];
        float cubeSize = field.getCubeSize();
        for (int v = 0; v < mesh.getVertexCount(); v++) {
            float px = positions[v * 3] / cubeSize, py = positions[v * 3 + 1] / cubeSize;
            float pz = positions[v * 3 + 2] / cubeSize;
            values.normal(px, py, pz, normals, v * 3);
            vertexFlow(field, px, py, pz, flows, v * 4);
            values.stream(px, py, pz, streams, v * 4);
            if (values.anyFreeFall) {
                flows[v * 4 + 3] = Math.max(flows[v * 4 + 3], values.splash(px, py, pz));
            }
        }
        return new WaterMeshData(positions, normals, mesh.copyLights(), flows, streams, mesh.copyIndices(),
                mesh.getVertexCount(), mesh.getTriangleCount());
    }

    /**
     * @return Both meshes in one.
     * */
    static WaterMeshData join(WaterMeshData a, WaterMeshData b) {
        if (b.isEmpty()) {
            return a;
        }
        if (a.isEmpty()) {
            return b;
        }
        int[] indices = new int[a.indices().length + b.indices().length];
        System.arraycopy(a.indices(), 0, indices, 0, a.indices().length);
        for (int i = 0; i < b.indices().length; i++) {
            indices[a.indices().length + i] = b.indices()[i] + a.vertexCount();
        }
        return new WaterMeshData(concat(a.positions(), b.positions()), concat(a.normals(), b.normals()),
                concat(a.lights(), b.lights()), concat(a.flows(), b.flows()), concat(a.streams(), b.streams()),
                indices, a.vertexCount() + b.vertexCount(), a.triangleCount() + b.triangleCount());
    }

    private static float[] concat(float[] a, float[] b) {
        float[] joined = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, joined, a.length, b.length);
        return joined;
    }

    private static float fraction(int amount) {
        return Math.min(1F, Math.max(0F, amount / (float) WATER_FULL));
    }

    /**
     * The field the surface is built from, computed once for every point in the snapshot.
     * */
    static final class Field {

        private final SectionField field;

        private final int startX, startY, startZ, sizeX, sizeY, sizeZ;

        /** Each still-water point's run level (section-local y), or NaN. */
        private final float[] levels;

        /**
         * Levels spread out over the shore: points beside water whose terrain is still below the water's level take
         * it, up to {@link #SHORE_REACH} cells out, so the surface runs on until it meets the ground.
         * */
        private final float[] shore;

        /** How far, in cells, a level spreads over a shore that is lower than it. */
        private static final int SHORE_REACH = 3;

        /**
         * The ground under each still-water point's run (where its bottom rests), or -infinity for a run that rests on
         * other water or hangs over open space; NaN for other points.
         * */
        private final float[] runGround;

        /** The water part of the field: levels and streams. */
        private final float[] water;

        /** The terrain part: open space as a distance, moved into the ground by {@link #GROUND_OVERLAP}. */
        private final float[] open;

        /**
         * What marching cubes sees: the smaller of the two parts, except that ground under a sheet thinner than a cell
         * counts as inside (the sheet lies between two grid points, both outside, and would vanish). Where the
         * surface crosses an edge comes from {@link #crossing}, from the two parts.
         * */
        private final float[] values;

        /** Which points are falling water. */
        private final boolean[] falling;

        /**
         * Which falling points are drawn as falls in the open (see {@link FallRibbons}) rather than as sheets on the
         * ground: those clear of any wall, and all of a run (the falling points straight above and below, in this
         * snapshot and beyond) that hangs clear of the walls anywhere below its top, or lands in water clear of them. A fall that starts down a cliff
         * and leaves it as the cliff cuts back is one ribbon from top to bottom, not a sheet that turns into a ribbon
         * partway, at a different height in each column. Water running down a steep slope steps across from one
         * column to the next and touches the ground all the way below where it steps off: it stays a sheet.
         * */
        private final boolean[] hanging;

        /**
         * For falling points, how many cells the water has fallen to get here, counting the stream above the
         * snapshot; 0 elsewhere.
         * */
        private final float[] fallen;

        /** For falling points, how much the stream carries (its smoothed water, 0 to 1 of a cell); 0 elsewhere. */
        private final float[] carried;

        /**
         * For water resting on the ground that is drawn as a sheet rather than a level, the height of its surface
         * (section-local y); NaN elsewhere.
         * */
        private final float[] sheetLevel;

        /**
         * For water drawn as a sheet on the terrain, its depth in cells (resting water: over the ground; water falling
         * down a wall: how thick it is); NaN for other points.
         * */
        private final float[] sheetDepth;

        /**
         * For sheet water, the highest terrain it covers (section-local y, before {@link #SHEET_CLIMB}): its surface
         * if it rests on the ground, the top of its cell if it falls down a wall, and the bottom of its cell if it is
         * stepping down to the ground just below.
         * */
        private final float[] sheetTop;

        /**
         * For sheet water, how strongly it shows, 0 to 1: running water always, still water once it is deeper than a
         * damp film (which is only wet ground). Blended, so a sheet fades in and out rather than popping.
         * */
        private final float[] sheetShow;

        /** True if any water is drawn as a sheet. */
        boolean anySheet;

        /** True if any water falls in the open (see {@link FallRibbons}). */
        boolean anyFreeFall;

        /** @return True if the point (section-local) falls with no wall beside it. */
        boolean isFreeFall(int lx, int ly, int lz) {
            return field.contains(lx, ly, lz) && hanging[index(lx - startX, ly - startY, lz - startZ)];
        }

        /**
         * @return What a point's water is drawn as, for debugging: 'H' a fall in the open, 'S' a sheet, 'L' a level,
         * 'w' wet but not drawn, '.' dry, '#' ground.
         * */
        char kind(int lx, int ly, int lz) {
            int i = index(lx - startX, ly - startY, lz - startZ);
            if (!field.isOpen(lx, ly, lz)) {
                return '#';
            }
            if (hanging[i]) {
                return 'H';
            }
            if (!Float.isNaN(sheetDepth[i])) {
                return 'S';
            }
            if (!Float.isNaN(levels[i])) {
                return 'L';
            }
            return field.water(lx, ly, lz) > 0 ? 'w' : '.';
        }

        /** @return How far a falling point's water has fallen, in cells. */
        float fallen(int lx, int ly, int lz) {
            return fallen[index(lx - startX, ly - startY, lz - startZ)];
        }

        /** @return How much a falling point's stream carries, 0 to 1 of a cell. */
        float carried(int lx, int ly, int lz) {
            return carried[index(lx - startX, ly - startY, lz - startZ)];
        }

        SectionField field() {
            return field;
        }

        /** A point this far behind the ground at a sheet's vertex (in cells, against its normal) doesn't count. */
        private static final float BEHIND = 0.35F;

        /** How far out from a fall the white water where it lands reaches, in cells. */
        private static final float SPLASH_REACH = 2F;

        /** Marks a corner that is inside only to hold a thin sheet. */
        private static final float FORCED_INSIDE = 1e-3F;

        /** True if anything is drawn: a run thick enough, or a stream. */
        boolean anyWater;

        Field(SectionField field) {
            this.field = field;
            startX = field.getStartX();
            startY = field.getStartY();
            startZ = field.getStartZ();
            sizeX = field.getSampleSizeX();
            sizeY = field.getSampleSizeY();
            sizeZ = field.getSampleSizeZ();
            levels = new float[sizeX * sizeY * sizeZ];
            water = new float[levels.length];
            open = new float[levels.length];
            values = new float[levels.length];
            falling = new boolean[levels.length];
            hanging = new boolean[levels.length];
            fallen = new float[levels.length];
            carried = new float[levels.length];
            runGround = new float[levels.length];
            sheetLevel = new float[levels.length];
            sheetDepth = new float[levels.length];
            sheetTop = new float[levels.length];
            sheetShow = new float[levels.length];
            Arrays.fill(sheetLevel, Float.NaN);
            Arrays.fill(sheetDepth, Float.NaN);
            findFalling();
            findHanging();
            findLevels();
            findRunGround();
            shore = spreadOverShore();
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        int lx = startX + x, ly = startY + y, lz = startZ + z, i = index(x, y, z);
                        water[i] = levelValue(lx, ly, lz);
                        open[i] = air(lx, ly, lz) + GROUND_OVERLAP;
                        values[i] = Math.min(water[i], open[i]);
                    }
                }
            }
            holdThinSheets();
            findFallen();
            findSheets();
        }

        /**
         * Finds the falling water. It isn't part of the level field: beside a wall it is a sheet on the wall, in the
         * open a ribbon or a tube (see {@link FallRibbons}).
         * */
        private void findFalling() {
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        int lx = startX + x, ly = startY + y, lz = startZ + z, i = index(x, y, z);
                        int stream = streamAmount(lx, ly, lz);
                        if (y == 0 && field.isOpen(lx, ly, lz)
                                && (field.hangsOutside(lx, lz) & SectionField.FALLS_UNDER) != 0) {
                            // The bottom row: the snapshot can't tell it falls (nothing under it), the world can.
                            stream = field.water(lx, ly, lz);
                        }
                        if (stream > 0) {
                            falling[i] = true;
                            carried[i] = fraction(stream);
                        }
                    }
                }
            }
        }

        /**
         * @return White water on a pool's surface around where a fall in the open comes down into it, 0 to 1: full
         * under the fall, gone {@link #SPLASH_REACH} cells out.
         * */
        float splash(float px, float py, float pz) {
            int ax = (int) Math.ceil(px - SPLASH_REACH), bx = (int) Math.floor(px + SPLASH_REACH);
            int az = (int) Math.ceil(pz - SPLASH_REACH), bz = (int) Math.floor(pz + SPLASH_REACH);
            int ay = (int) Math.ceil(py), by = (int) Math.floor(py + 3F);
            float best = 0F;
            for (int lx = ax; lx <= bx; lx++) {
                for (int lz = az; lz <= bz; lz++) {
                    float dx = lx - px, dz = lz - pz;
                    float reach = 1F - (float) Math.sqrt(dx * dx + dz * dz) / SPLASH_REACH;
                    if (reach <= best) {
                        continue;
                    }
                    for (int ly = ay; ly <= by; ly++) {
                        if (field.contains(lx, ly, lz) && hanging[index(lx - startX, ly - startY, lz - startZ)]) {
                            best = reach;
                            break;
                        }
                    }
                }
            }
            return best;
        }

        /** Finds the falling points drawn as falls in the open: see {@link #hanging}. */
        private void findHanging() {
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    int outside = field.hangsOutside(startX + x, startZ + z);
                    int y = 0;
                    while (y < sizeY) {
                        if (!falling[index(x, y, z)]) {
                            y++;
                            continue;
                        }
                        int bottom = y;
                        while (y < sizeY && falling[index(x, y, z)]) {
                            y++;
                        }
                        // The run is bottom to y - 1: does it hang anywhere below its top, here or where it carries on
                        // outside? (Its top is where it comes off the ground, often a little clear of it: water
                        // stepping off a ledge on a steep slope is clear there too, and lands on the next step.)
                        boolean continuesAbove = y == sizeY && (outside & SectionField.HANGS_ABOVE) != 0;
                        boolean hangs = (bottom == 0 && (outside & SectionField.HANGS_BELOW) != 0) || continuesAbove;
                        int belowTop = y == sizeY && field.fallAbove(startX + x, startZ + z) > 0 ? y : y - 1;
                        for (int at = bottom; at < belowTop && !hangs; at++) {
                            hangs = !clinging(startX + x, startY + at, startZ + z);
                        }
                        // Or where it lands: into water clear of the walls (a pool in the open), it comes down
                        // through the air, though it brushes a wall on its way.
                        if (!hangs && bottom > 0) {
                            int lx = startX + x, ly = startY + bottom - 1, lz = startZ + z;
                            hangs = field.isOpen(lx, ly, lz) && field.water(lx, ly, lz) > 0 && !clinging(lx, ly, lz);
                        }
                        for (int at = bottom; at < y; at++) {
                            hanging[index(x, at, z)] = hangs || !clinging(startX + x, startY + at, startZ + z);
                        }
                    }
                }
            }
        }

        /**
         * @return True if the ground is right beside the point, level with it or a cell lower (including diagonally):
         * water falling here runs down the ground (a wall, or a steep slope curving away below it) rather than
         * through open air. Under an overhang the ground beside it is only higher, so water there falls freely.
         * */
        boolean clinging(int lx, int ly, int lz) {
            for (int dy = -1; dy <= 0; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if ((dx != 0 || dz != 0) && !openOrOutside(lx + dx, ly + dy, lz + dz)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private boolean openOrOutside(int lx, int ly, int lz) {
            return !field.contains(lx, ly, lz) || field.isOpen(lx, ly, lz);
        }

        /**
         * Finds the water drawn as a sheet: every wet point that isn't part of a level or a free stream.
         * */
        private void findSheets() {
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        int i = index(x, y, z);
                        int lx = startX + x, ly = startY + y, lz = startZ + z;
                        if (!Float.isNaN(levels[i]) || !field.isOpen(lx, ly, lz) || field.water(lx, ly, lz) <= 0
                                || isLanding(lx, ly, lz)) {
                            continue;
                        }
                        if (!Float.isNaN(sheetLevel[i])) {
                            sheetDepth[i] = Math.max(0F, sheetLevel[i] - groundHeight(lx, ly, lz));
                            sheetTop[i] = sheetLevel[i];
                        } else if (hanging[i]) {
                            // Falling in the open: a ribbon or a tube.
                            anyFreeFall = true;
                            continue;
                        } else if (falling[i]) {
                            // Falling down a wall: a curtain standing off it.
                            sheetDepth[i] = Math.max(FALL_STANDOFF,
                                    0.5F * (float) Math.sqrt(fraction(field.water(lx, ly, lz))));
                            sheetTop[i] = ly + 0.5F;
                        } else {
                            // A step down a slope, on its way to the ground just below: as thick as a stream of its
                            // water, and no higher than the bottom of its cell.
                            sheetDepth[i] = 0.5F * (float) Math.sqrt(fraction(field.water(lx, ly, lz)));
                            sheetTop[i] = ly - 0.5F;
                        }
                        sheetShow[i] = Float.isNaN(sheetLevel[i]) ? 1F
                                : Math.max(smoothstep(STILL_FILM, 2F * STILL_FILM, sheetDepth[i]),
                                smoothstep(0F, RUNNING_SPEED, speed(lx, ly, lz)));
                        anySheet |= sheetShow[i] > 0F;
                    }
                }
            }
        }

        /**
         * @return How fast the water at a point is moving, in cells per second.
         * */
        private float speed(int lx, int ly, int lz) {
            int packed = field.velocity(lx, ly, lz);
            if (packed == 0) {
                return 0F;
            }
            float x = WaterMotion.x(packed), down = WaterMotion.down(packed), z = WaterMotion.z(packed);
            return (float) Math.sqrt(x * x + down * down + z * z);
        }

        /**
         * @return True if an open point lies on the terrain: the point below it or one beside it is solid. Sheets
         * are measured against these: their water covers the ground there or not.
         * */
        private boolean onTerrain(int lx, int ly, int lz) {
            return field.isOpen(lx, ly, lz) && (!openOrOutside(lx, ly - 1, lz) || clinging(lx, ly, lz));
        }

        /**
         * Builds the sheets: the terrain's surface where it has sheet water over it, each vertex moved off the ground
         * along its normal by {@link #SHEET_LIFT} and the water's depth there. The water's depth, how much of the
         * ground around it is covered (the sheet fades out where that falls), how far it has fallen and its flow are
         * blended from the points within {@link #SHEET_REACH}.
         * */
        WaterMeshData buildSheets(MeshData scratch) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        if (!Float.isNaN(sheetDepth[index(x, y, z)])) {
                            minX = Math.min(minX, x);
                            minY = Math.min(minY, y);
                            minZ = Math.min(minZ, z);
                            maxX = Math.max(maxX, x);
                            maxY = Math.max(maxY, y);
                            maxZ = Math.max(maxZ, z);
                        }
                    }
                }
            }
            int reach = 2;
            int x0 = Math.max(0, startX + minX - reach), x1 = Math.min(field.getCellsX(), startX + maxX + reach);
            int y0 = Math.max(field.getMinCellY(), startY + minY - reach);
            int y1 = Math.min(field.getCellsY(), startY + maxY + reach);
            int z0 = Math.max(0, startZ + minZ - reach), z1 = Math.min(field.getCellsZ(), startZ + maxZ + reach);
            if (x0 >= x1 || y0 >= y1 || z0 >= z1) {
                return WaterMeshData.EMPTY;
            }
            float cubeSize = field.getCubeSize();
            MeshData ground = MarchingCubesPolygonizer.polygonize(field::density, null, field::light, null, x0, y0,
                    z0, x1, y1, z1, cubeSize, field.getIsoLevel(), NormalMode.GRADIENT, false, scratch);
            int count = ground.getVertexCount();
            if (ground.getTriangleCount() == 0) {
                return WaterMeshData.EMPTY;
            }
            float[] positions = ground.copyPositions();
            float[] normals = new float[count * 3];
            float[] flows = new float[count * 4];
            float[] streams = new float[count * 4];
            float[] covered = new float[count];
            float[] sample = new float[4];
            for (int v = 0; v < count; v++) {
                float px = positions[v * 3] / cubeSize, py = positions[v * 3 + 1] / cubeSize;
                float pz = positions[v * 3 + 2] / cubeSize;
                groundNormal(px, py, pz, normals, v * 3);
                vertexFlow(field, px, py, pz, flows, v * 4);
                if (!sheetAt(px, py, pz, normals, v * 3, sample)) {
                    continue;
                }
                covered[v] = sample[0];
                float lift = (SHEET_LIFT + sample[1]) * cubeSize;
                positions[v * 3] += normals[v * 3] * lift;
                positions[v * 3 + 1] += normals[v * 3 + 1] * lift;
                positions[v * 3 + 2] += normals[v * 3 + 2] * lift;
                streams[v * 4] = sample[2];
                streams[v * 4 + 1] = sample[3];
                streams[v * 4 + 2] = sample[0];
                streams[v * 4 + 3] = 1F;
            }
            // Only triangles with some water on them; vertices renumbered to the ones used.
            int[] source = ground.copyIndices();
            int[] remap = new int[count];
            Arrays.fill(remap, -1);
            int[] indices = new int[source.length];
            int kept = 0, used = 0;
            for (int t = 0; t < source.length; t += 3) {
                int a = source[t], b = source[t + 1], c = source[t + 2];
                if (covered[a] <= 0F && covered[b] <= 0F && covered[c] <= 0F) {
                    continue;
                }
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = source[t + corner];
                    if (remap[vertex] < 0) {
                        remap[vertex] = used++;
                    }
                    indices[kept++] = remap[vertex];
                }
            }
            if (kept == 0) {
                return WaterMeshData.EMPTY;
            }
            float[] lights = ground.copyLights();
            float[] outPositions = new float[used * 3], outNormals = new float[used * 3];
            float[] outLights = new float[used * 4], outFlows = new float[used * 4], outStreams = new float[used * 4];
            for (int v = 0; v < count; v++) {
                int to = remap[v];
                if (to < 0) {
                    continue;
                }
                if (covered[v] <= 0F) {
                    // An edge vertex with no water near it (fully faded out): just off the ground, facing away from it.
                    groundNormal(positions[v * 3] / cubeSize, positions[v * 3 + 1] / cubeSize,
                            positions[v * 3 + 2] / cubeSize, normals, v * 3);
                    for (int axis = 0; axis < 3; axis++) {
                        positions[v * 3 + axis] += normals[v * 3 + axis] * SHEET_LIFT * cubeSize;
                    }
                    streams[v * 4 + 3] = 1F;
                }
                System.arraycopy(positions, v * 3, outPositions, to * 3, 3);
                System.arraycopy(normals, v * 3, outNormals, to * 3, 3);
                System.arraycopy(lights, v * 4, outLights, to * 4, 4);
                System.arraycopy(flows, v * 4, outFlows, to * 4, 4);
                System.arraycopy(streams, v * 4, outStreams, to * 4, 4);
            }
            return new WaterMeshData(outPositions, outNormals, outLights, outFlows, outStreams,
                    Arrays.copyOf(indices, kept), used, kept / 3);
        }

        /**
         * Blends the sheet water around a point on the terrain.
         * <br/><br/>
         * A point covers terrain up to its water's height ({@link #sheetTop}), so a bank beside a stream stays dry
         * above the water. Water below the terrain here neither covers it nor counts as dry ground: on a steep face
         * the water running down it sits a cell or two below each point of the face, and the face is still covered
         * by the water higher up. Water behind the ground here (the far side of a thin wall) doesn't count either.
         * @param normal The ground's outward normal at the point, at {@code at}.
         * @param out Coverage (0 to 1: how much of the terrain around is under sheet water, eased so the sheet's
         *            edge fades over about a cell), depth, how far it has fallen, how much it carries.
         * @return False if no sheet water is within reach.
         * */
        private boolean sheetAt(float px, float py, float pz, float[] normal, int at, float[] out) {
            float terrain = 0F, wet = 0F, depth = 0F, fall = 0F, fallWeight = 0F, carry = 0F;
            int ax = (int) Math.ceil(px - SHEET_REACH), bx = (int) Math.floor(px + SHEET_REACH);
            int ay = (int) Math.ceil(py - SHEET_REACH), by = (int) Math.floor(py + SHEET_REACH);
            int az = (int) Math.ceil(pz - SHEET_REACH), bz = (int) Math.floor(pz + SHEET_REACH);
            for (int lx = ax; lx <= bx; lx++) {
                for (int ly = ay; ly <= by; ly++) {
                    for (int lz = az; lz <= bz; lz++) {
                        if (!field.contains(lx, ly, lz)) {
                            continue;
                        }
                        float dx = lx - px, dy = ly - py, dz = lz - pz;
                        float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (distance >= SHEET_REACH || !onTerrain(lx, ly, lz)
                                || dx * normal[at] + dy * normal[at + 1] + dz * normal[at + 2] < -BEHIND) {
                            // (Behind the ground here: on the far side of a thin wall, say. Its water doesn't wet
                            // this side.)
                            continue;
                        }
                        float weight = (SHEET_REACH - distance) * (SHEET_REACH - distance);
                        int i = index(lx - startX, ly - startY, lz - startZ);
                        // A fall drawn in the open beside the ground is neither wet ground nor dry, except where it
                        // starts: the sheet feeding it runs on until the fall takes over (the fall fades in there).
                        boolean fallStart = hanging[i] && (ly + 1 < startY + sizeY ? !hanging[i + sizeZ]
                                : field.fallAbove(lx, lz) == 0);
                        if (hanging[i] && !fallStart) {
                            continue;
                        }
                        boolean sheet = !Float.isNaN(sheetDepth[i]) || fallStart;
                        boolean wetHere = sheet || !Float.isNaN(levels[i]);
                        // Water drawn as a level counts as covering the ground too: a sheet runs on under the edge of
                        // a pool rather than ending short of it. Water covers terrain only up to its own surface: a
                        // stream doesn't climb the banks beside it. Water lower than this point of the terrain
                        // doesn't reach it, but isn't dry ground either: it doesn't count (so a fall down a face
                        // carries on down to the pool at its foot).
                        float top = fallStart ? ly + 0.5F : sheet ? sheetTop[i] : levels[i];
                        if (wetHere && py > top + SHEET_CLIMB) {
                            continue;
                        }
                        terrain += weight;
                        if (wetHere) {
                            float shown = weight * (fallStart ? 1F : sheet ? sheetShow[i] : 1F);
                            wet += shown;
                            depth += shown * (fallStart ? FALL_STANDOFF : sheet ? sheetDepth[i] : 0F);
                            if (falling[i]) {
                                fall += weight * fallen[i];
                                carry += weight * carried[i];
                                fallWeight += weight;
                            }
                        }
                    }
                }
            }
            if (wet <= 0F || terrain <= 0F) {
                return false;
            }
            float cover = wet / terrain;
            out[0] = smoothstep(0.2F, 0.75F, cover);
            out[1] = Math.min(0.5F, depth / wet);
            out[2] = fallWeight > 0F ? fall / fallWeight : 0F;
            out[3] = fallWeight > 0F ? carry / fallWeight : 0F;
            return out[0] > 0F;
        }

        private static float smoothstep(float edge0, float edge1, float x) {
            float t = Math.max(0F, Math.min(1F, (x - edge0) / (edge1 - edge0)));
            return t * t * (3F - 2F * t);
        }

        /**
         * Writes how far (x, z) to move a fall's vertex at a position so it lies just off the ground beside it (as far
         * out as a fall drawn as a sheet on a wall), where that ground is near: fully within {@link #HUG_START} cells, fading out
         * by {@link #HUG_END}. A fall hugs a wall, or a ball's side, until the ground falls away under it and it
         * leaves it. Only sideways (the fall's layers meet at the same heights), and only beside ground that faces
         * sideways enough, not a floor or a ceiling, and not down (an overhang).
         * */
        void hug(float px, float py, float pz, float[] out) {
            out[0] = 0F;
            out[1] = 0F;
            float h = 0.5F;
            float gx = (density(px + h, py, pz) - density(px - h, py, pz)) / (2F * h);
            float gy = (density(px, py + h, pz) - density(px, py - h, pz)) / (2F * h);
            float gz = (density(px, py, pz + h) - density(px, py, pz - h)) / (2F * h);
            float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            float sideways = (float) Math.sqrt(gx * gx + gz * gz);
            if (length < 1e-5F || sideways / length < 0.3F) {
                return;
            }
            // Distance to the ground (density rises into it, up its gradient).
            float distance = (field.getIsoLevel() - density(px, py, pz)) / length;
            float standoff = FALL_STANDOFF + SHEET_LIFT;
            if (distance <= standoff || distance >= HUG_END) {
                return;
            }
            // Not under an overhang (ground facing down): water leaving the lip of an undercut falls clear of the face
            // cutting back below it, where water running over a ball's shoulder follows it round.
            float overhang = smoothstep(0.05F, 0.3F, gy / length);
            float move = Math.min(1F, (distance - standoff) / (sideways / length))
                    * (1F - smoothstep(HUG_START, HUG_END, distance)) * (1F - overhang);
            out[0] = gx / sideways * move;
            out[1] = gz / sideways * move;
        }

        /**
         * Writes the terrain's outward normal at a position: against the density's gradient.
         * */
        private void groundNormal(float px, float py, float pz, float[] out, int offset) {
            float h = 0.5F;
            float gx = density(px + h, py, pz) - density(px - h, py, pz);
            float gy = density(px, py + h, pz) - density(px, py - h, pz);
            float gz = density(px, py, pz + h) - density(px, py, pz - h);
            float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            if (length < 1e-6F) {
                out[offset + 1] = 1F;
                return;
            }
            out[offset] = -gx / length;
            out[offset + 1] = -gy / length;
            out[offset + 2] = -gz / length;
        }

        /**
         * @return The density interpolated at a position (trilinear), clamped to the snapshot.
         * */
        private float density(float px, float py, float pz) {
            float sx = Math.max(0F, Math.min(sizeX - 1.001F, px - startX));
            float sy = Math.max(0F, Math.min(sizeY - 1.001F, py - startY));
            float sz = Math.max(0F, Math.min(sizeZ - 1.001F, pz - startZ));
            int x0 = (int) sx, y0 = (int) sy, z0 = (int) sz;
            float fx = sx - x0, fy = sy - y0, fz = sz - z0;
            int lx = startX + x0, ly = startY + y0, lz = startZ + z0;
            float c00 = lerp(field.density(lx, ly, lz), field.density(lx + 1, ly, lz), fx);
            float c10 = lerp(field.density(lx, ly + 1, lz), field.density(lx + 1, ly + 1, lz), fx);
            float c01 = lerp(field.density(lx, ly, lz + 1), field.density(lx + 1, ly, lz + 1), fx);
            float c11 = lerp(field.density(lx, ly + 1, lz + 1), field.density(lx + 1, ly + 1, lz + 1), fx);
            return lerp(lerp(c00, c10, fy), lerp(c01, c11, fy), fz);
        }

        /**
         * Walks each column from the top down, counting how far each falling point's water has fallen: from the top
         * of its stream, or from above the snapshot if the stream comes in through the top.
         * */
        private void findFallen() {
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    float count = 0F;
                    for (int y = sizeY - 1; y >= 0; y--) {
                        int i = index(x, y, z);
                        if (!falling[i]) {
                            count = 0F;
                            continue;
                        }
                        if (count == 0F && y == sizeY - 1) {
                            count = field.fallAbove(startX + x, startZ + z);
                        }
                        count++;
                        fallen[i] = count;
                    }
                }
            }
        }

        /**
         * Writes how far the water at a vertex has fallen and how much its stream carries: blended from the falling
         * points around it (0, 0 if there are none).
         * */
        void stream(float px, float py, float pz, float[] out, int offset) {
            int x0 = (int) Math.floor(px) - startX, y0 = (int) Math.floor(py) - startY;
            int z0 = (int) Math.floor(pz) - startZ;
            float fx = px - (float) Math.floor(px), fy = py - (float) Math.floor(py);
            float fz = pz - (float) Math.floor(pz);
            float weights = 0F, distance = 0F, amount = 0F;
            for (int corner = 0; corner < 8; corner++) {
                int x = x0 + (corner & 1), y = y0 + ((corner >> 1) & 1), z = z0 + ((corner >> 2) & 1);
                if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) {
                    continue;
                }
                int i = index(x, y, z);
                if (!falling[i]) {
                    continue;
                }
                float weight = ((corner & 1) == 1 ? fx : 1F - fx) * (((corner >> 1) & 1) == 1 ? fy : 1F - fy)
                        * (((corner >> 2) & 1) == 1 ? fz : 1F - fz);
                weights += weight;
                distance += fallen[i] * weight;
                amount += carried[i] * weight;
            }
            if (weights > 1e-4F) {
                out[offset] = distance / weights;
                out[offset + 1] = amount / weights;
            }
            // Not a sheet: z (coverage) and w (sheet) stay 0.
        }

        /**
         * Ground right under water whose level is above the ground, where the water's own point is outside (the sheet
         * is thinner than the gap between the two points), counts as inside, so the sheet gets drawn.
         * */
        private void holdThinSheets() {
            for (int x = 0; x < sizeX; x++) {
                for (int y = 0; y < sizeY - 1; y++) {
                    for (int z = 0; z < sizeZ; z++) {
                        int i = index(x, y, z), above = index(x, y + 1, z);
                        int lx = startX + x, ly = startY + y, lz = startZ + z;
                        boolean wet = !Float.isNaN(levels[above]) || !Float.isNaN(shore[above])
                                || !Float.isNaN(shore[i]);
                        if (values[i] < 0F && values[above] < 0F && wet && !field.isOpen(lx, ly, lz)
                                && water[i] > 0F) {
                            values[i] = FORCED_INSIDE;
                        }
                    }
                }
            }
        }

        /**
         * Spreads still water's levels sideways over the shore, a cell per round: into ground whose surface (between
         * it and the open point above) is below the level, and into dry points resting on such ground.
         * */
        private float[] spreadOverShore() {
            float[] spread = levels.clone();
            // The ground each level stands on: spreading goes only to ground at least as high, so a level runs up a
            // shore to meet the terrain but never out over a slope falling away from it.
            float[] grounds = runGround.clone();
            for (int round = 0; round < SHORE_REACH; round++) {
                float[] next = spread.clone();
                float[] nextGrounds = grounds.clone();
                boolean changed = false;
                for (int x = 0; x < sizeX; x++) {
                    for (int y = 0; y < sizeY; y++) {
                        for (int z = 0; z < sizeZ; z++) {
                            int i = index(x, y, z);
                            if (!Float.isNaN(spread[i])) {
                                continue;
                            }
                            int lx = startX + x, ly = startY + y, lz = startZ + z;
                            float ground;
                            if (!field.isOpen(lx, ly, lz) && field.contains(lx, ly + 1, lz)
                                    && field.isOpen(lx, ly + 1, lz) && field.water(lx, ly + 1, lz) <= 0) {
                                ground = groundHeight(lx, ly + 1, lz);
                            } else if (field.isOpen(lx, ly, lz) && field.water(lx, ly, lz) <= 0
                                    && field.contains(lx, ly - 1, lz) && !field.isOpen(lx, ly - 1, lz)) {
                                ground = groundHeight(lx, ly, lz);
                            } else {
                                continue;
                            }
                            float level = Float.NaN;
                            int[][] sides = {{x - 1, z}, {x + 1, z}, {x, z - 1}, {x, z + 1}};
                            for (int[] side : sides) {
                                if (side[0] < 0 || side[1] < 0 || side[0] >= sizeX || side[1] >= sizeZ) {
                                    continue;
                                }
                                int j = index(side[0], y, side[1]);
                                if (!Float.isNaN(spread[j]) && ground >= grounds[j] - 0.05F) {
                                    level = higher(level, spread[j]);
                                }
                            }
                            if (!Float.isNaN(level) && ground < level - SHORE_DEPTH && level > ly - 1F) {
                                next[i] = level;
                                nextGrounds[i] = ground;
                                changed = true;
                            }
                        }
                    }
                }
                spread = next;
                grounds = nextGrounds;
                if (!changed) {
                    break;
                }
            }
            // Only the spread: the points' own levels stay in levels.
            for (int i = 0; i < spread.length; i++) {
                if (!Float.isNaN(levels[i])) {
                    spread[i] = Float.NaN;
                }
            }
            return spread;
        }

        /**
         * @return Where the surface crosses an edge, as a fraction from a to b: the root of the smaller of the two
         * parts (the water's level and the terrain's open space), each interpolated linearly. Interpolating their
         * minimum instead would pull shallow surfaces toward the ground. A corner held inside for a thin sheet has no
         * such root; the level's root is used, or the open space's, or the middle.
         * */
        float crossing(int ax, int ay, int az, int bx, int by, int bz, float valueA, float valueB, float iso) {
            int a = index(ax - startX, ay - startY, az - startZ), b = index(bx - startX, by - startY, bz - startZ);
            float wa = water[a], wb = water[b], oa = open[a], ob = open[b];
            float tWater = root(wa, wb), tOpen = root(oa, ob);
            if ((valueA == FORCED_INSIDE || valueB == FORCED_INSIDE) && !Float.isNaN(tWater)) {
                // A thin sheet between the ground and its level: the level is the surface.
                return tWater;
            }
            boolean waterValid = !Float.isNaN(tWater) && oa + (ob - oa) * tWater >= -1e-4F;
            boolean openValid = !Float.isNaN(tOpen) && wa + (wb - wa) * tOpen >= -1e-4F;
            if (waterValid && openValid) {
                // Both: the one nearer the inside end.
                return valueA >= iso ? Math.min(tWater, tOpen) : Math.max(tWater, tOpen);
            }
            if (waterValid) {
                return tWater;
            }
            if (openValid) {
                return tOpen;
            }
            if (!Float.isNaN(tWater)) {
                return tWater;
            }
            return Float.isNaN(tOpen) ? 0.5F : tOpen;
        }

        private static float root(float a, float b) {
            if ((a >= 0F) == (b >= 0F) || a == b) {
                return Float.NaN;
            }
            return a / (a - b);
        }

        /**
         * Writes the outward normal at a vertex: from whichever part shapes the surface there (the level, or the
         * terrain clip), so surfaces near the shore aren't tilted by the other.
         * */
        void normal(float px, float py, float pz, float[] out, int offset) {
            boolean clipped = sample(open, px, py, pz) < sample(water, px, py, pz);
            float gx, gy, gz;
            if (clipped || nearStream(px, py, pz)) {
                float[] part = clipped ? open : water;
                gx = difference(part, px, py, pz, 1, 0, 0, false);
                gy = difference(part, px, py, pz, 0, 1, 0, false);
                gz = difference(part, px, py, pz, 0, 0, 1, false);
            } else {
                // A level surface: points with no water nearby (at -RANGE) would tilt it toward them, so differences
                // that would touch them go one way, or not at all.
                gx = difference(water, px, py, pz, 1, 0, 0, true);
                gy = difference(water, px, py, pz, 0, 1, 0, true);
                gz = difference(water, px, py, pz, 0, 0, 1, true);
            }
            float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            if (length < 1e-6F) {
                return;
            }
            // The field is positive inside the water: the outward normal points down its gradient.
            out[offset] = -gx / length;
            out[offset + 1] = -gy / length;
            out[offset + 2] = -gz / length;
        }

        /**
         * @return A part's change per cell along an axis at a position: centered, or (when avoiding points without
         * water) one-sided from the position, or 0.
         * */
        private float difference(float[] part, float px, float py, float pz, int ax, int ay, int az, boolean avoidDry) {
            float h = 0.5F;
            float plus = sample(part, px + ax * h, py + ay * h, pz + az * h);
            float minus = sample(part, px - ax * h, py - ay * h, pz - az * h);
            if (!avoidDry) {
                return plus - minus;
            }
            boolean plusDry = touchesDry(px + ax * h, py + ay * h, pz + az * h);
            boolean minusDry = touchesDry(px - ax * h, py - ay * h, pz - az * h);
            if (!plusDry && !minusDry) {
                return plus - minus;
            }
            float center = sample(part, px, py, pz);
            if (!plusDry) {
                return (plus - center) * 2F;
            }
            if (!minusDry) {
                return (center - minus) * 2F;
            }
            // Vertically the water part is a level, so it falls by a cell per cell.
            return ay != 0 ? -1F : 0F;
        }

        /**
         * @return True if any of the grid points around a position has no water near it (its water part is at the
         * bottom of the range).
         * */
        private boolean touchesDry(float px, float py, float pz) {
            return anyCorner(px, py, pz, i -> water[i] <= -RANGE + 1e-3F);
        }

        /**
         * @return True if any of the grid points around a position is falling water.
         * */
        private boolean nearStream(float px, float py, float pz) {
            return anyCorner(px, py, pz, i -> falling[i]);
        }

        private boolean anyCorner(float px, float py, float pz, java.util.function.IntPredicate test) {
            int x0 = (int) Math.floor(px) - startX, y0 = (int) Math.floor(py) - startY;
            int z0 = (int) Math.floor(pz) - startZ;
            for (int corner = 0; corner < 8; corner++) {
                int x = x0 + (corner & 1), y = y0 + ((corner >> 1) & 1), z = z0 + ((corner >> 2) & 1);
                if (x >= 0 && y >= 0 && z >= 0 && x < sizeX && y < sizeY && z < sizeZ && test.test(index(x, y, z))) {
                    return true;
                }
            }
            return false;
        }

        /**
         * @return A part of the field interpolated at a position (trilinear), clamped to the snapshot.
         * */
        private float sample(float[] part, float px, float py, float pz) {
            float sx = Math.max(0F, Math.min(sizeX - 1.001F, px - startX));
            float sy = Math.max(0F, Math.min(sizeY - 1.001F, py - startY));
            float sz = Math.max(0F, Math.min(sizeZ - 1.001F, pz - startZ));
            int x0 = (int) sx, y0 = (int) sy, z0 = (int) sz;
            float fx = sx - x0, fy = sy - y0, fz = sz - z0;
            float c00 = lerp(part[index(x0, y0, z0)], part[index(x0 + 1, y0, z0)], fx);
            float c10 = lerp(part[index(x0, y0 + 1, z0)], part[index(x0 + 1, y0 + 1, z0)], fx);
            float c01 = lerp(part[index(x0, y0, z0 + 1)], part[index(x0 + 1, y0, z0 + 1)], fx);
            float c11 = lerp(part[index(x0, y0 + 1, z0 + 1)], part[index(x0 + 1, y0 + 1, z0 + 1)], fx);
            return lerp(lerp(c00, c10, fy), lerp(c01, c11, fy), fz);
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        int index(int x, int y, int z) {
            return (x * sizeY + y) * sizeZ + z;
        }

        private float level(int lx, int ly, int lz) {
            return levels[index(lx - startX, ly - startY, lz - startZ)];
        }

        float at(int lx, int ly, int lz) {
            if (!field.contains(lx, ly, lz)) {
                return -RANGE;
            }
            return values[index(lx - startX, ly - startY, lz - startZ)];
        }

        /**
         * Walks each column from the top down, giving every still-water point its run's level.
         * */
        private void findLevels() {
            Arrays.fill(levels, Float.NaN);
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    int lx = startX + x, lz = startZ + z;
                    boolean inRun = false;
                    float runLevel = Float.NaN;
                    for (int y = sizeY - 1; y >= 0; y--) {
                        int ly = startY + y;
                        if (!field.isPool(lx, ly, lz)) {
                            inRun = false;
                            if (field.isFalling(lx, ly, lz)) {
                                anyWater = true;
                            }
                            continue;
                        }
                        if (!inRun) {
                            runLevel = y == sizeY - 1 ? field.levelAbove(lx, lz) : Float.NaN;
                            if (Float.isNaN(runLevel)) {
                                if (isLanding(lx, ly, lz)) {
                                    // Not the top of the pool's run: the run starts below it.
                                    continue;
                                }
                                runLevel = topLevel(lx, ly, lz);
                            }
                            inRun = true;
                        }
                        if (!Float.isNaN(runLevel)) {
                            levels[index(x, y, z)] = runLevel;
                            anyWater = true;
                        }
                    }
                }
            }
        }

        /**
         * @return True if a point is water where a fall in the open lands on a pool: less than half a cell over the
         * pool's top, or a mound of more with the pool around it lower, with a fall drawn as a ribbon coming down into
         * it. It is the fall's splash, which the ribbon
         * reaches down through, not part of the pool: counted in the pool's level, it would raise a bump on the pool's
         * surface under every fall. (Under a fall down a wall, drawn as a sheet, it stays: the sheet runs on into it.)
         * */
        boolean isLanding(int lx, int ly, int lz) {
            if (!field.contains(lx, ly + 1, lz) || !field.contains(lx, ly - 1, lz)
                    || !hanging[index(lx - startX, ly + 1 - startY, lz - startZ)] || !field.isPool(lx, ly - 1, lz)) {
                return false;
            }
            if (field.water(lx, ly, lz) < WATER_FULL / 2) {
                return true;
            }
            // Or more, piled up where it lands faster than it spreads: a mound, the pool around it lower.
            int lower = 0;
            for (int side = 0; side < 4; side++) {
                int x = lx + (side == 0 ? 1 : side == 1 ? -1 : 0), z = lz + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (!field.contains(x, ly, z) || (field.isOpen(x, ly, z) && field.water(x, ly, z) < WATER_FULL / 2)) {
                    lower++;
                }
            }
            return lower >= 3;
        }

        /**
         * @return Where the terrain surface is under an open point whose point below is solid (section-local y).
         * */
        float groundUnder(int lx, int ly, int lz) {
            return groundHeight(lx, ly, lz);
        }

        /**
         * Walks each column from the bottom up, giving every still-water point the height of the ground its run rests
         * on.
         * */
        private void findRunGround() {
            Arrays.fill(runGround, Float.NaN);
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    int lx = startX + x, lz = startZ + z;
                    float ground = Float.NaN;
                    for (int y = 0; y < sizeY; y++) {
                        int ly = startY + y;
                        if (Float.isNaN(levels[index(x, y, z)])) {
                            ground = Float.NaN;
                            continue;
                        }
                        if (Float.isNaN(ground)) {
                            boolean resting = y > 0 && !field.isOpen(lx, ly - 1, lz);
                            ground = resting ? groundHeight(lx, ly, lz) : Float.NEGATIVE_INFINITY;
                        }
                        runGround[index(x, y, z)] = ground;
                    }
                }
            }
        }

        /**
         * @return The level of a run whose top is this point: half a cell below it plus its fill, or, for a single
         * point resting on the ground, the ground plus its fill of the space between the ground and its cell's top.
         * NaN if it is too thin to draw.
         * */
        private float topLevel(int lx, int ly, int lz) {
            float fill = fraction(field.water(lx, ly, lz));
            boolean single = !field.contains(lx, ly - 1, lz) || !field.isPool(lx, ly - 1, lz);
            if (single && field.contains(lx, ly - 1, lz) && !field.isOpen(lx, ly - 1, lz)) {
                float ground = groundHeight(lx, ly, lz);
                float level = ground + fill * (ly + 0.5F - ground);
                // A level from MIN_DEPTH up; once drawn, until it is thinner than the hide depth (hysteresis). Thinner
                // water, and a single layer of water moving over the ground, is a sheet on the terrain instead.
                boolean drawn = (field.state(lx, ly, lz) & WaterMotion.DRAWN) != 0;
                float threshold = drawn ? WaterMotion.HIDE_DEPTH : MIN_DEPTH;
                if (level - ground < threshold || field.velocity(lx, ly, lz) != 0) {
                    sheetLevel[index(lx - startX, ly - startY, lz - startZ)] = level;
                    return Float.NaN;
                }
                return level;
            }
            return ly - 0.5F + fill;
        }

        /**
         * @return Where the terrain surface crosses between an open point and the solid point below it.
         * */
        private float groundHeight(int lx, int ly, int lz) {
            float iso = field.getIsoLevel();
            float below = field.density(lx, ly - 1, lz), here = field.density(lx, ly, lz);
            float t = Math.abs(here - below) < 1e-6F ? 0.5F : (iso - below) / (here - below);
            return ly - 1 + Math.max(0F, Math.min(1F, t));
        }

        /**
         * @return How far below the water's level the point is, in cells, from -RANGE to RANGE.
         * */
        private float levelValue(int lx, int ly, int lz) {
            float own = level(lx, ly, lz);
            if (!Float.isNaN(own)) {
                return clamp(own - ly);
            }
            int i = index(lx - startX, ly - startY, lz - startZ);
            float spread = shore[i];
            if (!Float.isNaN(spread)) {
                return clamp(spread - ly);
            }
            if (!Float.isNaN(sheetLevel[i])) {
                // A sheet isn't drawn here, but a level beside it slopes down to its height.
                return clamp(sheetLevel[i] - ly);
            }
            if (!field.isOpen(lx, ly, lz)) {
                // Ground beside or under still water takes its level; the terrain clip trims it to the ground.
                float best = Float.NaN;
                best = higher(best, neighborLevel(lx + 1, ly, lz));
                best = higher(best, neighborLevel(lx - 1, ly, lz));
                best = higher(best, neighborLevel(lx, ly, lz + 1));
                best = higher(best, neighborLevel(lx, ly, lz - 1));
                best = higher(best, neighborLevel(lx, ly + 1, lz));
                return Float.isNaN(best) ? -RANGE : clamp(best - ly);
            }
            // A dry point: just above still water, the surface is below it. Resting on the ground beside water, it
            // takes the water's level: the surface carries on flat until the terrain clip meets it at the ground.
            if (field.contains(lx, ly - 1, lz)) {
                float below = neighborLevel(lx, ly - 1, lz);
                if (!Float.isNaN(below)) {
                    return clamp(below - ly);
                }
                if (!field.isOpen(lx, ly - 1, lz)) {
                    float beside = levelBeside(lx, ly, lz);
                    return Float.isNaN(beside) ? -RANGE : clamp(beside - ly);
                }
            }
            return -RANGE;
        }

        /**
         * @return The highest level of still water beside a point, or one below and beside it; NaN if none.
         * */
        private float levelBeside(int lx, int ly, int lz) {
            float best = Float.NaN;
            for (int dy = -1; dy <= 0; dy++) {
                best = higher(best, neighborLevel(lx + 1, ly + dy, lz));
                best = higher(best, neighborLevel(lx - 1, ly + dy, lz));
                best = higher(best, neighborLevel(lx, ly + dy, lz + 1));
                best = higher(best, neighborLevel(lx, ly + dy, lz - 1));
            }
            return best;
        }

        /**
         * @return A point's level: its run's, or one spread to it over the shore; NaN if none or outside.
         * */
        private float neighborLevel(int lx, int ly, int lz) {
            if (!field.contains(lx, ly, lz)) {
                return Float.NaN;
            }
            int i = index(lx - startX, ly - startY, lz - startZ);
            return Float.isNaN(levels[i]) ? shore[i] : levels[i];
        }

        /**
         * @return How much water a point's stream carries, for its width: a falling point's water averaged with the
         * falling points above and below it (water falls in packets a cell a tick, and the stream shouldn't pulse),
         * then with the falling points beside it (a curtain is evened out, rather than ribbed), and a dry point
         * between two falling ones bridges them. 0 where there is no stream.
         * */
        private int streamAmount(int lx, int ly, int lz) {
            int above = fallingWater(lx, ly + 1, lz), below = fallingWater(lx, ly - 1, lz);
            int own = fallingWater(lx, ly, lz);
            if (own > 0) {
                int amount = Math.max(own / 2, (above + 2 * own + below) / 4);
                int sides = 0, count = 0;
                int[] beside = {fallingWater(lx + 1, ly, lz), fallingWater(lx - 1, ly, lz),
                        fallingWater(lx, ly, lz + 1), fallingWater(lx, ly, lz - 1)};
                for (int side : beside) {
                    if (side > 0) {
                        sides += side;
                        count++;
                    }
                }
                return count == 0 ? amount : Math.max(1, (2 * amount + sides) / (2 + count));
            }
            if (above > 0 && below > 0 && field.isOpen(lx, ly, lz) && field.water(lx, ly, lz) <= 0) {
                return (above + below) / 2;
            }
            return 0;
        }

        /**
         * @return A falling point's water, if it falls far enough to draw as a stream: two cells of open space below
         * it. A step of one cell (water running down a slope) is drawn by the terrain's film instead.
         * */
        private int fallingWater(int lx, int ly, int lz) {
            if (!field.contains(lx, ly, lz) || !field.isFalling(lx, ly, lz)) {
                return 0;
            }
            if (field.contains(lx, ly - 2, lz) && !field.isOpen(lx, ly - 2, lz)) {
                return 0;
            }
            return field.water(lx, ly, lz);
        }

        /**
         * @return The terrain's open space at a point, as a distance in cells: positive in the air, negative in the
         * ground (density over the length of its gradient).
         * */
        private float air(int lx, int ly, int lz) {
            float density = field.density(lx, ly, lz);
            float gx = gradient(lx + 1, ly, lz, lx - 1, ly, lz);
            float gy = gradient(lx, ly + 1, lz, lx, ly - 1, lz);
            float gz = gradient(lx, ly, lz + 1, lx, ly, lz - 1);
            float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            return clamp((field.getIsoLevel() - density) / Math.max(length, 0.05F));
        }

        /**
         * @return The density's change per cell between two points either side of a third, or one-sided at the
         * snapshot's edge.
         * */
        private float gradient(int ax, int ay, int az, int bx, int by, int bz) {
            boolean a = field.contains(ax, ay, az), b = field.contains(bx, by, bz);
            if (a && b) {
                return (field.density(ax, ay, az) - field.density(bx, by, bz)) * 0.5F;
            }
            int cx = (ax + bx) / 2, cy = (ay + by) / 2, cz = (az + bz) / 2;
            if (a) {
                return field.density(ax, ay, az) - field.density(cx, cy, cz);
            }
            if (b) {
                return field.density(cx, cy, cz) - field.density(bx, by, bz);
            }
            return 0F;
        }

        private static float clamp(float value) {
            return Math.max(-RANGE, Math.min(RANGE, value));
        }

        private static float higher(float a, float b) {
            if (Float.isNaN(a)) {
                return b;
            }
            return Float.isNaN(b) ? a : Math.max(a, b);
        }
    }

    /**
     * Writes a vertex's velocity (x, z), falling weight and impact: the velocities of the eight grid points around it,
     * blended by distance, and the strongest nearby impact, fading over {@link SectionField#IMPACT_REACH} cells.
     * */
    private static void vertexFlow(SectionField field, float px, float py, float pz, float[] out, int offset) {
        int x0 = (int) Math.floor(px), y0 = (int) Math.floor(py), z0 = (int) Math.floor(pz);
        float fx = px - x0, fy = py - y0, fz = pz - z0;
        float vx = 0F, down = 0F, vz = 0F;
        for (int corner = 0; corner < 8; corner++) {
            int cx = x0 + (corner & 1), cy = y0 + ((corner >> 1) & 1), cz = z0 + ((corner >> 2) & 1);
            if (!field.contains(cx, cy, cz)) {
                continue;
            }
            int packed = field.velocity(cx, cy, cz);
            if (packed == 0) {
                continue;
            }
            float weight = ((corner & 1) == 1 ? fx : 1F - fx) * (((corner >> 1) & 1) == 1 ? fy : 1F - fy)
                    * (((corner >> 2) & 1) == 1 ? fz : 1F - fz);
            vx += WaterMotion.x(packed) * weight;
            down += WaterMotion.down(packed) * weight;
            vz += WaterMotion.z(packed) * weight;
        }
        out[offset] = vx;
        out[offset + 1] = vz;
        out[offset + 2] = Math.max(0F, Math.min(1F, down / FULL_FALL_SPEED));
        float impact = 0F;
        int[] impacts = field.getImpacts();
        for (int i = 0; i < impacts.length; i += 4) {
            float dx = impacts[i] - px, dy = impacts[i + 1] - py, dz = impacts[i + 2] - pz;
            float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float reach = Math.max(0F, 1F - distance / (SectionField.IMPACT_REACH + 0.5F));
            impact = Math.max(impact, impacts[i + 3] / 255F * reach);
        }
        out[offset + 3] = impact;
    }
}
