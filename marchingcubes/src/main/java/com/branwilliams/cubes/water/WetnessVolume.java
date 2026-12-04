package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.cubes.world.ChunkColumn;
import com.branwilliams.cubes.world.GridKey;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import static com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;

/**
 * Water on the terrain around the camera, for the terrain shader: a volume of {@link #SIZE_X} x {@link #SIZE_Y} x
 * {@link #SIZE_Z} grid points, four bytes each, addressed toroidally (a point's texel is its coordinates modulo the
 * size), so when the camera moves only the new slices are filled.
 * <ul>
 *     <li><b>R, wetness:</b> 255 while the point holds water; when its water goes, it dries to 0 over
 *     {@link #DRY_SECONDS}.</li>
 *     <li><b>G, film:</b> how much water the point holds, 0 to 255 for 0 to {@link #FILM_FULL} (a quarter cell):
 *     thin water is drawn on the terrain from this, not as geometry.</li>
 *     <li><b>B, A, flow:</b> the water's velocity along x and z, 128 for still, {@link #FLOW_SCALE} per cell a
 *     second.</li>
 * </ul>
 * The world reports changes of water and columns loading; velocities are read from the simulation. Changed bricks of
 * 16 cubed are uploaded a few at a time.
 */
public final class WetnessVolume implements MarchingCubeWorld.WaterListener, Destructible {

    public static final int SIZE_X = 128, SIZE_Y = 64, SIZE_Z = 128;

    public static final float DRY_SECONDS = 30F;

    /** The water that fills the film channel: a quarter cell. */
    public static final int FILM_FULL = WATER_FULL / 4;

    /** Flow channel units per cell a second. */
    public static final float FLOW_SCALE = 60F;

    private static final int CHANNELS = 4;

    private static final int BRICK = 16;

    private static final int BRICKS_X = SIZE_X / BRICK, BRICKS_Y = SIZE_Y / BRICK, BRICKS_Z = SIZE_Z / BRICK;

    /** Bricks uploaded a frame at most. */
    private static final int UPLOADS_PER_FRAME = 24;

    /** The camera may wander this far (in points) from the window's center before it moves. */
    private static final int RECENTER_DISTANCE = 16;

    /** How often drying points are updated, in seconds. */
    private static final double DRY_STEP = 0.25;

    private final byte[] values = new byte[SIZE_X * SIZE_Y * SIZE_Z * CHANNELS];

    private final boolean[] dirtyBricks = new boolean[BRICKS_X * BRICKS_Y * BRICKS_Z];

    /** Points drying, by texel index, with the time their water went. */
    private final Map<Integer, Double> drying = new HashMap<>();

    /** Texels whose flow channels were set, to be stilled once their water stops. */
    private Set<Integer> flowing = new HashSet<>();

    private Set<Integer> stillFlowing = new HashSet<>();

    /** The window's lowest corner, in grid points. */
    private final Vector3i origin = new Vector3i(Integer.MIN_VALUE / 2);

    private MarchingCubeWorld world;

    private final int texture;

    private double time;

    private double sinceDry;

    private long lastTick = -1;

    private final ByteBuffer brick = MemoryUtil.memAlloc(BRICK * BRICK * BRICK * CHANNELS);

