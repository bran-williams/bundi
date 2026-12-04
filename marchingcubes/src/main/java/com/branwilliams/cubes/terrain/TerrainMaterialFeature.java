package com.branwilliams.cubes.terrain;

import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.Projection;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElements;
import com.branwilliams.bundi.engine.shader.modular.*;
import org.joml.Vector4f;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;

/**
 * Fills in the surface from terrain materials: albedo, normal, ambient occlusion, roughness and metallic, blended
 * between the three materials of each triangle (see {@link TerrainVertexElements}) by their weights and height maps.
 * Does nothing for meshes without terrain vertex attributes, so it can share a render pass with other meshes.
 * <br/><br/>
 * With {@link TerrainDisplacementSettings}, it also tessellates the terrain and displaces it along its normals by the
 * materials' height maps, which needs an OpenGL 4.0 context. The textures are sampled at the undisplaced position,
 * so they stay where the height map put the bumps.
 */
public class TerrainMaterialFeature implements ShaderFeature {

    /** The default for how strongly heights decide blends; see {@link #TerrainMaterialFeature}. */
    public static final float DEFAULT_HEIGHT_BLEND_CONTRAST = 12F;

    private static final String SHADERS = "cubes/shaders/";

    /** Texture units for the arrays, above those material texture slots use. */
    private static final int ALBEDO_UNIT = 13;

    private static final int NORMAL_UNIT = 14;

    private static final int ORM_UNIT = 15;

    private static final String TERRAIN_POSITION = "passTerrainPosition";

    private static final String PIXELS_PER_UNIT = "terrain_tessPixelsPerUnit";

    private static final String DISPLACEMENT_STRENGTH = "terrain_displacementStrength";

    private final Supplier<TerrainTextureArrays> textures;

    private final float blendSharpness;

    private final float heightBlendContrast;

    private final TerrainDisplacementSettings displacement;

    private final Vector4f materialData = new Vector4f();

    private BooleanSupplier displacementEnabled = () -> true;

    public TerrainMaterialFeature(Supplier<TerrainTextureArrays> textures, float blendSharpness) {
        this(textures, blendSharpness, DEFAULT_HEIGHT_BLEND_CONTRAST, null);
    }

    /**
     * @param textures The terrain's texture arrays.
     * @param blendSharpness How sharply the three triplanar projections blend; higher is sharper.
     * @param heightBlendContrast How strongly the materials' heights decide their blend: a material shows over its
     *                            neighbor with 2^(contrast * height difference) times its weight. 0 blends by weight
     *                            alone.
     * @param displacement How to tessellate and displace the terrain, or null to draw it flat with normal maps.
     * */
    public TerrainMaterialFeature(Supplier<TerrainTextureArrays> textures, float blendSharpness,
                                  float heightBlendContrast, TerrainDisplacementSettings displacement) {
        this.textures = textures;
        this.blendSharpness = blendSharpness;
        this.heightBlendContrast = heightBlendContrast;
        this.displacement = displacement;
    }

    /**
     * Switches displacement on and off at runtime, without recompiling: when off, nothing is subdivided or moved.
     * */
    public TerrainMaterialFeature setDisplacementEnabled(BooleanSupplier displacementEnabled) {
        this.displacementEnabled = displacementEnabled;
        return this;
    }

    /**
     * @return The displacement settings, or null if the terrain is drawn flat.
     * */
    public TerrainDisplacementSettings getDisplacement() {
        return displacement;
    }

    @Override
    public String key() {
        return "terrainMaterials(" + TerrainMaterialRegistry.MAX_MATERIALS + "," + blendSharpness + ","
                + heightBlendContrast + "," + displacement + ")";
    }

