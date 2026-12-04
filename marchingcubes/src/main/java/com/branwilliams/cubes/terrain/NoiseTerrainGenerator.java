package com.branwilliams.cubes.terrain;

import com.branwilliams.cubes.builder.evaluators.IsoEvaluator;

/**
 * Generates density with an {@link IsoEvaluator} (e.g. simplex noise biased by height) and materials with a
 * {@link MaterialRule}, which is told each point's depth below open air.
 * <br/><br/>
 * Depth is measured straight up. Points near a chunk's top look into the chunk above by evaluating the density
 * function there, so layers continue seamlessly across chunk borders.
 */
public class NoiseTerrainGenerator implements TerrainGenerator {

    private final IsoEvaluator density;

    private final float isoLevel;

    private final MaterialRule materials;

    /**
     * @param isoLevel Densities at or above this are solid.
     * */
    public NoiseTerrainGenerator(IsoEvaluator density, float isoLevel, MaterialRule materials) {
        this.density = density;
        this.isoLevel = isoLevel;
        this.materials = materials;
    }

    @Override
    public float densityAt(float x, float y, float z) {
        return density.evaluate(x, y, z, 0F);
    }

    @Override
    public void generate(TerrainChunkData data, int originX, int originY, int originZ, float cubeSize) {
        int lookAbove = Math.max(0, materials.maxDepth());
        int columnHeight = data.getSizeY() + lookAbove;
        float[] column = new float[columnHeight];

        for (int x = 0; x < data.getSizeX(); x++) {
            for (int z = 0; z < data.getSizeZ(); z++) {
                float worldX = (originX + x) * cubeSize;
                float worldZ = (originZ + z) * cubeSize;
                for (int y = 0; y < columnHeight; y++) {
                    column[y] = density.evaluate(worldX, (originY + y) * cubeSize, worldZ, 0F);
                }

                // Walk down the column, counting solid points since the last empty one. Above the column's top,
                // treat it as deep: any point stored in this chunk has lookAbove points checked above it.
                int depth = lookAbove + 1;
                for (int y = columnHeight - 1; y >= 0; y--) {
                    boolean solid = column[y] >= isoLevel;
                    depth = solid ? Math.min(depth + 1, lookAbove + 1) : 0;
                    if (y < data.getSizeY()) {
                        float worldY = (originY + y) * cubeSize;
                        // Only points near the surface need its orientation.
                        float upness = solid && depth <= lookAbove
                                ? upness(worldX, worldY, worldZ, cubeSize) : 1F;
                        data.setDensity(x, y, z, column[y]);
                        data.setMaterial(x, y, z,
                                materials.material(worldX, worldY, worldZ, column[y], depth, upness));
                    }
                }
            }
        }
    }

    /**
     * @return The up component of the surface normal near a point. Density grows into the solid, so the outward
     * normal points down the gradient, estimated with central differences one cell apart.
     * */
    private float upness(float x, float y, float z, float cubeSize) {
        float gx = density.evaluate(x + cubeSize, y, z, 0F) - density.evaluate(x - cubeSize, y, z, 0F);
        float gy = density.evaluate(x, y + cubeSize, z, 0F) - density.evaluate(x, y - cubeSize, z, 0F);
        float gz = density.evaluate(x, y, z + cubeSize, 0F) - density.evaluate(x, y, z - cubeSize, 0F);
        float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
        return length < 1e-9F ? 1F : -gy / length;
    }
}
