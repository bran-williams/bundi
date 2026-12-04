package com.branwilliams.cubes.player;

import com.branwilliams.cubes.math.RaycastResult;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.IsoSampler;
import com.branwilliams.cubes.utils.MarchingCubesPolygonizer.NormalMode;
import com.branwilliams.cubes.utils.MarchingCubesRaycaster;
import org.joml.Vector3f;

/**
 * A {@link CollisionWorld} over an analytic density field (cube size 1, iso level 0), with optional still water up
 * to a surface height. As in the world, only empty points hold water, each filling its cell from the bottom.
 */
class FieldCollisionWorld implements CollisionWorld {

    private final IsoSampler density;

    private float waterSurface = Float.NEGATIVE_INFINITY;

    boolean hasTerrain = true;

    FieldCollisionWorld(IsoSampler density) {
        this.density = density;
    }

    FieldCollisionWorld withWaterSurface(float height) {
        this.waterSurface = height;
        return this;
    }

    @Override
    public float getCubeSize() {
        return 1F;
    }

    @Override
    public float getIsoLevel() {
        return 0F;
    }

    @Override
    public float getDensity(int gridX, int gridY, int gridZ) {
        return density.sample(gridX, gridY, gridZ);
    }

    @Override
    public RaycastResult raycast(Vector3f origin, Vector3f direction, float distance) {
        MarchingCubesRaycaster.Hit hit = MarchingCubesRaycaster.raycast(density, 1F, 0F, origin, direction, distance,
                NormalMode.GRADIENT);
        return hit == null ? null : new RaycastResult(hit.position(), hit.normal(), hit.cell(), hit.distance(), 0);
    }

    @Override
    public float getWaterFraction(int gridX, int gridY, int gridZ) {
        if (density.sample(gridX, gridY, gridZ) >= 0F) {
            return 0F;
        }
        // The cell spans gridY - 0.5 to gridY + 0.5.
        return Math.max(0F, Math.min(1F, waterSurface - (gridY - 0.5F)));
    }

    @Override
    public boolean hasTerrain(float worldX, float worldZ) {
        return hasTerrain;
    }

    @Override
    public float getTopY() {
        return 64F;
    }
}
