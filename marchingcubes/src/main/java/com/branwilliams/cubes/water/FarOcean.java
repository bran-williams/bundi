package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.ColumnGenerator;
import com.branwilliams.cubes.world.ColumnState;
import com.branwilliams.cubes.world.GridKey;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * The sea beyond the loaded area: one flat quad per column that isn't drawn, out to {@link #REACH} columns past the
 * render radius, where the generator's terrain at the column's center is below sea level. It sits at the generated
 * sea's level, so it meets the loaded water at the edge, and the water shader (sky reflection, waves, fog) draws it.
 * <br/><br/>
 * Whether a column is sea is sampled from the generator (two density samples at its center) and cached, a limited
 * number of new columns a frame. The mesh is rebuilt when the camera moves to another column, and every second as
 * columns become ready.
 */
public final class FarOcean {

    /** How many columns past the render radius the far sea reaches. */
    public static final int REACH = 20;

    /** At most this many new columns are sampled a frame. */
    private static final int SAMPLES_PER_FRAME = 128;

    private static final double REBUILD_SECONDS = 1.0;

    /** 1 sea, 0 land, -1 unknown, by column (packed by {@link GridKey} with y 0). */
    private final Map<Long, Integer> sea = new HashMap<>();

    private WaterMeshData mesh = WaterMeshData.EMPTY;

    private boolean changed;

    private int lastColumnX = Integer.MIN_VALUE, lastColumnZ = Integer.MIN_VALUE;

    private double sinceBuild;

    /**
     * Samples new columns and rebuilds the mesh when needed.
     * */
    public void update(MarchingCubeWorld world, Vector3f camera, int renderRadius, double deltaSeconds) {
        ColumnGenerator generator = world.getColumnGenerator();
        if (generator.getSeaLevel() == ColumnGenerator.NO_SEA) {
            if (!mesh.isEmpty()) {
                mesh = WaterMeshData.EMPTY;
                changed = true;
            }
            return;
        }
        int cx = world.toColumnX(camera.x), cz = world.toColumnZ(camera.z);
        int radius = renderRadius + REACH;
        int sampled = 0;
        boolean missing = false;
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                long key = GridKey.pack(x, 0, z);
                if (!sea.containsKey(key)) {
                    if (sampled >= SAMPLES_PER_FRAME) {
                        missing = true;
                        continue;
                    }
                    sea.put(key, generator.isSeaAt(x, z, world.getIsoLevel()));
                    sampled++;
                }
            }
        }
        sinceBuild += deltaSeconds;
        if (cx != lastColumnX || cz != lastColumnZ || sinceBuild >= REBUILD_SECONDS || (sampled > 0 && !missing)) {
            build(world, cx, cz, radius);
            lastColumnX = cx;
            lastColumnZ = cz;
            sinceBuild = 0;
        }
        if (sea.size() > 4 * (2 * radius + 1) * (2 * radius + 1)) {
            // Forget columns far behind.
            sea.keySet().removeIf(key -> Math.abs(GridKey.x(key) - cx) > radius * 2
                    || Math.abs(GridKey.z(key) - cz) > radius * 2);
        }
    }

    private void build(MarchingCubeWorld world, int cx, int cz, int radius) {
        int sizeX = world.getWorldProperties().getSectionDimensions().x;
        int sizeZ = world.getWorldProperties().getSectionDimensions().z;
        float cube = world.getCubeSize();
        float height = (world.getColumnGenerator().getSeaLevel() - 0.5F) * cube;
        int count = 0;
        int[] columns = new int[(2 * radius + 1) * (2 * radius + 1) * 2];
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                Integer isSea = sea.get(GridKey.pack(x, 0, z));
                ChunkColumn column = world.getColumn(x, z);
                boolean drawn = column != null && column.getState() == ColumnState.READY;
                if (isSea != null && isSea == 1 && !drawn) {
                    columns[count * 2] = x;
                    columns[count * 2 + 1] = z;
                    count++;
                }
            }
        }
        if (count == 0) {
            mesh = WaterMeshData.EMPTY;
            changed = true;
            return;
        }
        float[] positions = new float[count * 12], normals = new float[count * 12];
        float[] lights = new float[count * 16], flows = new float[count * 16];
        int[] indices = new int[count * 6];
        for (int i = 0; i < count; i++) {
            float x0 = columns[i * 2] * sizeX * cube, z0 = columns[i * 2 + 1] * sizeZ * cube;
            float x1 = x0 + sizeX * cube, z1 = z0 + sizeZ * cube;
            float[] corners = {x0, z0, x1, z0, x1, z1, x0, z1};
            for (int c = 0; c < 4; c++) {
                int v = i * 4 + c;
                positions[v * 3] = corners[c * 2];
                positions[v * 3 + 1] = height;
                positions[v * 3 + 2] = corners[c * 2 + 1];
                normals[v * 3 + 1] = 1F;
                // Full sky light, no block light.
                lights[v * 4] = 1F;
            }
            int base = i * 4;
            int[] quad = {base, base + 2, base + 1, base, base + 3, base + 2};
            System.arraycopy(quad, 0, indices, i * 6, 6);
        }
        mesh = new WaterMeshData(positions, normals, lights, flows, new float[count * 4 * 4], indices, count * 4,
                count * 2);
        changed = true;
    }

    /**
     * @return True once after the mesh changed (and should be uploaded again).
     * */
    public boolean takeChanged() {
        boolean was = changed;
        changed = false;
        return was;
    }

    public WaterMeshData getMesh() {
        return mesh;
    }
}
