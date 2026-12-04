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

public class FogSystem extends AbstractSystem {

    private final Vector4f UNDERGROUND_COLOR = new Vector4f(0.3F);

    private final float UNDERGROUND_HEIGHT_FACTOR = 0.5F;

    public FogSystem() {
        super(new ClassComponentMatcher(Atmosphere.class));
    }

    @Override
    public void init(Engine engine, EntitySystemManager entitySystemManager, Window window) {
    }

    @Override
    public void update(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {

    }

    @Override
    public void fixedUpdate(Engine engine, EntitySystemManager entitySystemManager, double deltaTime) {
        for (IEntity entity : entitySystemManager.getEntities(this)) {
            Atmosphere atmosphere = entity.getComponent(Atmosphere.class);
            Vector3f sunPosition = atmosphere.getSun().getDirection().normalize().negate();

            if (sunPosition.y < 0) {
//                atmosphere.getFog().getColor().set(UNDERGROUND_COLOR);
                lerpFogColor(atmosphere.getFog().getColor(), ColorUtils.toARGB(atmosphere.getSkyColor()),
                        ColorUtils.toARGB(UNDERGROUND_COLOR), Mathf.clamp(Mathf.abs(sunPosition.y), 0F, 1F));
            } else if (sunPosition.y >= 0) {
                atmosphere.getFog().getColor().set(atmosphere.getSkyColor());
            }
        }
    }

    public static void lerpFogColor(Vector4f dst, int fromColor, int toColor, float amount) {
        float r = Mathf.lerp(redf(fromColor), redf(toColor), amount) / 255F;
        float g = Mathf.lerp(greenf(fromColor), greenf(toColor), amount) / 255F;
        float b = Mathf.lerp(bluef(fromColor), bluef(toColor), amount) / 255F;
        float a = Mathf.lerp(alphaf(fromColor), alphaf(toColor), amount) / 255F;
        dst.set(r, g, b, a);
    }
}
