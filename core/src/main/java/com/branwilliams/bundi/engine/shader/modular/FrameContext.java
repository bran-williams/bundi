package com.branwilliams.bundi.engine.shader.modular;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.Projection;

/**
 * Per-frame values bound to every composed program.
 *
 * @param projection The world projection.
 * @param camera The camera being rendered from.
 * @param exposure The exposure used by {@link OutputTarget#LDR_TONEMAPPED}.
 */
public record FrameContext(Projection projection, Camera camera, float exposure) {

    public FrameContext(Projection projection, Camera camera) {
        this(projection, camera, 1F);
    }
}
