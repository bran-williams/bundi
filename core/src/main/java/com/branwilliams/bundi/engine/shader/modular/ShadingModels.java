package com.branwilliams.bundi.engine.shader.modular;

/**
 * The built-in shading models.
 */
public final class ShadingModels {

    private ShadingModels() {}

    /**
     * Outputs the surface's base color plus emissive light, ignoring lights.
     * */
    public static final ShadingModel UNLIT = new LibraryShadingModel("unlit", false, null);

    /**
     * Lambert diffuse plus Blinn-Phong specular. Reads base color, specular, shininess and ambient occlusion.
     * */
    public static final ShadingModel BLINN_PHONG = new LibraryShadingModel("blinn_phong", true,
            ShaderBuildContext.LIBRARY + "brdf_blinn_phong.glsl");

    /**
     * Cook-Torrance GGX, metallic-roughness workflow. Reads base color, metallic, roughness and ambient occlusion.
     * Use an output target that lights in linear space ({@link OutputTarget#HDR} or
     * {@link OutputTarget#LDR_TONEMAPPED}) for correct results.
     * */
    public static final ShadingModel PBR = new LibraryShadingModel("pbr", true,
            ShaderBuildContext.LIBRARY + "brdf_pbr.glsl");

    /**
     * A shading model implemented entirely by one GLSL library.
     * */
    private static final class LibraryShadingModel implements ShadingModel {

        private final String id;

        private final boolean lit;

        private final String library;

        private LibraryShadingModel(String id, boolean lit, String library) {
            this.id = id;
            this.lit = lit;
            this.library = library;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public boolean isLit() {
            return lit;
        }

        @Override
        public void contribute(ShaderBuildContext ctx) {
            if (library != null) {
                ctx.include(library);
            }
        }

        @Override
        public String toString() {
            return "ShadingModel{" + id + '}';
        }
    }
}
