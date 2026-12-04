package com.branwilliams.bundi.voxel.system.world;

import com.branwilliams.bundi.engine.core.Engine;
import com.branwilliams.bundi.engine.core.window.Window;
import com.branwilliams.bundi.engine.ecs.AbstractSystem;
import com.branwilliams.bundi.engine.ecs.EntitySystemManager;
import com.branwilliams.bundi.engine.ecs.IEntity;
import com.branwilliams.bundi.engine.ecs.matchers.ClassComponentMatcher;
import com.branwilliams.bundi.engine.util.ColorUtils;
import com.branwilliams.bundi.engine.util.Mathf;
import com.branwilliams.bundi.voxel.components.Atmosphere;
import org.joml.Vector3f;
import org.joml.Vector4f;

import static com.branwilliams.bundi.engine.util.ColorUtils.*;

public class AtmosphereSystem extends AbstractSystem {

    private final Vector4f NIGHT_SKY = new Vector4f(0F, 0F, 0.05F, 1.0F);

    private final Vector4f DAY_SKY = new Vector4f(0.2F, 0.5F, 0.8F, 1.0F);

    private float sunYaw;

    private float sunPitch = 90;

    private float pitchPerSecond = 16;

    private float yawPerSecond = 4;

    public AtmosphereSystem() {
        super(new ClassComponentMatcher(Atmosphere.class));
    }

    @Override
    public void init(Engine engine, EntitySystemManager entitySystemManager, Window window) {
        sunPitch = -90;
    }

    @Override
    public void update(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {

    }

    @Override
    public void fixedUpdate(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
        Vector3f direction = new Vector3f();

//        sunYaw += (float) (yawPerSecond * deltaTime);
//        sunPitch += (float) (pitchPerSecond * deltaTime);

        float yaw   = Mathf.toRadians(sunYaw);
        float pitch = Mathf.toRadians(sunPitch);

        direction.x = Mathf.cos(pitch) * Mathf.sin(yaw);
        direction.y = -Mathf.sin(pitch);
        direction.z = -Mathf.cos(pitch) * Mathf.cos(yaw);

        Vector3f sunPosition = direction.normalize().negate();

        for (IEntity entity : entitySystemManager.getEntities(this)) {
            Atmosphere atmosphere = entity.getComponent(Atmosphere.class);
            atmosphere.getSun().setDirection(sunPosition);

            // these checks are flipped in the GLSL.
            if (sunPosition.y > 0) {
                lerpSkyColor(atmosphere.getSkyColor(), ColorUtils.toARGB(NIGHT_SKY), ColorUtils.toARGB(DAY_SKY),
                    Mathf.clamp(Mathf.abs(sunPosition.y), 0F, 1F));
            } else if (sunPosition.y < 0) {
                atmosphere.getSkyColor().set(NIGHT_SKY);
            }
        }
    }


    public static void lerpSkyColor(Vector4f dst, int fromColor, int toColor, float amount) {
        float r = Mathf.lerp(redf(fromColor), redf(toColor), amount) / 255F;
        float g = Mathf.lerp(greenf(fromColor), greenf(toColor), amount) / 255F;
        float b = Mathf.lerp(bluef(fromColor), bluef(toColor), amount) / 255F;
        float a = Mathf.lerp(alphaf(fromColor), alphaf(toColor), amount) / 255F;
        dst.set(r, g, b, a);
    }
}
