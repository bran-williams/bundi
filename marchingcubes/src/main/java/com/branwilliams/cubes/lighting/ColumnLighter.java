package com.branwilliams.cubes.lighting;

import com.branwilliams.bundi.engine.util.PackedLight;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.world.ChunkColumn;

/**
 * Lights one column by itself (stage 1 of the lighting plan): sky light down each x/z from the top to the ground,
 * then a flood fill inside the column from the sky and from emitters. Light that would leave the column is dropped;
 * the border pass ({@link WorldLighting}) brings in light from neighbors later.
 * <br/><br/>
 * Pure CPU code that touches only the arrays it is given, so a worker can run it on a column nobody else can see
 * yet.
 */
public final class ColumnLighter {

    private ColumnLighter() {}

    /**
     * Replaces the column's light.
     *
     * @param sections The column's sections, bottom up.
     * @param heightmap The highest solid grid Y per local x/z ({@code x * sizeZ + z}), or
     *                  {@link ChunkColumn#NO_GROUND}.
     * @param originX The world grid X of the column's first point. Likewise for Z.
     * */
    public static void light(TerrainChunkData[] sections, short[] heightmap, int originX, int originZ,
                             LightingRules rules) {
        ColumnAccess access = new ColumnAccess(sections, originX, originZ, rules);
        int sizeX = access.sizeX, sizeY = access.sizeY, sizeZ = access.sizeZ;

        int highestGround = ChunkColumn.NO_GROUND;
        for (short height : heightmap) {
            highestGround = Math.max(highestGround, height);
        }
        // Sections wholly above the ground are open sky; everything else starts dark.
        for (int s = 0; s < sections.length; s++) {
            sections[s].fillLight(s * sizeY > highestGround ? PackedLight.FULL_SKY : 0);
        }

        LightEngine engine = new LightEngine(access);

        // Sky: full light from the top down to the ground in each x/z.
        int skyStart = Math.min(access.height, (highestGround / sizeY + 1) * sizeY);
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int ground = heightmap[x * sizeZ + z];
                for (int y = ground + 1; y < skyStart; y++) {
                    access.setLocalLight(x, y, z, PackedLight.FULL_SKY);
                }
            }
        }
        // Only sky points beside a taller neighbor can light anything sideways: everything else around them is
        // either full sky too or solid.
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                int ground = heightmap[x * sizeZ + z];
                int neighborGround = ChunkColumn.NO_GROUND;
                if (x > 0) neighborGround = Math.max(neighborGround, heightmap[(x - 1) * sizeZ + z]);
                if (x < sizeX - 1) neighborGround = Math.max(neighborGround, heightmap[(x + 1) * sizeZ + z]);
                if (z > 0) neighborGround = Math.max(neighborGround, heightmap[x * sizeZ + z - 1]);
                if (z < sizeZ - 1) neighborGround = Math.max(neighborGround, heightmap[x * sizeZ + z + 1]);
                for (int y = ground + 1; y <= neighborGround; y++) {
                    engine.enqueueAddition(originX + x, y, originZ + z, PackedLight.SKY);
                }
            }
        }

        if (rules.hasEmission()) {
            seedEmitters(sections, access, engine, originX, originZ, rules);
        }
        engine.runToCompletion();

        for (TerrainChunkData section : sections) {
            section.compact();
        }
    }

    private static void seedEmitters(TerrainChunkData[] sections, ColumnAccess access, LightEngine engine,
                                     int originX, int originZ, LightingRules rules) {
        for (int s = 0; s < sections.length; s++) {
            TerrainChunkData data = sections[s];
            if (data.isUniformMaterial() && rules.emission(data.getMaterial(0, 0, 0)) == 0) {
                continue;
            }
            for (int x = 0; x < access.sizeX; x++) {
                for (int y = 0; y < access.sizeY; y++) {
                    for (int z = 0; z < access.sizeZ; z++) {
                        int emission = rules.emission(data.getMaterial(x, y, z));
                        if (emission != 0 && !rules.isTransparent(data.getDensity(x, y, z))) {
                            data.setLight(x, y, z, emission);
                            int gridY = s * access.sizeY + y;
                            engine.enqueueAddition(originX + x, gridY, originZ + z, PackedLight.RED);
                            engine.enqueueAddition(originX + x, gridY, originZ + z, PackedLight.GREEN);
                            engine.enqueueAddition(originX + x, gridY, originZ + z, PackedLight.BLUE);
                        }
                    }
                }
            }
        }
    }

    /**
     * @return The highest solid grid Y per local x/z of a column, or {@link ChunkColumn#NO_GROUND}.
     * */
    public static short[] heightmap(TerrainChunkData[] sections, float isoLevel) {
        TerrainChunkData first = sections[0];
        int sizeX = first.getSizeX(), sizeY = first.getSizeY(), sizeZ = first.getSizeZ();
        short[] heightmap = new short[sizeX * sizeZ];
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                short ground = ChunkColumn.NO_GROUND;
                search:
                for (int s = sections.length - 1; s >= 0; s--) {
                    for (int y = sizeY - 1; y >= 0; y--) {
                        if (sections[s].getDensity(x, y, z) >= isoLevel) {
                            ground = (short) (s * sizeY + y);
                            break search;
                        }
                    }
                }
                heightmap[x * sizeZ + z] = ground;
            }
        }
        return heightmap;
    }

    /**
     * Light access confined to one column's arrays.
     * */
    private static final class ColumnAccess implements LightAccess {

        private final TerrainChunkData[] sections;

        private final int originX;

        private final int originZ;

        private final LightingRules rules;

        final int sizeX;

        final int sizeY;

        final int sizeZ;

        final int height;

        ColumnAccess(TerrainChunkData[] sections, int originX, int originZ, LightingRules rules) {
            this.sections = sections;
            this.originX = originX;
            this.originZ = originZ;
            this.rules = rules;
            this.sizeX = sections[0].getSizeX();
            this.sizeY = sections[0].getSizeY();
            this.sizeZ = sections[0].getSizeZ();
            this.height = sections.length * sizeY;
        }

        private boolean outside(int lx, int y, int lz) {
            return lx < 0 || lx >= sizeX || lz < 0 || lz >= sizeZ || y < 0;
        }

        void setLocalLight(int lx, int y, int lz, int light) {
            sections[y / sizeY].setLight(lx, y % sizeY, lz, light);
        }

        @Override
        public int getLight(int x, int y, int z) {
            int lx = x - originX, lz = z - originZ;
            if (outside(lx, y, lz)) {
                return ABSENT;
            }
            if (y >= height) {
                return PackedLight.FULL_SKY;
            }
            return sections[y / sizeY].getLight(lx, y % sizeY, lz);
        }

        @Override
        public void setLight(int x, int y, int z, int packedLight) {
            int lx = x - originX, lz = z - originZ;
            if (!outside(lx, y, lz) && y < height) {
                setLocalLight(lx, y, lz, packedLight);
            }
        }

        @Override
        public boolean isTransparent(int x, int y, int z) {
            int lx = x - originX, lz = z - originZ;
            if (outside(lx, y, lz)) {
                return false;
            }
            return y >= height || rules.isTransparent(sections[y / sizeY].getDensity(lx, y % sizeY, lz));
        }

        @Override
        public int getEmission(int x, int y, int z) {
            int lx = x - originX, lz = z - originZ;
            if (outside(lx, y, lz) || y >= height) {
                return 0;
            }
            TerrainChunkData data = sections[y / sizeY];
            int ly = y % sizeY;
            return rules.isTransparent(data.getDensity(lx, ly, lz)) ? 0 : rules.emission(data.getMaterial(lx, ly,
                    lz));
        }
    }
}
