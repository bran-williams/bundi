package com.branwilliams.cubes.system;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Lockable;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.systems.MouseControlSystem;
import com.branwilliams.cubes.CubesScene;
import com.branwilliams.cubes.player.CameraMode;
import com.branwilliams.cubes.player.Player;
import com.branwilliams.cubes.player.PlayerInput;

import static org.lwjgl.glfw.GLFW.*;

/**
 * Controls the player with the keyboard and mouse while the camera follows it: WASD moves relative to the camera,
 * Space jumps (held while falling, it glides), Shift runs, the mouse turns the camera around the player and the wheel
 * zooms (unless editing, where the wheel sets the edit rate).
 * <br/><br/>
 * Locked while a screen is open or the debug camera is in use; the player then gets no input.
 */
public class PlayerControlSystem extends MouseControlSystem {

    private final CubesScene scene;

    private final float rotationSpeed;

    public PlayerControlSystem(CubesScene scene, float rotationSpeed) {
        super(scene, Lockable.ofImmutable(() -> scene.isPaused() || scene.getCameraMode() != CameraMode.FOLLOW),
                new ClassComponentMatcher(Transformable.class));
        this.scene = scene;
        this.rotationSpeed = rotationSpeed;
    }

    @Override
    public void update(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
        super.update(engine, entitySystemManager, deltaTime);
        Player player = scene.getPlayer();
        if (player == null) {
            return;
        }
        PlayerInput input = player.getInput();
        if (getLockable().isLocked()) {
            input.clear();
            return;
        }
        Window window = engine.getWindow();
        float forward = axis(window, GLFW_KEY_W, GLFW_KEY_S);
        float strafe = axis(window, GLFW_KEY_D, GLFW_KEY_A);
        input.setMove(forward, strafe, player.getFollowCamera().getYaw());
        input.jump = window.isKeyPressed(GLFW_KEY_SPACE);
        input.sprint = window.isKeyPressed(GLFW_KEY_LEFT_SHIFT);
    }

    private static float axis(Window window, int positiveKey, int negativeKey) {
        return (window.isKeyPressed(positiveKey) ? 1F : 0F) - (window.isKeyPressed(negativeKey) ? 1F : 0F);
    }

    @Override
    protected void mouseMove(Engine engine, EntitySystemManager entitySystemManager, double interval, float mouseX,
                             float mouseY, float oldMouseX, float oldMouseY) {
        Player player = scene.getPlayer();
        if (player != null) {
            player.getFollowCamera().rotate((mouseX - oldMouseX) * rotationSpeed,
                    -(mouseY - oldMouseY) * rotationSpeed);
        }
    }

    @Override
    public void wheel(Window window, double xoffset, double yoffset) {
        Player player = scene.getPlayer();
        if (player == null || getLockable().isLocked() || scene.getPlayerState().isShouldEdit()) {
            return;
        }
        player.getFollowCamera().zoom((float) -yoffset * 0.5F);
    }
}