    @Override
    public void contribute(ShaderBuildContext ctx) {
        if (!ctx.vertexFormat().hasElement(TerrainVertexElements.MATERIAL_IDS)
                || !ctx.vertexFormat().hasElement(TerrainVertexElements.MATERIAL_WEIGHTS)) {
            return;
        }
        ctx.define("MAX_TERRAIN_MATERIALS", String.valueOf(TerrainMaterialRegistry.MAX_MATERIALS));
        ctx.define("TERRAIN_BLEND_SHARPNESS", glslFloat(blendSharpness));
        ctx.define("TERRAIN_HEIGHT_BLEND_CONTRAST", glslFloat(heightBlendContrast));

        declareSampler(ctx, ShaderStage.FRAGMENT, "terrain_albedo", ALBEDO_UNIT);
        declareSampler(ctx, ShaderStage.FRAGMENT, "terrain_normal", NORMAL_UNIT);
        declareSampler(ctx, ShaderStage.FRAGMENT, "terrain_orm", ORM_UNIT);
        for (int id = 0; id < TerrainMaterialRegistry.MAX_MATERIALS; id++) {
            ctx.registerUniform(materialUniform(id));
            ctx.registerUniform(displacementUniform(id));
        }

        ctx.include(ShaderBuildContext.LIBRARY + "triplanar.glsl");
        ctx.include(SHADERS + "terrain_materials.glsl");

        String samplePosition = "passWorldPos";
        if (displacement != null && ctx.vertexFormat().hasElement(VertexElements.NORMAL)) {
            contributeDisplacement(ctx);
            samplePosition = TERRAIN_POSITION;
        }

        String ids = TerrainVertexElements.MATERIAL_IDS.getPassName();
        String weights = TerrainVertexElements.MATERIAL_WEIGHTS.getPassName();
        // The albedo array is sRGB, so samples are linear; gamma-space outputs get sRGB values back.
        String albedo = ctx.outputTarget().isLinear() ? "terrain.albedo" : "linearToSrgb(terrain.albedo)";
        ctx.snippet(Slot.SURFACE, 35, "TerrainSurface terrain = sampleTerrain(" + samplePosition
                + ", geometricNormal, " + ids + ", " + weights + ");\n"
                + "surface.baseColor = vec4(" + albedo + ", 1.0);\n"
                + "surface.normal = terrain.normal;\n"
                + "surface.ao = terrain.ao;\n"
                + "surface.roughness = terrain.roughness;\n"
                + "surface.metallic = terrain.metallic;");
    }

    /**
     * Tessellates each triangle by its edges' screen size and displaces the generated vertices along the normal.
     * */
    private void contributeDisplacement(ShaderBuildContext ctx) {
        ctx.enableTessellation();
        ctx.define("TERRAIN_MAX_TESS_LEVEL", glslFloat(displacement.maxTessellationLevel()));
        ctx.define("TERRAIN_DISPLACEMENT_FADE_START", glslFloat(displacement.fadeStart()));
        ctx.define("TERRAIN_DISPLACEMENT_FADE_END", glslFloat(displacement.fadeEnd()));
        ctx.define("TERRAIN_MIN_SAMPLE_SPACING", glslFloat(displacement.minSampleSpacing()));

        ctx.uniform(ShaderStage.TESS_CONTROL, GlslType.FLOAT, PIXELS_PER_UNIT);
        ctx.uniform(ShaderStage.TESS_EVALUATION, GlslType.FLOAT, PIXELS_PER_UNIT);
        ctx.uniform(ShaderStage.TESS_CONTROL, GlslType.FLOAT, DISPLACEMENT_STRENGTH);
        ctx.uniform(ShaderStage.TESS_EVALUATION, GlslType.FLOAT, DISPLACEMENT_STRENGTH);
        declareSampler(ctx, ShaderStage.TESS_EVALUATION, "terrain_orm", ORM_UNIT);
        ctx.include(ShaderStage.TESS_CONTROL, SHADERS + "terrain_tessellation.glsl");
        ctx.include(ShaderStage.TESS_EVALUATION, ShaderBuildContext.LIBRARY + "triplanar.glsl");
        ctx.include(ShaderStage.TESS_EVALUATION, SHADERS + "terrain_displacement.glsl");

        // Texturing reads the undisplaced position, so it matches the heights the displacement used.
        ctx.varying(GlslType.VEC3, TERRAIN_POSITION, "worldPosition.xyz");

        String ids = TerrainVertexElements.MATERIAL_IDS.getPassName();
        String weights = TerrainVertexElements.MATERIAL_WEIGHTS.getPassName();
        String normal = VertexElements.NORMAL.getPassName();
        StringBuilder levels = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            levels.append("float terrainDisplacement").append(i).append(" = terrainVertexDisplacement(")
                    .append(ids).append('[').append(i).append("], ").append(weights).append('[').append(i)
                    .append("]);\n");
        }
        levels.append("outerLevels = vec3(\n")
                .append("    ").append(edgeLevel(1, 2)).append(",\n")
                .append("    ").append(edgeLevel(2, 0)).append(",\n")
                .append("    ").append(edgeLevel(0, 1)).append(");");
        ctx.snippet(Slot.TESS_CONTROL, 0, levels.toString());

