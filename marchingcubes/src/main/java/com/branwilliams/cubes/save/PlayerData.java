package com.branwilliams.cubes.save;

import org.joml.Vector3f;

/**
 * The player as saved in {@code world.dat}: the camera, and the editing settings.
 *
 * @param yaw The camera's yaw in degrees. The camera is described by yaw and pitch, not a quaternion.
 * @param tool The ordinal of {@link com.branwilliams.cubes.PlayerState.Tool}.
 * @param selectedMaterial The material's name, so it survives changes to material ids.
 */
public record PlayerData(Vector3f position, float yaw, float pitch, int tool, int editRadius, float editRate,
                         String selectedMaterial) {

    public PlayerData {
        position = new Vector3f(position);
    }
}
