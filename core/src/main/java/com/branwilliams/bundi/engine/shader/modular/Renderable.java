package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shape.AABB3f;

/**
 * One thing for a {@link ModularRenderPass} to draw: its transform, mesh and material. An interface rather than a
 * record so long-lived objects (e.g. terrain sections) can implement it directly, with no allocation per frame.
 */
public interface Renderable {

    Transformable getTransform();

    Mesh getMesh();

    Material getMaterial();

    /**
     * @return World-space bounds for frustum culling, or null to never cull.
     * */
    AABB3f getBounds();
}
