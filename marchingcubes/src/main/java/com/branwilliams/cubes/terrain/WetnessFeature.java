package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.modular.*;
import com.branwilliams.cubes.water.WetnessVolume;
import org.joml.Vector3f;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11.glBindTexture;
import static org.lwjgl.opengl.GL12.GL_TEXTURE_3D;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * Water on the terrain, from the {@link WetnessVolume} around the camera: darker and glossier where water is, runs or
 * recently was. The water itself, however thin, is drawn by the water's own sheets on top of the terrain (see
 * {@link com.branwilliams.cubes.water.WaterMesher}); this is only the ground being wet. The volume is read half a cell
 * out from the surface (on the open side), where the water sits, and blends smoothly between points. Nothing is
 * remeshed when water moves.
 */
public class WetnessFeature implements ShaderFeature {

    private static final String VOLUME = "wetness_volume";

    private static final String ORIGIN = "wetness_origin";

    private static final String CUBE_SIZE = "wetness_cubeSize";

    private static final String ENABLED = "wetness_enabled";

    private static final String TIME = "wetness_time";

    private static final int UNIT = 12;

    /** How dark wet ground gets (the albedo is multiplied by this). */
    private static final String WET_DARKENING = "0.6";

    /** How smooth wet ground gets. */
    private static final String WET_ROUGHNESS = "0.25";

    private final Supplier<WetnessVolume> volume;

    private final float cubeSize;

    private BooleanSupplier enabled = () -> true;

    private Supplier<Float> time = () -> 0F;

    private final Vector3f origin = new Vector3f();

    public WetnessFeature(Supplier<WetnessVolume> volume, float cubeSize) {
        this.volume = volume;
        this.cubeSize = cubeSize;
    }

    public WetnessFeature setEnabled(BooleanSupplier enabled) {
        this.enabled = enabled;
        return this;
    }

    /**
     * Sets the clock that moves running water's highlights (the water's own).
     * */
    public WetnessFeature setTime(Supplier<Float> time) {
        this.time = time;
        return this;
    }

    @Override
    public String key() {
        return "wetness";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        if (!ctx.shadingModel().isLit() || !ctx.vertexFormat().hasElement(TerrainVertexElements.MATERIAL_IDS)) {
            return;
        }
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.SAMPLER_3D, VOLUME);
        ctx.samplerUnit(VOLUME, UNIT);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.VEC3, ORIGIN);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, CUBE_SIZE);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, ENABLED);
        ctx.uniform(ShaderStage.FRAGMENT, GlslType.FLOAT, TIME);
        String size = "vec3(" + WetnessVolume.SIZE_X + ".0, " + WetnessVolume.SIZE_Y + ".0, "
                + WetnessVolume.SIZE_Z + ".0)";
        String[] lines = {
                "{",
                "    vec3 wetPoint = passWorldPos / " + CUBE_SIZE + " + geometricNormal * 0.5;",
                "    vec3 wetOffset = wetPoint - " + ORIGIN + ";",
                "    vec4 water = vec4(0.0, 0.0, 128.0 / 255.0, 128.0 / 255.0);",
                "    if (all(greaterThanEqual(wetOffset, vec3(0.5))) && all(lessThan(wetOffset, " + size
                        + " - 0.5))) {",
                "        water = texture(" + VOLUME + ", (wetPoint + 0.5) / " + size + ");",
                "    }",
                // Wet ground, and ground under running water (the water's sheet is drawn over it).
                "    float wet = max(water.r, water.g) * " + ENABLED + ";",
                "    surface.baseColor.rgb *= mix(1.0, " + WET_DARKENING + ", wet);",
                "    surface.roughness = mix(surface.roughness, " + WET_ROUGHNESS + ", wet);",
                "}"
        };
        ctx.snippet(Slot.SURFACE, 40, String.join("\n", lines));
    }

    @Override
    public void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
        if (!program.getShadingModel().isLit()
                || !program.getVertexFormat().hasElement(TerrainVertexElements.MATERIAL_IDS)) {
            return;
        }
        WetnessVolume wetness = volume.get();
        glActiveTexture(GL_TEXTURE0 + UNIT);
        glBindTexture(GL_TEXTURE_3D, wetness == null ? 0 : wetness.getTexture());
        glActiveTexture(GL_TEXTURE0);
        if (wetness != null) {
            origin.set(wetness.getOrigin().x, wetness.getOrigin().y, wetness.getOrigin().z);
        }
        program.setUniform(ORIGIN, origin);
        program.setUniform(CUBE_SIZE, cubeSize);
        program.setUniform(ENABLED, wetness != null && enabled.getAsBoolean() ? 1F : 0F);
        program.setUniform(TIME, time.get());
    }

    private static String glslFloat(float value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
