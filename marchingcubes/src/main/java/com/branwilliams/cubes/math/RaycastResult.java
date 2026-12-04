package com.branwilliams.cubes.math;

import org.joml.Vector3f;
import org.joml.Vector3i;

/**
 * Where a ray meets the terrain's surface.
 *
 * @author Brandon
 * @since August 10, 2019
 */
public class RaycastResult {

    /** The exact point on the rendered surface, in world units. */
    public final Vector3f position;

    /** The unit surface normal at the point, facing the ray's origin. */
    public final Vector3f normal;

    /** The grid cell containing the point. */
    public final Vector3i cell;

    /** The distance from the ray's origin to the point. */
    public final float distance;

    /** The terrain material at the point. */
    public final int material;

    public RaycastResult(Vector3f position, Vector3f normal, Vector3i cell, float distance, int material) {
        this.position = position;
        this.normal = normal;
        this.cell = cell;
        this.distance = distance;
        this.material = material;
    }

    @Override
    public String toString() {
        return "RaycastResult{position=" + position + ", normal=" + normal + ", cell=" + cell
                + ", distance=" + distance + ", material=" + material + '}';
    }
}
