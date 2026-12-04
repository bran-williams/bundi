package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.shader.Environment;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.modular.*;
import com.branwilliams.bundi.engine.shader.modular.features.LightingFeature;
import org.joml.Vector3f;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Turns the baked light levels of terrain meshes ({@link TerrainVertexElements#LIGHT}) into ambient light, and keeps
 * the sun out of places the sky can't see:
 * <pre>
 * sky   = skyColor * curve(sky level) * skyScale       (skyScale: a day/night factor)
 * block = blockColor * (curve(red), curve(green), curve(blue))
 * color += shadeAmbient(surface, sky + block + minimumAmbient)
 * </pre>
 * where {@code curve(level)} is 1.0 at level 15 and falls by {@code falloff} per level, to 0.0 at level 0. The
 * directional lights are scaled by {@code smoothstep(skyLo, 1.0, sky level)} through the surface's
 * {@code directVisibility}: full under open sky, none deep in caves. It isn't a real shadow, but it keeps sunlit
 * cave walls away at no cost.
 * <br/><br/>
 * This feature provides the ambient term for every lit variant, so pair it with
 * {@link LightingFeature#ambient(boolean) LightingFeature.ambient(false)}. Meshes without baked light get the plain
 * sky color as ambient, as LightingFeature would give them.
 */
public class BakedLightFeature implements ShaderFeature {

    public static final float DEFAULT_FALLOFF = 0.8F;

    public static final float DEFAULT_SKY_LO = 0.35F;

    private static final String SHADERS = "cubes/shaders/";

    private static final String SKY_COLOR = "bakedLight_skyColor";

    private static final String SKY_SCALE = "bakedLight_skyScale";

    private static final String BLOCK_COLOR = "bakedLight_blockColor";

    private static final String MINIMUM_AMBIENT = "bakedLight_minimumAmbient";

    private static final String ENABLED = "bakedLight_enabled";

    private static final String DEBUG = "bakedLight_debug";

    private final Supplier<Environment> environment;

    private final float falloff;

    private final float skyLo;

    private final Vector3f blockColor = new Vector3f(1F);

    private final Vector3f minimumAmbient = new Vector3f(0.004F, 0.004F, 0.005F);

    private Supplier<Float> skyScale = () -> 1F;

    private BooleanSupplier enabled = () -> true;

    private BooleanSupplier debugView = () -> false;

    /**
     * @param environment Its ambient color is the sky's color.
     * */
    public BakedLightFeature(Supplier<Environment> environment) {
        this(environment, DEFAULT_FALLOFF, DEFAULT_SKY_LO);
    }

    /**
     * @param falloff How much of the brightness each level keeps from the one above it, e.g. 0.8.
     * @param skyLo The sky level (0..1) below which no sunlight reaches a surface.
     * */
    public BakedLightFeature(Supplier<Environment> environment, float falloff, float skyLo) {
        this.environment = environment;
        this.falloff = falloff;
        this.skyLo = skyLo;
    }

    /**
     * Sets the color and intensity block light is multiplied by.
     * */
    public BakedLightFeature setBlockColor(Vector3f blockColor) {
        this.blockColor.set(blockColor);
        return this;
    }

    /**
     * Sets the ambient light added everywhere, so the darkest places aren't pure black.
     * */
    public BakedLightFeature setMinimumAmbient(Vector3f minimumAmbient) {
        this.minimumAmbient.set(minimumAmbient);
        return this;
    }

    /**
     * Sets the factor sky light is scaled by, e.g. for day and night.
     * */
    public BakedLightFeature setSkyScale(Supplier<Float> skyScale) {
        this.skyScale = skyScale;
        return this;
    }

    /**
     * Switches baked light on and off at runtime. Off, every surface gets the plain sky color and the full sun.
     * */
    public BakedLightFeature setEnabled(BooleanSupplier enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Switches a debug view that draws the light itself as color.
     * */
    public BakedLightFeature setDebugView(BooleanSupplier debugView) {
        this.debugView = debugView;
        return this;
    }

    @Override
    public String key() {
        return "bakedLight(" + glslFloat(falloff) + "," + glslFloat(skyLo) + ")";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        if (!ctx.shadingModel().isLit()) {
            return;
        }
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.VEC3, SKY_COLOR);
        if (!ctx.vertexFormat().hasElement(TerrainVertexElements.LIGHT)) {
            ctx.snippet(Slot.LIGHTING, 0, "color.rgb += shadeAmbient(surface, viewDir, " + SKY_COLOR + ");");
            return;
        }
        ctx.define("BAKED_LIGHT_FALLOFF", glslFloat(falloff));
        ctx.define("BAKED_LIGHT_SKY_LO", glslFloat(skyLo));
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, SKY_SCALE);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.VEC3, BLOCK_COLOR);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.VEC3, MINIMUM_AMBIENT);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, ENABLED);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, DEBUG);
        ctx.surfaceField(GlslType.FLOAT, "directVisibility", "1.0");
        ctx.include(SHADERS + "baked_light.glsl");

        String light = TerrainVertexElements.LIGHT.getPassName();
        ctx.snippet(Slot.SURFACE, 45, "surface.directVisibility = bakedLightSunVisibility(" + light + ");");
        ctx.snippet(Slot.LIGHTING, 0, "color.rgb += shadeAmbient(surface, viewDir, bakedLightIrradiance(" + light
                + "));");
        ctx.snippet(Slot.POST, 10000, "if (" + DEBUG + " > 0.5) {\n"
                + "    color.rgb = bakedLightDebugColor(" + light + ");\n"
                + "}");
    }

    @Override
    public void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
        if (!program.getShadingModel().isLit()) {
            return;
        }
        Environment environment = this.environment.get();
        program.setUniform(SKY_COLOR, environment == null ? new Vector3f() : environment.getAmbient());
        if (!program.getVertexFormat().hasElement(TerrainVertexElements.LIGHT)) {
            return;
        }
        program.setUniform(SKY_SCALE, skyScale.get());
        program.setUniform(BLOCK_COLOR, blockColor);
        program.setUniform(MINIMUM_AMBIENT, minimumAmbient);
        program.setUniform(ENABLED, enabled.getAsBoolean() ? 1F : 0F);
        program.setUniform(DEBUG, debugView.getAsBoolean() ? 1F : 0F);
    }

    private static String glslFloat(float value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
