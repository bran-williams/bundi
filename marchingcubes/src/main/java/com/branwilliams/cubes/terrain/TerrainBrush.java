package com.branwilliams.cubes.terrain;

import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

/**
 * Edits a world's grid with a brush ({@link BrushShape}) whose effect fades towards its edge.
 */
public final class TerrainBrush {

    private TerrainBrush() {}

    /**
     * Points at least this far into the brush (by falloff) take the material being added. The faint outer edge keeps
     * its material, so the border between old and new blends.
     * */
    public static final float ADD_MATERIAL_FALLOFF = 0.3F;

    /** How quickly smoothing relaxes points toward their neighbors, per unit of amount. */
    public static final float SMOOTH_SPEED = 4F;

    /** How quickly flattening moves points toward the plane, per unit of amount. */
    public static final float FLATTEN_SPEED = 3F;

    /**
     * Adds or removes density inside a spherical brush. See
     * {@link #sculpt(MarchingCubeWorld, TerrainMaterialRegistry, Vector3f, float, BrushShape, boolean, float, int)}.
     * */
    public static void sculpt(MarchingCubeWorld world, TerrainMaterialRegistry registry, Vector3f center,
                              float radius, boolean add, float amount, int selectedMaterial) {
        sculpt(world, registry, center, radius, BrushShape.SPHERE, add, amount, selectedMaterial);
    }

    /**
     * Adds or removes density inside the brush, scaled by each material's edit strength.
     * <br/><br/>
     * Adding also gives the brush's core the selected material, solid points included. The surface's material comes
     * from the solid point at the end of each surface edge, so the surface only shows what is being added if the
     * points just under it have that material. A gradual build-up moves the surface while those points are still the
     * old solid ones, so recoloring only points that turn solid would leave patches of the old material showing.
     * Removing changes no materials, so digging reveals what was underneath.
     *
     * @param amount The density change at the brush's center (before the edit strength), e.g. rate * delta time.
     * */
    public static void sculpt(MarchingCubeWorld world, TerrainMaterialRegistry registry, Vector3f center,
                              float radius, BrushShape shape, boolean add, float amount, int selectedMaterial) {
        float isoLevel = world.getIsoLevel();
        TerrainMaterial selected = registry.get(selectedMaterial);

        forEachPoint(world, center, radius, shape, (x, y, z, falloff) -> {
            float density = world.getDensity(x, y, z);
            boolean solid = density >= isoLevel;
            // Adding uses the strength of what is added; removing, the strength of what is there.
            TerrainMaterial material = add || !solid ? selected : registry.get(world.getSolidMaterial(x, y, z));
            float strength = material == null ? 1F : material.getEditStrength();
            float delta = (add ? 1F : -1F) * amount * falloff * strength;
            if (delta == 0F) {
                return;
            }
            world.setDensity(x, y, z, density + delta);
            if (add && selected != null && falloff >= ADD_MATERIAL_FALLOFF) {
                world.setMaterial(x, y, z, selected.getId());
            }
            world.markDirtyAround(x, y, z);
        });
    }

    /**
     * Relaxes each point in the brush toward the average of itself and its six neighbors, rounding off bumps, pits and
     * sharp edges. Repeated, it wears the terrain into gentle slopes. All points are read before any is written, so
     * the result doesn't depend on the order they're visited in. Points that turn solid take a neighbor's material.
     *
     * @param amount How far to relax, e.g. rate * delta time: the fraction moved is {@code 1 - exp(-amount *
     *               SMOOTH_SPEED * falloff)}.
     * */
    public static void smooth(MarchingCubeWorld world, Vector3f center, float radius, BrushShape shape,
                              float amount) {
        PointList points = collect(world, center, radius, shape);
        float[] relaxed = new float[points.count];
        for (int i = 0; i < points.count; i++) {
            int x = points.x(i), y = points.y(i), z = points.z(i);
            float sum = world.getDensity(x, y, z)
                    + world.getDensity(x - 1, y, z) + world.getDensity(x + 1, y, z)
                    + world.getDensity(x, y - 1, z) + world.getDensity(x, y + 1, z)
                    + world.getDensity(x, y, z - 1) + world.getDensity(x, y, z + 1);
            float density = world.getDensity(x, y, z);
            float t = 1F - (float) Math.exp(-amount * SMOOTH_SPEED * points.falloff(i));
            relaxed[i] = density + (sum / 7F - density) * t;
        }
        for (int i = 0; i < points.count; i++) {
            int x = points.x(i), y = points.y(i), z = points.z(i);
            if (Math.abs(relaxed[i] - world.getDensity(x, y, z)) >= 1e-5F) {
                setAndInherit(world, x, y, z, relaxed[i]);
            }
        }
    }

