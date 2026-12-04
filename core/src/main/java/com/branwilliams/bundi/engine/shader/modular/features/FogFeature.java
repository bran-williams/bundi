package com.branwilliams.bundi.engine.shader.modular.features;

import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.Fog;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.modular.*;
import org.joml.Vector4f;

import java.util.function.Supplier;

/**
 * Blends the lit color towards an {@link Environment}'s fog color with distance from the camera. The fog color is
 * treated as sRGB, so in linear output targets it is decoded first. Without fog, the density is 0 and nothing
 * changes.
 */
public class FogFeature implements ShaderFeature {

    private static final Vector4f NO_FOG_COLOR = new Vector4f();

    private final Supplier<Environment> environment;

    public FogFeature(Supplier<Environment> environment) {
        this.environment = environment;
    }

    @Override
    public String key() {
        return "fog";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        ctx.include(ShaderBuildContext.LIBRARY + "fog.glsl");
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.VEC4, "fogColor");
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, "fogDensity");
        ctx.snippet(Slot.POST, 0, "color.rgb = applyFog(color.rgb, -passViewPos.z, "
                + ctx.toLinear("fogColor.rgb") + ", fogDensity);");
    }

    @Override
    public void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
        Environment environment = this.environment.get();
        Fog fog = environment == null ? null : environment.getFog();
        if (fog == null) {
            program.setUniform("fogColor", NO_FOG_COLOR);
            program.setUniform("fogDensity", 0F);
        } else {
            program.setUniform("fogColor", fog.getColor());
            program.setUniform("fogDensity", fog.getDensity());
        }
    }
}
