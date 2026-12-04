package com.branwilliams.cubes.water;

import com.branwilliams.cubes.world.MarchingCubeWorld;
import com.branwilliams.cubes.world.SectionField;
import com.branwilliams.cubes.world.TerrainSection;
import com.branwilliams.cubes.world.WorldProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Development aid: prints how the mesher sees the water in a box of the world, layer by layer from the top, rows
 * along z and columns along x. Each point is drawn as its kind (see {@link WaterMesher.Field#kind}), followed by
 * the same rows as amounts ('1' to '9' tenths, '+' full) and downward speeds ('0' to '9' tenths of
 * {@link WaterMotion#MAX_SPEED}).
 */
public final class WaterProbe {

    private WaterProbe() {}

    public static String dump(MarchingCubeWorld world, int x0, int x1, int y0, int y1, int z0, int z1) {
        WorldProperties properties = world.getWorldProperties();
        int sx = properties.getSectionDimensions().x, sy = properties.getSectionDimensions().y;
        int sz = properties.getSectionDimensions().z;
        Map<Long, Object[]> fields = new HashMap<>();
        StringBuilder out = new StringBuilder();
        for (int y = y1; y >= y0; y--) {
            out.append("PROBE y ").append(y).append('\n');
            for (int z = z0; z <= z1; z++) {
                StringBuilder kinds = new StringBuilder(), amounts = new StringBuilder(), speeds = new StringBuilder();
                for (int x = x0; x <= x1; x++) {
                    int cx = Math.floorDiv(x, sx), cy = Math.floorDiv(y, sy), cz = Math.floorDiv(z, sz);
                    long key = ((long) cx << 40) ^ ((long) cy << 20) ^ (cz & 0xFFFFF);
                    Object[] pair = fields.computeIfAbsent(key, k -> {
                        TerrainSection section = world.getSection(cx, cy, cz);
                        if (section == null) {
                            return new Object[2];
                        }
                        SectionField field = SectionField.capture(world, section);
                        return new Object[]{field, new WaterMesher.Field(field)};
                    });
                    if (pair[0] == null) {
                        kinds.append('?');
                        amounts.append('?');
                        speeds.append('?');
                        continue;
                    }
                    SectionField field = (SectionField) pair[0];
                    WaterMesher.Field values = (WaterMesher.Field) pair[1];
                    int lx = x - cx * sx, ly = y - cy * sy, lz = z - cz * sz;
                    kinds.append(values.kind(lx, ly, lz));
                    int w = field.water(lx, ly, lz);
                    amounts.append(!field.isOpen(lx, ly, lz) ? '#' : w <= 0 ? '.'
                            : w >= com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL ? '+'
                            : (char) ('0' + Math.max(1, Math.min(9,
                            w * 10 / com.branwilliams.cubes.terrain.TerrainChunkData.WATER_FULL))));
                    int packed = field.velocity(lx, ly, lz);
                    float down = packed == 0 ? 0F : WaterMotion.down(packed);
                    speeds.append(down <= 0F ? '.' : (char) ('0' + Math.min(9,
                            (int) (down / WaterMotion.MAX_SPEED * 10))));
                }
                out.append(String.format("PROBE %4d %s  %s  %s%n", z, kinds, amounts, speeds));
            }
        }
        return out.toString();
    }

    /**
     * Prints the vertices of sheets standing upright (on walls; not falls in the open) in a box, with their coverage:
     * where the mesher draws water down a face.
     * */
    public static String wallSheets(MarchingCubeWorld world, int x0, int x1, int y0, int y1, int z0, int z1) {
        WorldProperties properties = world.getWorldProperties();
        int sx = properties.getSectionDimensions().x, sy = properties.getSectionDimensions().y;
        int sz = properties.getSectionDimensions().z;
        StringBuilder out = new StringBuilder();
        WaterMesher mesher = new WaterMesher();
        for (int cx = Math.floorDiv(x0, sx); cx <= Math.floorDiv(x1, sx); cx++) {
            for (int cy = Math.floorDiv(y0, sy); cy <= Math.floorDiv(y1, sy); cy++) {
                for (int cz = Math.floorDiv(z0, sz); cz <= Math.floorDiv(z1, sz); cz++) {
                    TerrainSection section = world.getSection(cx, cy, cz);
                    if (section == null) {
                        continue;
                    }
                    WaterMeshData mesh = mesher.build(SectionField.capture(world, section));
                    for (int v = 0; v < mesh.vertexCount(); v++) {
                        float x = mesh.positions()[v * 3] + cx * sx, y = mesh.positions()[v * 3 + 1] + cy * sy;
                        float z = mesh.positions()[v * 3 + 2] + cz * sz;
                        float w = mesh.streams()[v * 4 + 3], coverage = mesh.streams()[v * 4 + 2];
                        if (x < x0 || x > x1 || y < y0 || y > y1 || z < z0 || z > z1 || w < 0.5F || w > 1.5F
                                || Math.abs(mesh.normals()[v * 3 + 1]) > 0.6F || coverage < 0.3F) {
                            continue;
                        }
                        out.append(String.format("SHEETV section %d,%d,%d at %.2f %.2f %.2f coverage %.2f%n", cx,
                                cy, cz, x, y, z, coverage));
                    }
                }
            }
        }
        return out.toString();
    }
}