    /**
     * Moves each point in the brush toward the density it would have if the terrain's surface were the plane: solid
     * below it, empty above it, with the density changing across it at the given gradient. Hills in the brush are cut
     * down and hollows filled in. Points that turn solid take a neighbor's material.
     *
     * @param planePoint A point on the plane, in world units.
     * @param planeNormal The plane's normal, pointing out of the ground (e.g. up).
     * @param gradient How fast density changes per world unit across the surface: {@link #densityGradient} where the
     *                 flattening started, so the new surface is as crisp as the old.
     * @param amount How far to move, e.g. rate * delta time: the fraction moved is {@code 1 - exp(-amount *
     *               FLATTEN_SPEED * falloff)}.
     * */
    public static void flatten(MarchingCubeWorld world, Vector3f center, float radius, BrushShape shape,
                               Vector3f planePoint, Vector3f planeNormal, float gradient, float amount) {
        float isoLevel = world.getIsoLevel();
        float cubeSize = world.getCubeSize();
        Vector3f normal = new Vector3f(planeNormal).normalize();
        forEachPoint(world, center, radius, shape, (x, y, z, falloff) -> {
            float above = (x * cubeSize - planePoint.x) * normal.x + (y * cubeSize - planePoint.y) * normal.y
                    + (z * cubeSize - planePoint.z) * normal.z;
            float target = Math.max(-TerrainChunkData.MAX_DENSITY,
                    Math.min(TerrainChunkData.MAX_DENSITY, isoLevel - above * gradient));
            float density = world.getDensity(x, y, z);
            float t = 1F - (float) Math.exp(-amount * FLATTEN_SPEED * falloff);
            float next = density + (target - density) * t;
            if (Math.abs(next - density) < 1e-5F) {
                return;
            }
            setAndInherit(world, x, y, z, next);
        });
    }

    /**
     * @return How fast density changes per world unit at the grid point nearest the position: the length of the
     * density's gradient (by central differences), at least a small minimum so a flat field still flattens.
     * */
    public static float densityGradient(MarchingCubeWorld world, Vector3f position) {
        int x = world.toNearestGrid(position.x), y = world.toNearestGrid(position.y);
        int z = world.toNearestGrid(position.z);
        float gx = world.getDensity(x + 1, y, z) - world.getDensity(x - 1, y, z);
        float gy = world.getDensity(x, y + 1, z) - world.getDensity(x, y - 1, z);
        float gz = world.getDensity(x, y, z + 1) - world.getDensity(x, y, z - 1);
        float perCell = (float) Math.sqrt(gx * gx + gy * gy + gz * gz) * 0.5F;
        return Math.max(0.05F, Math.min(TerrainChunkData.MAX_DENSITY, perCell)) / world.getCubeSize();
    }

    /**
     * Sets a point's density; if it turned solid without a material of its own, it takes its neighbors'. Marks the
     * meshes around it dirty.
     * */
    private static void setAndInherit(MarchingCubeWorld world, int x, int y, int z, float density) {
        boolean wasSolid = world.isSolid(x, y, z);
        world.setDensity(x, y, z, density);
        if (!wasSolid && world.isSolid(x, y, z) && world.getMaterial(x, y, z) == TerrainChunkData.AIR) {
            world.setMaterial(x, y, z, neighborMaterial(world, x, y, z));
        }
        world.markDirtyAround(x, y, z);
    }

