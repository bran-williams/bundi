package com.branwilliams.cubes.grass;

import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Grass models in blade space, their simplified levels of detail, and the catalog that ties them to materials.
 */
public class GrassModelTest {

    private static final String BLADE = "cubes/models/single_grass_blade.glb";

    private static final String GRASS = "cubes/models/grass.glb";

    /**
     * Checks a model stands on the origin, one unit tall, with sane attributes.
     * */
    private static void assertBladeSpace(GrassModel model) {
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float[] positions = model.getPositions();
        for (int v = 0; v < model.vertexCount(); v++) {
            minY = Math.min(minY, positions[v * 3 + 1]);
            maxY = Math.max(maxY, positions[v * 3 + 1]);
            float nx = model.getNormals()[v * 3], ny = model.getNormals()[v * 3 + 1], nz = model.getNormals()[v * 3 + 2];
            assertEquals(1F, (float) Math.sqrt(nx * nx + ny * ny + nz * nz), 1e-3F, "unit normal");
        }
        assertEquals(0F, minY, 1e-5F, model + " stands on y = 0");
        assertEquals(1F, maxY, 1e-5F, model + " is one unit tall");
        assertEquals(model.vertexCount() * 2, model.getSpines().length);
        for (int index : model.getIndices()) {
            assertTrue(index >= 0 && index < model.vertexCount());
        }
        assertEquals(0, model.getIndices().length % 3);
    }

    @Test
    public void testTheSingleBladeLoadsIntoBladeSpace() throws Exception {
        GrassModel blade = GrassModel.load(BLADE, null);
        assertEquals(36, blade.vertexCount());
        assertEquals(30, blade.triangleCount());
        assertBladeSpace(blade);
        assertFalse(blade.isFlat());
        assertNull(blade.getImage());
        // A thin, curling blade: much taller than it is wide, its base on the origin.
        assertTrue(blade.getSpread() < 0.6F, "spread " + blade.getSpread());
        assertEquals(0F, blade.getSpines()[0], 0.05F);
        assertEquals(0F, blade.getSpines()[1], 0.05F);
    }

    @Test
    public void testSimplifiedLevelsFollowTheBladesSpine() throws Exception {
        GrassModel blade = GrassModel.load(BLADE, null);
        for (int segments : GrassSettings.LOD_SEGMENTS) {
            GrassModel simple = blade.simplify(segments);
            assertBladeSpace(simple);
            assertTrue(simple.isFlat());
            assertEquals(segments * 2 - 1, simple.triangleCount());
            assertTrue(simple.triangleCount() <= blade.triangleCount());
        }
        // The tip of the simplified blade is where the model's tip is.
        GrassModel simple = blade.simplify(3);
        float[] p = blade.getPositions();
        int tip = 0;
        for (int v = 0; v < blade.vertexCount(); v++) {
            if (p[v * 3 + 1] > p[tip * 3 + 1]) {
                tip = v;
            }
        }
        int simpleTip = simple.vertexCount() - 1;
        assertEquals(p[tip * 3], simple.getPositions()[simpleTip * 3], 1e-4F);
        assertEquals(p[tip * 3 + 2], simple.getPositions()[simpleTip * 3 + 2], 1e-4F);
    }

    @Test
    public void testProceduralBlades() {
        GrassModel blade = GrassModel.blade(6, GrassSettings.PROCEDURAL_WIDTH_RATIO);
        assertBladeSpace(blade);
        assertEquals(11, blade.triangleCount());
        assertEquals(GrassSettings.PROCEDURAL_WIDTH_RATIO, blade.getSpread(), 1e-5F);
    }

    @Test
    public void testATexturedClumpLoadsByName() throws Exception {
        // The reeds' own node; its parent, Grass_Reeds_LOD0, also holds the base clumps.
        GrassModel reeds = GrassModel.load(GRASS, "Grass_Reeds_LOD0_Grass_Reeds_0");
        assertBladeSpace(reeds);
        assertEquals(168, reeds.vertexCount());
        assertNotNull(reeds.getImage(), "the reeds' base color texture");
        assertTrue(reeds.getAlphaCutoff() > 0F, "alpha masked");
        // A node brings its children: the whole file is the reeds and the base clumps.
        assertEquals(168 + 2339, GrassModel.load(GRASS, "Grass_Reeds_LOD0").vertexCount());
        assertEquals(168 + 2339, GrassModel.load(GRASS, null).vertexCount());
        assertThrows(java.io.IOException.class, () -> GrassModel.load(GRASS, "No such mesh"));
    }

    @Test
    public void testCatalogMatchesTypesToMaterials() {
        TerrainMaterialRegistry materials = TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"}, \"grass\": 1.0},"
                        + " {\"id\": 2, \"name\": \"rock\", \"top\": {\"albedo\": \"r.png\"}},"
                        + " {\"id\": 3, \"name\": \"tall\", \"top\": {\"albedo\": \"t.png\"}, \"grass\": 0.5,"
                        + " \"grassType\": \"reeds\"}]");
        List<GrassType> types = new Gson().fromJson("[{\"name\": \"meadow\", \"variants\": ["
                + "{\"model\": \"" + BLADE + "\", \"weight\": 3}, {\"model\": \"procedural\", \"weight\": 1}]},"
                + "{\"name\": \"reeds\", \"density\": 0.2, \"bladesPerClump\": 1, \"variants\": ["
                + "{\"model\": \"missing.glb\", \"simplify\": false}]}]", new TypeToken<List<GrassType>>() {}.getType());
        GrassCatalog catalog = GrassCatalog.create(types, materials, GrassModel::load);

