package com.branwilliams.cubes.water;

import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.DirectionalLight;
import com.branwilliams.cubes.world.MarchingCubeWorld;
import org.joml.Vector3f;

/**
 * What the water passes need from the scene.
 */
public interface WaterView {

    MarchingCubeWorld getWorld();

    Camera getCamera();

    DirectionalLight getSun();

    /**
     * @return The sky's linear radiance; reflections and fog fade toward it.
     * */
    Vector3f getSkyRadiance();

    float getFogDensity();

    /**
     * @return Seconds since the scene started: animates the surface and ripples.
     * */
    float getTime();

    RippleField getRipples();

    boolean isBakedLightEnabled();

    /**
     * @return True while the camera is under water.
     * */
    boolean isUnderwater();

    /**
     * @return The sky light (0..1) where the camera is, which dims the water's color under water.
     * */
    float getCameraSkyLight();

    /**
     * @return The sea beyond the loaded area, or null for none.
     * */
    default FarOcean getFarOcean() {
        return null;
    }

    /**
     * @return The height (world y) of the surface of the water the camera is in; meaningful while under water.
     * */
    default float getSurfaceHeight() {
        return 0F;
    }

    /**
     * @return The waves around the player (its wake, splashes), or null for none.
     * */
    default WakeField getWake() {
        return null;
    }

    /**
     * @return True to raise and lower the water's surface with its waves (needs OpenGL 4.0), false to shade it only.
     * */
    default boolean isWaterDisplaced() {
        return true;
    }
}