    /**
     * @return The material of a solid neighbor (the one below first, then the sides, then above), or the world's
     * default material if none is solid.
     * */
    static int neighborMaterial(MarchingCubeWorld world, int x, int y, int z) {
        int[][] order = {{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};
        for (int[] offset : order) {
            int nx = x + offset[0], ny = y + offset[1], nz = z + offset[2];
            if (world.isSolid(nx, ny, nz)) {
                return world.getSolidMaterial(nx, ny, nz);
            }
        }
        return world.getSolidMaterial(x, y, z);
    }

    /**
     * Sets the material of the solid points inside a spherical brush. The shape does not change.
     * */
    public static void paint(MarchingCubeWorld world, Vector3f center, float radius, int material) {
        paint(world, center, radius, BrushShape.SPHERE, material);
    }

    /**
     * Sets the material of the solid points inside the brush. The shape does not change.
     * */
    public static void paint(MarchingCubeWorld world, Vector3f center, float radius, BrushShape shape,
                             int material) {
        forEachPoint(world, center, radius, shape, (x, y, z, falloff) -> {
            if (world.isSolid(x, y, z) && world.getMaterial(x, y, z) != material) {
                world.setMaterial(x, y, z, material);
                world.markDirtyAround(x, y, z);
            }
        });
    }

    @FunctionalInterface
    public interface PointVisitor {
        /**
         * @param falloff 1 at the brush's core, fading to 0 at its edge.
         * */
        void visit(int x, int y, int z, float falloff);
    }

    /**
     * Visits the grid points inside the world within a spherical brush.
     * */
    public static void forEachPoint(MarchingCubeWorld world, Vector3f center, float radius, PointVisitor visitor) {
        forEachPoint(world, center, radius, BrushShape.SPHERE, visitor);
    }

    /**
     * Visits the grid points inside the world and inside the brush.
     * */
    public static void forEachPoint(MarchingCubeWorld world, Vector3f center, float radius, BrushShape shape,
                                    PointVisitor visitor) {
        float cubeSize = world.getCubeSize();
        int minX = world.toGrid(center.x - radius), maxX = world.toGrid(center.x + radius) + 1;
        int minY = world.toGrid(center.y - radius), maxY = world.toGrid(center.y + radius) + 1;
        int minZ = world.toGrid(center.z - radius), maxZ = world.toGrid(center.z + radius) + 1;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!world.isInside(x, y, z)) {
                        continue;
                    }
                    float falloff = shape.falloff(x * cubeSize - center.x, y * cubeSize - center.y,
                            z * cubeSize - center.z, radius);
                    if (falloff < 0F) {
                        continue;
                    }
                    visitor.visit(x, y, z, falloff);
                }
            }
        }
    }

    private static PointList collect(MarchingCubeWorld world, Vector3f center, float radius, BrushShape shape) {
        PointList points = new PointList();
        forEachPoint(world, center, radius, shape, points::add);
        return points;
    }

    /**
     * Grid points and their falloffs, packed.
     */
    private static final class PointList {

        private int[] coordinates = new int[3 * 256];

        private float[] falloffs = new float[256];

        private int count;

        void add(int x, int y, int z, float falloff) {
            if (count == falloffs.length) {
                coordinates = java.util.Arrays.copyOf(coordinates, coordinates.length * 2);
                falloffs = java.util.Arrays.copyOf(falloffs, falloffs.length * 2);
            }
            coordinates[count * 3] = x;
            coordinates[count * 3 + 1] = y;
            coordinates[count * 3 + 2] = z;
            falloffs[count] = falloff;
            count++;
        }

        int x(int i) {
            return coordinates[i * 3];
        }

        int y(int i) {
            return coordinates[i * 3 + 1];
        }

        int z(int i) {
            return coordinates[i * 3 + 2];
        }

        float falloff(int i) {
            return falloffs[i];
        }
    }
}