        ctx.snippet(Slot.TESS_EVALUATION, 0, "vec3 terrainNormal = normalize(" + normal + ");\n"
                + "worldPosition.xyz += terrainNormal * terrainDisplacement(" + TERRAIN_POSITION
                + ", terrainNormal, " + ids + ", " + weights + ");");
    }

    private static String edgeLevel(int a, int b) {
        return "terrainEdgeLevel(passWorldPos[" + a + "], passWorldPos[" + b + "], terrainDisplacement" + a
                + ", terrainDisplacement" + b + ")";
    }

    private static void declareSampler(ShaderBuildContext ctx, ShaderStage stage, String name, int unit) {
        ctx.uniform(stage, GlslType.SAMPLER_2D_ARRAY, name);
        ctx.samplerUnit(name, unit);
    }

    @Override
    public void bindPerFrame(ModularShaderProgram program, FrameContext frame) {
        if (!program.getVertexFormat().hasElement(TerrainVertexElements.MATERIAL_IDS)) {
            return;
        }
        TerrainTextureArrays arrays = textures.get();
        if (arrays == null) {
            return;
        }
        glActiveTexture(GL_TEXTURE0 + ALBEDO_UNIT);
        arrays.getAlbedo().bind();
        glActiveTexture(GL_TEXTURE0 + NORMAL_UNIT);
        arrays.getNormal().bind();
        glActiveTexture(GL_TEXTURE0 + ORM_UNIT);
        arrays.getOrm().bind();
        glActiveTexture(GL_TEXTURE0);

        for (int id : arrays.getMaterialIds()) {
            float[] layers = arrays.getMaterialLayers(id);
            program.setUniform(materialUniform(id), materialData.set(layers[0], layers[1], layers[2], 0F));
            float[] displacement = arrays.getMaterialDisplacement(id);
            program.setUniform(displacementUniform(id), materialData.set(displacement[0], displacement[1],
                    displacement[2], displacement[3]));
        }

        if (program.isTessellated() && displacement != null) {
            program.setUniform(PIXELS_PER_UNIT, pixelsPerUnit(frame.projection()));
            program.setUniform(DISPLACEMENT_STRENGTH, displacementEnabled.getAsBoolean() ? 1F : 0F);
        }
    }

    /**
     * @return How many target edge lengths a world unit covers on screen at distance 1, so an edge of length L at
     * distance d needs L * pixelsPerUnit / d segments.
     * */
    private float pixelsPerUnit(Projection projection) {
        double halfFov = Math.toRadians(projection.getFov()) * 0.5;
        double pixels = projection.getWindow().getHeight() / (2.0 * Math.tan(halfFov));
        return (float) (pixels / displacement.targetEdgePixels());
    }

    private static String glslFloat(float value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    private static String materialUniform(int id) {
        return "terrain_materials[" + id + "]";
    }

    private static String displacementUniform(int id) {
        return "terrain_displacement[" + id + "]";
    }
}
