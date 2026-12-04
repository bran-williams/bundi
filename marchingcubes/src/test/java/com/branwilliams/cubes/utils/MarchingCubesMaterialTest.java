package com.branwilliams.cubes.utils;

import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MaterialSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.MeshData;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.utils.MarchingCubesRaycaster.Hit;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Material attributes produced by the polygonizer and reported by the raycaster.
 */
public class MarchingCubesMaterialTest {

    /** Ground below y = 3.4. */
    private static final IsoSampler GROUND = (x, y, z) -> 3.4F - y;

    /** Material 1 for x < 4, material 2 from x = 4. */
    private static final MaterialSampler HALVES = (x, y, z) -> x < 4 ? 1 : 2;

    private static MeshData polygonize(MaterialSampler materials, NormalMode mode) {
        return MarchingCubesPolygonizer.polygonize(GROUND, materials, 0, 0, 0, 8, 6, 8, 1F, 0F, mode, false, null);
    }

    @Test
    public void testVerticesTakeTheLightOfTheEmptyEndOfTheirEdge() {
        // Sky light 11 in the air just above the ground, red light equal to x, blue equal to z.
        MarchingCubesPolygonizer.LightSampler lights = (x, y, z) -> {
            assertTrue(y >= 4, "light is only read from empty points, not y=" + y);
            return com.branwilliams.bundi.engine.util.PackedLight.pack(y == 4 ? 11 : 15, x, 0, z);
        };
        for (NormalMode mode : NormalMode.values()) {
            MeshData mesh = MarchingCubesPolygonizer.polygonize(GROUND, HALVES, lights, 0, 0, 0, 8, 6, 8, 1F, 0F,
                    mode, false, null);
            assertTrue(mesh.hasLight());
            assertTrue(mesh.getVertexCount() > 0);
            for (int v = 0; v < mesh.getVertexCount(); v++) {
                assertEquals(11F / 15F, mesh.light(v, 0), 1e-6F, "sky");
                assertEquals(Math.round(mesh.position(v, 0)) / 15F, mesh.light(v, 1), 1e-6F, "red is x");
                assertEquals(0F, mesh.light(v, 2), "green");
                assertEquals(Math.round(mesh.position(v, 2)) / 15F, mesh.light(v, 3), 1e-6F, "blue is z");
            }
        }
        assertFalse(polygonize(HALVES, NormalMode.GRADIENT).hasLight(), "no sampler, no light");
    }

    @Test
    public void testSingleMaterialSharesVerticesLikeAPlainMesh() {
        MeshData plain = MarchingCubesPolygonizer.polygonize(GROUND, 0, 0, 0, 8, 6, 8, 1F, 0F, NormalMode.GRADIENT,
                false, null);
        MeshData single = polygonize((x, y, z) -> 5, NormalMode.GRADIENT);
        assertTrue(single.hasMaterials());
        assertEquals(plain.getVertexCount(), single.getVertexCount());
        assertEquals(plain.getTriangleCount(), single.getTriangleCount());
        for (int v = 0; v < single.getVertexCount(); v++) {
            assertEquals(5, single.materialId(v, 0));
            assertEquals(5, single.materialId(v, 1));
            assertEquals(5, single.materialId(v, 2));
            assertEquals(5, single.vertexMaterial(v));
        }
    }

    @Test
    public void testVerticesTakeTheSolidPointsMaterial() {
        for (NormalMode mode : NormalMode.values()) {
            MeshData mesh = polygonize(HALVES, mode);
            for (int v = 0; v < mesh.getVertexCount(); v++) {
                // Ground vertices lie on vertical edges, so their x is the solid point's x.
                int expected = mesh.position(v, 0) < 4F ? 1 : 2;
                assertEquals(expected, mesh.vertexMaterial(v), mode + " vertex at x=" + mesh.position(v, 0));
            }
        }
    }

    @Test
    public void testWeightsAreOneHotAndSelectTheVertexMaterial() {
        MeshData mesh = polygonize(HALVES, NormalMode.GRADIENT);
        for (int v = 0; v < mesh.getVertexCount(); v++) {
            float sum = mesh.materialWeight(v, 0) + mesh.materialWeight(v, 1) + mesh.materialWeight(v, 2);
            assertEquals(1F, sum, 0F);
        }
        // Every triangle's vertices agree on the triangle's three materials, in corner order.
        int mixed = 0;
        for (int t = 0; t < mesh.getTriangleCount(); t++) {
            int[] corners = {mesh.triangleVertex(t, 0), mesh.triangleVertex(t, 1), mesh.triangleVertex(t, 2)};
            for (int slot = 0; slot < 3; slot++) {
                int id = mesh.materialId(corners[0], slot);
                assertEquals(id, mesh.materialId(corners[1], slot));
                assertEquals(id, mesh.materialId(corners[2], slot));
            }
            boolean uniform = mesh.vertexMaterial(corners[0]) == mesh.vertexMaterial(corners[1])
                    && mesh.vertexMaterial(corners[1]) == mesh.vertexMaterial(corners[2]);
            if (!uniform) {
                mixed++;
                for (int corner = 0; corner < 3; corner++) {
                    assertEquals(1F, mesh.materialWeight(corners[corner], corner), 0F,
                            "a mixed triangle's corner selects its own slot");
                }
            }
        }
        assertTrue(mixed > 0, "the material boundary should produce mixed triangles");
    }

    @Test
    public void testRaycastReportsTheMaterial() {
        Hit left = MarchingCubesRaycaster.raycast(GROUND, HALVES, 1F, 0F, new Vector3f(1.5F, 10F, 2.5F),
                new Vector3f(0F, -1F, 0F), 100F, NormalMode.GRADIENT);
        Hit right = MarchingCubesRaycaster.raycast(GROUND, HALVES, 1F, 0F, new Vector3f(6.5F, 10F, 2.5F),
                new Vector3f(0F, -1F, 0F), 100F, NormalMode.GRADIENT);
        assertNotNull(left);
        assertNotNull(right);
        assertEquals(1, left.material());
        assertEquals(2, right.material());
    }
}