    public WetnessVolume() {
        for (int i = 0; i < values.length; i += CHANNELS) {
            values[i + 2] = (byte) 128;
            values[i + 3] = (byte) 128;
        }
        texture = glGenTextures();
        glBindTexture(GL_TEXTURE_3D, texture);
        ByteBuffer initial = MemoryUtil.memAlloc(values.length);
        try {
            initial.put(values).flip();
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGBA8, SIZE_X, SIZE_Y, SIZE_Z, 0, GL_RGBA, GL_UNSIGNED_BYTE, initial);
        } finally {
            MemoryUtil.memFree(initial);
        }
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_T, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_R, GL_REPEAT);
        glBindTexture(GL_TEXTURE_3D, 0);
    }

    /**
     * Follows the camera, dries points, takes the simulation's velocities, and uploads changed bricks.
     * */
    public void update(MarchingCubeWorld world, Vector3f camera, double deltaSeconds) {
        if (this.world != world) {
            this.world = world;
            world.setWaterListener(this);
            origin.set(Integer.MIN_VALUE / 2);
            lastTick = -1;
        }
        time += deltaSeconds;
        int cx = world.toNearestGrid(camera.x), cy = world.toNearestGrid(camera.y), cz = world.toNearestGrid(camera.z);
        int centerX = origin.x + SIZE_X / 2, centerY = origin.y + SIZE_Y / 2, centerZ = origin.z + SIZE_Z / 2;
        if (Math.abs(cx - centerX) > RECENTER_DISTANCE || Math.abs(cy - centerY) > RECENTER_DISTANCE
                || Math.abs(cz - centerZ) > RECENTER_DISTANCE) {
            moveTo(cx - SIZE_X / 2, cy - SIZE_Y / 2, cz - SIZE_Z / 2);
        }
        sinceDry += deltaSeconds;
        if (sinceDry >= DRY_STEP) {
            sinceDry = 0;
            dry();
        }
        WaterSimulation simulation = world.getWater();
        if (simulation != null && simulation.getTicks() != lastTick) {
            lastTick = simulation.getTicks();
            takeFlow(simulation.getMotion());
        }
        upload();
    }

    /**
     * Moves the window, filling the points that came into it from the world.
     * */
    private void moveTo(int x0, int y0, int z0) {
        int oldX = origin.x, oldY = origin.y, oldZ = origin.z;
        origin.set(x0, y0, z0);
        for (int x = x0; x < x0 + SIZE_X; x++) {
            boolean newX = x < oldX || x >= oldX + SIZE_X;
            for (int y = y0; y < y0 + SIZE_Y; y++) {
                boolean newY = y < oldY || y >= oldY + SIZE_Y;
                for (int z = z0; z < z0 + SIZE_Z; z++) {
                    if (newX || newY || z < oldZ || z >= oldZ + SIZE_Z) {
                        fill(x, y, z);
                    }
                }
            }
        }
    }

    /** Sets a point from the world, as if it had always been so. */
    private void fill(int x, int y, int z) {
        int texel = texel(x, y, z);
        drying.remove(texel);
        int amount = Math.max(0, world.getWater(x, y, z));
        set(texel, 0, amount > 0 ? 255 : 0, x, y, z);
        set(texel, 1, film(amount), x, y, z);
        set(texel, 2, 128, x, y, z);
        set(texel, 3, 128, x, y, z);
    }

    private static int film(int amount) {
        return Math.min(255, Math.round(amount * 255F / FILM_FULL));
    }

    private boolean inside(int x, int y, int z) {
        return x >= origin.x && x < origin.x + SIZE_X && y >= origin.y && y < origin.y + SIZE_Y && z >= origin.z
                && z < origin.z + SIZE_Z;
    }

    private static int texel(int x, int y, int z) {
        return (Math.floorMod(z, SIZE_Z) * SIZE_Y + Math.floorMod(y, SIZE_Y)) * SIZE_X + Math.floorMod(x, SIZE_X);
    }

    private void set(int texel, int channel, int value, int x, int y, int z) {
        int index = texel * CHANNELS + channel;
        if ((values[index] & 0xFF) == value) {
            return;
        }
        values[index] = (byte) value;
        int bx = Math.floorMod(x, SIZE_X) / BRICK, by = Math.floorMod(y, SIZE_Y) / BRICK;
        int bz = Math.floorMod(z, SIZE_Z) / BRICK;
        dirtyBricks[(bz * BRICKS_Y + by) * BRICKS_X + bx] = true;
    }

    @Override
    public void waterChanged(int x, int y, int z, int previous, int amount) {
        if (!inside(x, y, z)) {
            return;
        }
        int texel = texel(x, y, z);
        set(texel, 1, film(Math.max(0, amount)), x, y, z);
        if (amount > 0) {
            drying.remove(texel);
            set(texel, 0, 255, x, y, z);
        } else if (previous > 0) {
            drying.put(texel, time);
        }
    }

    @Override
    public void columnLoaded(ChunkColumn column) {
        int sizeX = world.getWorldProperties().getSectionDimensions().x;
        int sizeZ = world.getWorldProperties().getSectionDimensions().z;
        int x0 = column.getPos().x() * sizeX, z0 = column.getPos().z() * sizeZ;
        for (int x = x0; x < x0 + sizeX; x++) {
            for (int z = z0; z < z0 + sizeZ; z++) {
                for (int y = origin.y; y < origin.y + SIZE_Y; y++) {
                    if (inside(x, y, z)) {
                        fill(x, y, z);
                    }
                }
            }
        }
    }

    /**
     * Copies the simulation's velocities into the flow channels, and stills the texels whose water stopped.
     * */
    private void takeFlow(WaterMotion motion) {
        stillFlowing.clear();
        motion.forEachVelocity((key, packed) -> {
            int x = GridKey.x(key), y = GridKey.y(key), z = GridKey.z(key);
            if (!inside(x, y, z)) {
                return;
            }
            int texel = texel(x, y, z);
            set(texel, 2, flowByte(WaterMotion.x(packed)), x, y, z);
            set(texel, 3, flowByte(WaterMotion.z(packed)), x, y, z);
            stillFlowing.add(texel);
        });
        for (int texel : flowing) {
            if (!stillFlowing.contains(texel)) {
                int x = texel % SIZE_X, y = (texel / SIZE_X) % SIZE_Y, z = texel / (SIZE_X * SIZE_Y);
                set(texel, 2, 128, x, y, z);
                set(texel, 3, 128, x, y, z);
            }
        }
        Set<Integer> swap = flowing;
        flowing = stillFlowing;
        stillFlowing = swap;
    }

    private static int flowByte(float speed) {
        return Math.max(0, Math.min(255, 128 + Math.round(speed * FLOW_SCALE)));
    }

    private void dry() {
        Iterator<Map.Entry<Integer, Double>> entries = drying.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<Integer, Double> entry = entries.next();
            int texel = entry.getKey();
            float left = 1F - (float) ((time - entry.getValue()) / DRY_SECONDS);
            int value = Math.max(0, Math.round(254F * left));
            int x = texel % SIZE_X, y = (texel / SIZE_X) % SIZE_Y, z = texel / (SIZE_X * SIZE_Y);
            set(texel, 0, value, x, y, z);
            if (value == 0) {
                entries.remove();
            }
        }
    }

    private void upload() {
        int uploads = 0;
        glBindTexture(GL_TEXTURE_3D, texture);
        for (int b = 0; b < dirtyBricks.length && uploads < UPLOADS_PER_FRAME; b++) {
            if (!dirtyBricks[b]) {
                continue;
            }
            dirtyBricks[b] = false;
            uploads++;
            int bx = b % BRICKS_X, by = (b / BRICKS_X) % BRICKS_Y, bz = b / (BRICKS_X * BRICKS_Y);
            brick.clear();
            for (int z = 0; z < BRICK; z++) {
                for (int y = 0; y < BRICK; y++) {
                    int row = ((bz * BRICK + z) * SIZE_Y + by * BRICK + y) * SIZE_X + bx * BRICK;
                    brick.put(values, row * CHANNELS, BRICK * CHANNELS);
                }
            }
            brick.flip();
            glTexSubImage3D(GL_TEXTURE_3D, 0, bx * BRICK, by * BRICK, bz * BRICK, BRICK, BRICK, BRICK, GL_RGBA,
                    GL_UNSIGNED_BYTE, brick);
        }
        glBindTexture(GL_TEXTURE_3D, 0);
    }

    public int getTexture() {
        return texture;
    }

    /** @return The window's lowest corner, in grid points. */
    public Vector3i getOrigin() {
        return origin;
    }

    @Override
    public void destroy() {
        glDeleteTextures(texture);
        MemoryUtil.memFree(brick);
    }
}