        assertEquals(3, catalog.getKinds().size());
        GrassPalette palette = catalog.getPalette();
        assertEquals(1F, palette.densityOf(1), 0F);
        assertEquals(0F, palette.densityOf(2), 0F);
        assertEquals(0.1F, palette.densityOf(3), 1e-6F, "the material's grass times the type's density");
        // Meadow: the blade three times as often as the procedural one.
        assertEquals(0, palette.pick(1, 0.7F));
        assertEquals(1, palette.pick(1, 0.8F));
        assertEquals(2, palette.pick(3, 0.5F));
        assertEquals(-1, palette.pick(2, 0.5F));
        // The blade's levels: the model, then strips along its spine.
        GrassModel[] lods = catalog.getKinds().get(0).lods();
        assertFalse(lods[0].isFlat());
        assertTrue(lods[1].isFlat() && lods[2].isFlat());
        // A model that can't be loaded grows procedural blades instead.
        assertTrue(catalog.getKinds().get(2).lods()[0].isFlat());
        assertTrue(catalog.getReach() > 0F);

        assertThrows(IllegalArgumentException.class, () -> GrassCatalog.create(types,
                TerrainMaterialRegistry.fromJson("[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"},"
                        + " \"grass\": 1.0, \"grassType\": \"nope\"}]"), (resource, mesh, origin) -> null));
    }

    @Test
    public void testAClumpRootedAtItsOriginKeepsItsBuriedPart() throws Exception {
        String resource = "cubes/models/grasses/SM_Grass01.glb";
        GrassModel rooted = GrassModel.load(resource, "Grass01_LOD0", true);
        GrassModel standing = GrassModel.load(resource, "Grass01_LOD0", false);
        assertEquals(345, rooted.vertexCount(), "only the LOD0 node, not LOD1 beside it");
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int v = 0; v < rooted.vertexCount(); v++) {
            minY = Math.min(minY, rooted.getPositions()[v * 3 + 1]);
            maxY = Math.max(maxY, rooted.getPositions()[v * 3 + 1]);
        }
        assertEquals(1F, maxY, 1e-5F, "the top at y = 1");
        // The file reaches 0.166 below its origin and 1.249 above.
        assertEquals(-0.1656F / 1.2491F, minY, 1e-3F, "the cards' feet stay below the root");
        assertBladeSpace(standing);
        assertTrue(rooted.getRadius() > 1F, "a wide clump: " + rooted.getRadius());
        assertNotNull(rooted.getImage());
        assertTrue(rooted.getAlphaCutoff() > 0F, "blended cards are cut out");
    }

    @Test
    public void testAVariantsLodMeshIsDrawnFarAway() {
        List<GrassType> types = new Gson().fromJson("[{\"name\": \"clumps\", \"variants\": [{\"model\": "
                + "\"cubes/models/grasses/SM_Grass02.glb\", \"mesh\": \"Grass02_LOD0\", \"lodMesh\": \"Grass02_LOD1\","
                + " \"rootAtOrigin\": true, \"height\": [0.2, 0.3], \"bladesPerClump\": 1}, {\"model\": \"procedural\"}],"
                + " \"height\": [0.4, 0.5], \"bladesPerClump\": 5, \"clustering\": 0.5}]",
                new TypeToken<List<GrassType>>() {}.getType());
        TerrainMaterialRegistry materials = TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"}, \"grass\": 1.0}]");
        GrassCatalog catalog = GrassCatalog.create(types, materials, GrassModel::load);
        GrassCatalog.Kind clumps = catalog.getKinds().get(0), blades = catalog.getKinds().get(1);
        assertEquals(553, clumps.lods()[0].vertexCount());
        assertEquals(36, clumps.lods()[1].vertexCount(), "the file's LOD1");
        assertSame(clumps.lods()[1], clumps.lods()[2]);
        // The variant's own values, else the type's.
        assertArrayEquals(new float[] {0.2F, 0.3F}, clumps.height());
        assertEquals(1, clumps.bladesPerClump());
        assertArrayEquals(new float[] {0.4F, 0.5F}, blades.height());
        assertEquals(5, blades.bladesPerClump());
        assertEquals(0.5F, catalog.getPalette().clusteringOf(1), 0F);
    }

    @Test
    public void testTheShippedCatalogLoads() {
        GrassCatalog catalog = GrassCatalog.load("cubes/grass_types.json",
                TerrainMaterialRegistry.loadResource("cubes/terrain_materials.json"));
        assertFalse(catalog.getKinds().isEmpty());
        assertTrue(catalog.getPalette().densityOf(1) > 0F, "grass grows on the grass material");
        GrassType meadow = catalog.getTypes().get(0);
        assertEquals("meadow", meadow.getName());
        int clumps = 0;
        for (GrassCatalog.Kind kind : catalog.getKinds()) {
            if (kind.type() != meadow || !kind.variant().getModel().startsWith("cubes/models/grasses/")) {
                continue;
            }
            clumps++;
            GrassModel[] lods = kind.lods();
            assertFalse(lods[0].isFlat(), kind.variant().getModel() + " loaded, not procedural");
            assertNotNull(lods[0].getImage(), kind.variant().getModel() + " is textured");
            assertTrue(lods[1].triangleCount() < lods[0].triangleCount(), kind.variant().getModel() + " LOD1");
        }
        assertEquals(9, clumps, "the meadow grows every model in cubes/models/grasses");
        // Far less than a whole field away: tiles still cull.
        assertTrue(catalog.getReach() < 8F, "reach " + catalog.getReach());
    }
}
