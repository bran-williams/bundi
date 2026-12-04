package com.branwilliams.bundi.voxel.system.player;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.IEntity;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.shader.Camera;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.systems.MouseControlSystem;
import com.branwilliams.bundi.voxel.scene.VoxelPlayGameScene;
import com.branwilliams.bundi.voxel.components.CameraComponent;
import com.branwilliams.bundi.voxel.components.PlayerState;

/**
 * Updates the camera rotation and position in order to follow an entities transformable and the mouse movements.
 *
 * @author Brandon
 * @since August 16, 2019
 */
public class PlayerCameraInputSystem extends MouseControlSystem {

    public PlayerCameraInputSystem(VoxelPlayGameScene scene) {
        super(scene, scene, new ClassComponentMatcher(Transformable.class, PlayerState.class, CameraComponent.class));
    }

    @Override
    protected void mouseMove(Engine engine, EntitySystemManager entitySystemManager, double deltaTime, float mouseX,
                             float mouseY, float oldMouseX, float oldMouseY) {
        for (IEntity entity : entitySystemManager.getEntities(this)) {
            CameraComponent cameraComponent = entity.getComponent(CameraComponent.class);

            Camera camera = cameraComponent.getCamera();
            float dYaw = (float) ((mouseX - oldMouseX) * cameraComponent.getCameraSpeed() * deltaTime);
            float dPitch = (float) (-(mouseY - oldMouseY) * cameraComponent.getCameraSpeed() * deltaTime);
            camera.rotate(dYaw, dPitch);
        }
    }
}
