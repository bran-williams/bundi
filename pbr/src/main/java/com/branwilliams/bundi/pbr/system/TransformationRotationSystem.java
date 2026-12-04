package com.branwilliams.bundi.pbr.system;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.Scene;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.systems.MouseControlSystem;
import com.branwilliams.bundi.engine.util.Mathf;

import java.util.function.Supplier;

/**
 * @author Brandon
 * @since September 01, 2019
 */
public class TransformationRotationSystem extends MouseControlSystem {

    private final Supplier<Transformable> transformable;

    private final float rotationSpeed;

    private boolean rotating = false;

    public TransformationRotationSystem(Scene scene, Supplier<Transformable> transformable, float rotationSpeed) {
        super(scene, new ClassComponentMatcher(Transformable.class));
        this.transformable = transformable;
        this.rotationSpeed = rotationSpeed;
    }

    @Override
    protected void mouseMove(Engine engine, EntitySystemManager entitySystemManager, double interval,
                             float mouseX, float mouseY, float oldMouseX, float oldMouseY) {
        if (rotating) {
            Transformable transformable = this.transformable.get();
            // Transformable stores its rotation as a quaternion; getRotationAsEuler() returns a copy, so the
            // quaternion itself must be rotated. Rotating about the world axes keeps dragging aligned with the screen.
            float yaw = Mathf.toRadians((mouseX - oldMouseX) * rotationSpeed);
            float pitch = Mathf.toRadians((mouseY - oldMouseY) * rotationSpeed);
            transformable.getRotation().rotateLocalY(yaw).rotateLocalX(pitch);
        }
    }

    @Override
    public void press(Window window, float mouseX, float mouseY, int buttonId) {
        super.press(window, mouseX, mouseY, buttonId);
        rotating = true;
    }

    @Override
    public void release(Window window, float mouseX, float mouseY, int buttonId) {
        super.release(window, mouseX, mouseY, buttonId);
        rotating = false;
    }
}
