package com.branwilliams.cubes.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class TerrainDataTest {

    @Test
    public void testDensityRoundTripsWithFineSteps() {
        TerrainChunkData data = new TerrainChunkData(4, 4, 4);
        for (float value : new float[] {0F, 0.25F, -0.25F, 0.0001F, 3.14159F, -7.9F}) {
            data.setDensity(1, 2, 3, value);
            assertEquals(value, data.getDensity(1, 2, 3), 0.00013F, "density " + value);
        }
    }

    @Test
    public void testDensityIsClamped() {
        TerrainChunkData data = new TerrainChunkData(2, 2, 2);
        data.setDensity(0, 0, 0, 100F);
        data.setDensity(1, 1, 1, -100F);
        assertEquals(TerrainChunkData.MAX_DENSITY, data.getDensity(0, 0, 0), 1e-3F);
        assertEquals(-TerrainChunkData.MAX_DENSITY, data.getDensity(1, 1, 1), 1e-3F);
    }

    @Test
    public void testMaterialsUseTheFullByteRange() {
        TerrainChunkData data = new TerrainChunkData(2, 3, 4);
        data.setMaterial(1, 2, 3, 255);
        data.setMaterial(0, 0, 0, 7);
        assertEquals(255, data.getMaterial(1, 2, 3));
        assertEquals(7, data.getMaterial(0, 0, 0));
        assertEquals(TerrainChunkData.AIR, data.getMaterial(1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> data.setMaterial(0, 0, 0, 256));
    }

    @Test
    public void testUniformMaterialAndLightUseNoArrays() {
        TerrainChunkData data = new TerrainChunkData(4, 4, 4);
        assertTrue(data.isUniformMaterial());
        assertTrue(data.isUniformLight());
        assertEquals(4 * 4 * 4 * 2, data.estimatedBytes(), "only densities");

        data.setMaterial(1, 1, 1, TerrainChunkData.AIR);
        assertTrue(data.isUniformMaterial(), "writing the uniform value keeps it uniform");
        data.setLight(1, 2, 3, 0x1234);
        assertFalse(data.isUniformLight());
        assertEquals(0x1234, data.getLight(1, 2, 3));
        assertEquals(0, data.getLight(0, 0, 0));

        data.fillLight(0xF000);
        assertTrue(data.isUniformLight());
        assertEquals(0xF000, data.getLight(3, 3, 3));

        // Arrays whose points all become equal collapse back to one value.
        data.setMaterial(0, 0, 0, 5);
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    data.setMaterial(x, y, z, 5);
                }
            }
        }
        assertFalse(data.isUniformMaterial());
        data.compact();
        assertTrue(data.isUniformMaterial());
        assertEquals(5, data.getMaterial(2, 2, 2));

        short[] lights = new short[4];
        data.copyLight(0, 0, 0, 4, lights, 0);
        assertArrayEquals(new short[] {(short) 0xF000, (short) 0xF000, (short) 0xF000, (short) 0xF000}, lights);
    }

    @Test
    public void testMaterialLightIsParsedAndValidated() {
        TerrainMaterialRegistry registry = TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"crystal\", \"top\": {\"albedo\": \"c.png\"}, \"light\": [15, 10, 4]},"
                        + " {\"id\": 2, \"name\": \"rock\", \"top\": {\"albedo\": \"r.png\"}}]");
        assertEquals(com.branwilliams.bundi.engine.util.PackedLight.pack(0, 15, 10, 4),
                registry.get("crystal").getEmission());
        assertEquals(0, registry.get("rock").getEmission());
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {\"albedo\": \"a.png\"}, \"light\": [16, 0, 0]}]"));
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {\"albedo\": \"a.png\"}, \"light\": [1, 2]}]"));

        TerrainMaterialRegistry scene = TerrainMaterialRegistry.loadResource("cubes/terrain_materials.json");
        assertTrue(scene.all().stream().anyMatch(material -> material.getEmission() != 0),
                "the scene has a glowing material");
    }

    @Test
    public void testLayeredRuleAssignsByDepthBelowAir() {
        MaterialRule rule = new LayeredMaterialRule().layer(1, 2).layer(2, 5).bottom(3);
        assertEquals(5, rule.maxDepth());
        assertEquals(1, rule.material(0, 0, 0, -0.5F, 0, 1F), "empty points get the surface material");
        assertEquals(1, rule.material(0, 0, 0, 0.2F, 1, 1F));
        assertEquals(1, rule.material(0, 0, 0, 0.2F, 2, 1F));
        assertEquals(2, rule.material(0, 0, 0, 0.5F, 3, 1F));
        assertEquals(3, rule.material(0, 0, 0, 4F, 6, 1F));
        assertThrows(IllegalArgumentException.class, () -> new LayeredMaterialRule().layer(1, 2).layer(2, 2));
    }

    @Test
    public void testSteepSurfacesGetTheSteepMaterial() {
        MaterialRule rule = new LayeredMaterialRule().layer(1, 3).bottom(2).steep(2, 0.55F);
        assertEquals(1, rule.material(0, 0, 0, 0.1F, 1, 0.9F), "flat ground");
        assertEquals(2, rule.material(0, 0, 0, 0.1F, 1, 0.3F), "a steep slope");
        assertEquals(1, rule.material(0, 0, 0, -0.1F, 0, 0.3F), "empty points ignore steepness");
    }

    @Test
    public void testGeneratorTurnsCliffsToTheSteepMaterial() {
        // Ground at y < 4 for x < 4 and a cliff up to y < 10 for x >= 4, as a smooth step.
        NoiseTerrainGenerator generator = new NoiseTerrainGenerator(
                (x, y, z, iso) -> (x < 4F ? 4F : 10F) - y - 0.5F, 0F,
                new LayeredMaterialRule().layer(1, 3).bottom(2).steep(2, 0.55F));
        TerrainChunkData data = new TerrainChunkData(8, 12, 1);
        generator.generate(data, 0, 0, 0, 1F);
        assertEquals(1, data.getMaterial(1, 3, 0), "flat ground below the cliff");
        assertEquals(1, data.getMaterial(6, 9, 0), "flat ground on top of the cliff");
        assertEquals(2, data.getMaterial(4, 6, 0), "the cliff face");
    }

    @Test
    public void testGeneratorLayersFollowTheSurface() {
        // Solid below y = 6.5 except a cave at y = 2..3: grass two points deep at the surface and on the cave floor.
        NoiseTerrainGenerator generator = new NoiseTerrainGenerator(
                (x, y, z, iso) -> (y == 2F || y == 3F) ? -1F : 6.5F - y, 0F,
                new LayeredMaterialRule().layer(1, 2).bottom(2));
        TerrainChunkData data = new TerrainChunkData(2, 8, 2);
        generator.generate(data, 0, 0, 0, 1F);
        int[] expected = {1, 1, 1, 1, 2, 1, 1, 1};
        //               y=0-1: cave floor (grass), 2-3: air (grass), 4: rock, 5-6: grass, 7: air (grass)
        for (int y = 0; y < 8; y++) {
            assertEquals(expected[y], data.getMaterial(0, y, 0), "y=" + y);
        }
        assertEquals(6.5F, data.getDensity(0, 0, 0), 1e-3F);
    }

    @Test
    public void testDepthContinuesAcrossChunkBorders() {
        // The surface is in the chunk above (y = 9.5); the top of this chunk is 2-3 points below it.
        NoiseTerrainGenerator generator = new NoiseTerrainGenerator((x, y, z, iso) -> 9.5F - y, 0F,
                new LayeredMaterialRule().layer(1, 3).bottom(2));
        TerrainChunkData lower = new TerrainChunkData(1, 8, 1);
        generator.generate(lower, 0, 0, 0, 1F);
        assertEquals(1, lower.getMaterial(0, 7, 0), "y=7 is 3 points below the surface");
        assertEquals(2, lower.getMaterial(0, 6, 0), "y=6 is 4 points below the surface");
    }

    @Test
    public void testRegistryParsesAndValidates() {
        String json = "[{\"id\": 1, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\"}, \"editStrength\": 2},"
                + " {\"id\": 3, \"name\": \"snow\", \"top\": {\"albedo\": \"s.png\"}, \"side\": {\"albedo\": \"r.png\"}}]";
        TerrainMaterialRegistry registry = TerrainMaterialRegistry.fromJson(json);
        assertEquals(2, registry.all().size());
        assertEquals(2F, registry.get("grass").getEditStrength());
        assertEquals(0.25F, registry.get(1).getTile(), "default tile");
        assertSame(registry.get(1).getTop(), registry.get(1).getSide(), "side defaults to top");
        assertEquals("r.png", registry.get(3).getSide().getAlbedo());
        assertEquals(1, registry.first().getId());
        assertNull(registry.get(2));

        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 0, \"name\": \"air\", \"top\": {\"albedo\": \"a.png\"}}]"), "0 is air");
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 64, \"name\": \"x\", \"top\": {\"albedo\": \"a.png\"}}]"), "above the shader limit");
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {\"albedo\": \"a.png\"}},"
                        + " {\"id\": 1, \"name\": \"b\", \"top\": {\"albedo\": \"b.png\"}}]"), "duplicate id");
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {}}]"), "missing albedo");
    }

    @Test
    public void testTheSceneMaterialsLoad() {
        TerrainMaterialRegistry registry = TerrainMaterialRegistry.loadResource("cubes/terrain_materials.json");
        assertNotNull(registry.get("grass"));
        assertNotNull(registry.get("rock"));
        assertTrue(registry.get("rock").getEditStrength() < registry.get("grass").getEditStrength());
        // Every texture ships as a classpath resource.
        for (TerrainMaterial material : registry.all()) {
            for (TerrainMaterial.TextureSet set : new TerrainMaterial.TextureSet[] {material.getTop(),
                    material.getSide()}) {
                for (String texture : new String[] {set.getAlbedo(), set.getNormal(), set.getRoughness(),
                        set.getAo(), set.getMetallic(), set.getDisplacement()}) {
                    if (texture != null) {
                        assertNotNull(getClass().getClassLoader().getResource(texture), "missing " + texture);
                    }
                }
            }
        }
        assertTrue(registry.get("rock").getTop().getDisplacementScale() > 0F, "rock has a height map");
    }

    @Test
    public void testDisplacementProperties() {
        String json = "[{\"id\": 1, \"name\": \"rock\", \"top\": {\"albedo\": \"r.png\", \"displacement\": \"h.png\","
                + " \"displacementScale\": 0.3, \"displacementMidLevel\": 0.4}},"
                + " {\"id\": 2, \"name\": \"grass\", \"top\": {\"albedo\": \"g.png\", \"displacement\": \"h.png\"}},"
                + " {\"id\": 3, \"name\": \"snow\", \"top\": {\"albedo\": \"s.png\", \"displacementScale\": 0.5}}]";
        TerrainMaterialRegistry registry = TerrainMaterialRegistry.fromJson(json);
        TerrainMaterial.TextureSet rock = registry.get("rock").getTop();
        assertEquals("h.png", rock.getDisplacement());
        assertEquals(0.3F, rock.getDisplacementScale());
        assertEquals(0.4F, rock.getDisplacementMidLevel());

        TerrainMaterial.TextureSet grass = registry.get("grass").getTop();
        assertEquals(TerrainMaterial.TextureSet.DEFAULT_DISPLACEMENT_SCALE, grass.getDisplacementScale(),
                "a map without a scale gets the default");
        assertEquals(0.5F, grass.getDisplacementMidLevel(), "the mid level defaults to the middle");
        assertEquals(0F, registry.get("snow").getTop().getDisplacementScale(), "no map, no displacement");
        assertNotEquals(rock.key(), registry.get("snow").getTop().key());

        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {\"albedo\": \"a.png\", \"displacement\": \"h.png\","
                        + " \"displacementScale\": -1}}]"), "negative scale");
        assertThrows(IllegalArgumentException.class, () -> TerrainMaterialRegistry.fromJson(
                "[{\"id\": 1, \"name\": \"a\", \"top\": {\"albedo\": \"a.png\", \"displacementMidLevel\": 2}}]"),
                "mid level outside the height range");
    }
}
