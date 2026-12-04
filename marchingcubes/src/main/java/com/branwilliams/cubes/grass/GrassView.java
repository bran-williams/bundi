package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.DirectionalLight;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.PointLight;
import org.joml.Vector3f;

/**
 * What the {@link GrassRenderPass} needs from the scene.
 */
public interface GrassView {

    /**
     * @return The grass, or null while there is no world.
     * */
    GrassField getGrass();

    /**
     * @return The kinds of grass and their models, or null.
     * */
    GrassCatalog getGrassCatalog();

    /**
     * @return The terrain's textures, which blades take their roots' color from; null if not loaded.
     * */
    com.branwilliams.cubes.terrain.TerrainTextureArrays getTerrainTextures();

    boolean isGrassEnabled();

    Camera getCamera();

    /**
     * @return The ambient (sky) color and the fog.
     * */
    Environment getEnvironment();

    DirectionalLight getSun();

    /**
     * @return The light carried with the camera, or null.
     * */
    PointLight getPlayerLight();

    boolean isBakedLightEnabled();

    boolean isLightDebugView();

    float getTime();

    /**
     * Writes where the player's feet are and how far around them grass is pushed aside (w).
     *
     * @return False if nothing pushes grass.
     * */
    boolean getGrassInteractor(org.joml.Vector4f dest);

    /**
     * @return The wind's horizontal direction (unit length) and strength (z).
     * */
    default Vector3f getWind(Vector3f dest) {
        return dest.set(0.8F, 0.6F, 0.55F);
    }
}
