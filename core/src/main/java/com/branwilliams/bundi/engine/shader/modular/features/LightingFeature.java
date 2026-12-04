package com.branwilliams.bundi.engine.shader.modular.features;

import com.branwilliams.bundi.engine.shader.DirectionalLight;
import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.LinearAttenuation;
import com.branwilliams.bundi.engine.shader.PointLight;
import com.branwilliams.bundi.engine.shader.modular.*;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * Shades the surface with an {@link Environment}'s ambient light, directional lights and point lights, using the
 * shading model's {@code shadeLight} and {@code shadeAmbient}. Does nothing for unlit shading models.
 * <br/><br/>
 * The number of lights is a uniform, so lights can be added or removed without recompiling, up to the maximums
 * given here. Lights beyond the maximum are ignored with a warning.
 * <br/><br/>
 * Directional lights are scaled by the surface field {@code directVisibility}, 1.0 unless another feature sets it in
 * the {@link Slot#SURFACE} slot (e.g. to keep the sun out of caves). {@link #ambient(boolean)} leaves out the ambient
 * term, for features that provide their own.
 */
public class LightingFeature implements ShaderFeature {

    public static final int DEFAULT_MAX_DIRECTIONAL_LIGHTS = 4;

    public static final int DEFAULT_MAX_POINT_LIGHTS = 8;

    private static final Logger log = LoggerFactory.getLogger(LightingFeature.class);

    private final Supplier<Environment> environment;

    private final int maxDirectionalLights;

    private final int maxPointLights;

    private final Vector3f radiance = new Vector3f();

    private boolean warnedTooManyLights;

    private boolean ambient = true;

    public LightingFeature(Supplier<Environment> environment) {
        this(environment, DEFAULT_MAX_DIRECTIONAL_LIGHTS, DEFAULT_MAX_POINT_LIGHTS);
    }

    public LightingFeature(Supplier<Environment> environment, int maxDirectionalLights, int maxPointLights) {
        if (maxDirectionalLights < 1 || maxPointLights < 1) {
            throw new IllegalArgumentException("Light maximums must be at least 1");
        }
        this.environment = environment;
        this.maxDirectionalLights = maxDirectionalLights;
        this.maxPointLights = maxPointLights;
    }

    /**
     * Sets whether this feature adds the environment's ambient light. Turn it off when another feature provides the
     * ambient term, such as baked light levels. Set it before the pass first renders.
     * */
    public LightingFeature ambient(boolean ambient) {
        this.ambient = ambient;
        return this;
    }

    public boolean isAmbient() {
        return ambient;
    }

    @Override
    public String key() {
        return "lighting(" + maxDirectionalLights + "," + maxPointLights + (ambient ? "" : ",noAmbient") + ")";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        if (!ctx.shadingModel().isLit()) {
            return;
        }
        ctx.define("MAX_DIR_LIGHTS", String.valueOf(maxDirectionalLights));
        ctx.define("MAX_POINT_LIGHTS", String.valueOf(maxPointLights));
        ctx.include(ShaderBuildContext.LIBRARY + "lights.glsl");

        ctx.registerUniform("ambientColor");
        ctx.registerUniform("dirLightCount");
        ctx.registerUniform("pointLightCount");
        for (int i = 0; i < maxDirectionalLights; i++) {
            ctx.registerUniform(dirLight(i, "direction"));
            ctx.registerUniform(dirLight(i, "radiance"));
        }
        for (int i = 0; i < maxPointLights; i++) {
            ctx.registerUniform(pointLight(i, "position"));
            ctx.registerUniform(pointLight(i, "radiance"));
            ctx.registerUniform(pointLight(i, "constant"));
            ctx.registerUniform(pointLight(i, "linear"));
            ctx.registerUniform(pointLight(i, "quadratic"));
        }

        ctx.surfaceField(GlslType.FLOAT, "directVisibility", "1.0");
        ctx.snippet(Slot.LIGHTING, 0, (ambient ? "color.rgb += shadeAmbient(surface, viewDir, ambientColor);\n" : "")
                + "color.rgb += shadeDirectionalLights(surface, viewDir);\n"
                + "color.rgb += shadePointLights(surface, viewDir);");
    }

    @Override
    public void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
        if (!program.getShadingModel().isLit()) {
            return;
        }
        Environment environment = this.environment.get();
        if (environment == null) {
            program.setUniform("ambientColor", radiance.zero());
            program.setUniform("dirLightCount", 0);
            program.setUniform("pointLightCount", 0);
            return;
        }

        program.setUniform("ambientColor", environment.getAmbient());

        int dirCount = 0;
        if (environment.hasDirectionalLights()) {
            for (DirectionalLight light : environment.getDirectionalLights()) {
                if (light == null || dirCount >= maxDirectionalLights) {
                    warnIfDropped(light);
                    continue;
                }
                program.setUniform(dirLight(dirCount, "direction"), light.getDirection());
                program.setUniform(dirLight(dirCount, "radiance"), light.getRadiance(radiance));
                dirCount++;
            }
        }
        program.setUniform("dirLightCount", dirCount);

        int pointCount = 0;
        if (environment.hasPointLights()) {
            for (PointLight light : environment.getPointLights()) {
                if (light == null || pointCount >= maxPointLights) {
                    warnIfDropped(light);
                    continue;
                }
                LinearAttenuation attenuation = light.getAttenuation();
                program.setUniform(pointLight(pointCount, "position"), light.getPosition());
                program.setUniform(pointLight(pointCount, "radiance"), light.getRadiance(radiance));
                program.setUniform(pointLight(pointCount, "constant"), attenuation.getConstant());
                program.setUniform(pointLight(pointCount, "linear"), attenuation.getLinear());
                program.setUniform(pointLight(pointCount, "quadratic"), attenuation.getQuadratic());
                pointCount++;
            }
        }
        program.setUniform("pointLightCount", pointCount);
    }

    private void warnIfDropped(Object light) {
        if (light != null && !warnedTooManyLights) {
            warnedTooManyLights = true;
            log.warn("The environment has more lights than this LightingFeature supports ({} directional, {} point); "
                    + "the rest are ignored", maxDirectionalLights, maxPointLights);
        }
    }

    private static String dirLight(int index, String member) {
        return "dirLights[" + index + "]." + member;
    }

    private static String pointLight(int index, String member) {
        return "pointLights[" + index + "]." + member;
    }

    public int getMaxDirectionalLights() {
        return maxDirectionalLights;
    }

    public int getMaxPointLights() {
        return maxPointLights;
    }
}
