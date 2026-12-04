package com.branwilliams.bundi.engine.material;

import com.branwilliams.bundi.engine.core.Destructible;
import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;
import com.branwilliams.bundi.engine.shader.modular.ShadingModel;
import com.branwilliams.bundi.engine.texture.Texture;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.*;

/**
 * A set of textures and values used to render a surface.
 * <br/><br/>
 * Materials rendered by the modular shading system also carry a {@link ShadingModel} and a {@link MaterialFormat}
 * describing which surface inputs they provide. Build those with {@link #builder(ShadingModel)}. Simple materials
 * (skyboxes, fonts, hand-written shaders) can still be created from textures alone.
 * <br/><br/>
 * Created by Brandon Williams on 11/21/2017.
 */
public class Material implements Destructible {

    public static final float DEFAULT_TRIPLANAR_TILE = 0.5F;

    public static final float DEFAULT_TRIPLANAR_SHARPNESS = 4F;

    private ShadingModel shadingModel;

    private MaterialFormat materialFormat;

    /**
     * Each texture is mapped to the texture unit of its index, between 0-31.
     * */
    private Texture[] textures;

    private final Map<SurfaceInput<?>, Object> constants = new HashMap<>();

    /**
     * Arbitrary values for code outside the modular shading system.
     * */
    private final Map<String, Object> properties = new HashMap<>();

    private float triplanarTile = DEFAULT_TRIPLANAR_TILE;

    private float triplanarSharpness = DEFAULT_TRIPLANAR_SHARPNESS;

    public Material(Texture... textures) {
        this.textures = textures;
    }

    public Material() {
        this((Texture[]) null);
    }

    public Material(ShadingModel shadingModel, MaterialFormat materialFormat) {
        this();
        this.shadingModel = shadingModel;
        this.materialFormat = materialFormat;
    }

    public static Builder builder(ShadingModel shadingModel) {
        return new Builder(shadingModel);
    }

    /**
     * @return True if this material can be rendered by the modular shading system.
     * */
    public boolean isModular() {
        return shadingModel != null && materialFormat != null;
    }

    public ShadingModel getShadingModel() {
        return shadingModel;
    }

    /**
     * Changes the shading model. The material format and values are kept, so a material can switch between models
     * that read the same inputs.
     * */
    public void setShadingModel(ShadingModel shadingModel) {
        this.shadingModel = shadingModel;
    }

    public MaterialFormat getMaterialFormat() {
        return materialFormat;
    }

    public void setMaterialFormat(MaterialFormat materialFormat) {
        this.materialFormat = materialFormat;
    }

    /**
     * @return The constant value of the input, or null if it has none.
     * */
    @SuppressWarnings("unchecked")
    public <T> T getConstant(SurfaceInput<T> input) {
        return (T) constants.get(input);
    }

    /**
     * Sets the value of an input whose source is {@link InputSource.Constant}.
     * */
    public <T> void setConstant(SurfaceInput<T> input, T value) {
        checkConstantType(input, value);
        constants.put(input, value);
    }

    public float getTriplanarTile() {
        return triplanarTile;
    }

    public void setTriplanarTile(float triplanarTile) {
        this.triplanarTile = triplanarTile;
    }

    public float getTriplanarSharpness() {
        return triplanarSharpness;
    }

    public void setTriplanarSharpness(float triplanarSharpness) {
        this.triplanarSharpness = triplanarSharpness;
    }

    public <T> void setProperty(String name, T value) {
        properties.put(name, value);
    }

    @SuppressWarnings("unchecked")
    public <T> T getProperty(String name) {
        return (T) properties.get(name);
    }

    @SuppressWarnings("unchecked")
    public <T> T getPropertyOrDefault(String name, T defaultProperty) {
        return (T) properties.getOrDefault(name, defaultProperty);
    }

    public boolean hasProperty(String name) {
        return properties.containsKey(name);
    }

    /**
     * @return The texture bound to the named slot of this material's format, or null.
     * */
    public Texture getTexture(String slotName) {
        if (materialFormat == null) {
            return null;
        }
        TextureSlot slot = materialFormat.getSlot(slotName);
        return slot == null ? null : getTexture(slot.unit());
    }

    /**
     * Replaces the texture in the named slot of this material's format.
     *
     * @return The texture which used to be in that slot.
     * */
    public Texture setTexture(String slotName, Texture texture) {
        TextureSlot slot = materialFormat == null ? null : materialFormat.getSlot(slotName);
        if (slot == null) {
            throw new IllegalArgumentException("No texture slot named " + slotName + " in " + materialFormat);
        }
        return setTexture(slot.unit(), texture);
    }

    /**
     * @return The texture which used to be in that position.
     * */
    public Texture setTexture(int id, Texture texture) {
        if (texture == null)
            throw new NullPointerException("Texture cannot be null!");

        // No textures
        if (this.textures == null) {
            this.textures = new Texture[id + 1];
            this.textures[id] = texture;
            return null;
        // Fits within our array
        } else if (id >= 0 && id < this.textures.length) {
            Texture old = this.textures[id];
            this.textures[id] = texture;
            return old;
        // Does not fit within our array
        } else {
            this.textures = Arrays.copyOf(textures, id + 1);
            this.textures[id] = texture;
            return null;
        }
    }

    /**
     * Puts the provided texture in the 0th position for this material.
     * */
    public Texture setTexture(Texture texture) {
        return setTexture(0, texture);
    }

    /**
     * Sets the textures of this material.
     * */
    public void setTextures(Texture... textures) {
        this.textures = textures;
    }

    public Texture[] getTextures() {
        return textures;
    }

    public Texture getTexture(int id) {
        if (textures != null && id >= 0 && id < textures.length) {
            return textures[id];
        }
        return null;
    }

    /**
     * @return True if this material has any textures.
     * */
    public boolean hasTextures() {
        return textures != null;
    }

    @Override
    public void destroy() {
        if (textures != null) {
            Arrays.stream(textures).filter(Objects::nonNull).forEach(Texture::destroy);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Material)) return false;
        Material material = (Material) o;
        return Float.compare(material.triplanarTile, triplanarTile) == 0
                && Float.compare(material.triplanarSharpness, triplanarSharpness) == 0
                && Objects.equals(shadingModel, material.shadingModel)
                && Objects.equals(materialFormat, material.materialFormat)
                && Arrays.equals(textures, material.textures)
                && constants.equals(material.constants)
                && properties.equals(material.properties);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(shadingModel, materialFormat, constants, properties, triplanarTile,
                triplanarSharpness);
        return 31 * result + Arrays.hashCode(textures);
    }

    @Override
    public String toString() {
        return "Material{shadingModel=" + (shadingModel == null ? null : shadingModel.id())
                + ", format=" + materialFormat
                + ", textures=" + Arrays.toString(textures)
                + ", constants=" + constants
                + ", properties=" + properties + '}';
    }

    private static void checkConstantType(SurfaceInput<?> input, Object value) {
        Class<?> expected = constantClass(input.type());
        if (value != null && !expected.isInstance(value)) {
            throw new IllegalArgumentException(String.format("%s expects a %s constant but got %s", input.name(),
                    expected.getSimpleName(), value.getClass().getSimpleName()));
        }
    }

    private static Class<?> constantClass(GlslType type) {
        switch (type) {
            case FLOAT: return Float.class;
            case VEC2: return Vector2f.class;
            case VEC3: return Vector3f.class;
            case VEC4: return Vector4f.class;
            default: throw new IllegalArgumentException("Unsupported constant type " + type);
        }
    }

    /**
     * Builds a material and derives its {@link MaterialFormat} from what is provided.
     * <pre>
     * Material rock = Material.builder(ShadingModels.PBR)
     *         .texture(SurfaceInputs.BASE_COLOR, rockAlbedo)
     *         .texture(SurfaceInputs.NORMAL, rockNormal)
     *         .constant(SurfaceInputs.ROUGHNESS, 0.85F)
     *         .triplanar(0.25F, 4F)
     *         .build();
     * </pre>
     * */
    public static final class Builder {

        private final ShadingModel shadingModel;

        private final MaterialFormat.Builder format = MaterialFormat.builder();

        private final Map<String, Texture> slotTextures = new LinkedHashMap<>();

        private final Map<SurfaceInput<?>, Object> constants = new LinkedHashMap<>();

        private final Map<String, Object> properties = new LinkedHashMap<>();

        private float triplanarTile = DEFAULT_TRIPLANAR_TILE;

        private float triplanarSharpness = DEFAULT_TRIPLANAR_SHARPNESS;

        private Builder(ShadingModel shadingModel) {
            this.shadingModel = Objects.requireNonNull(shadingModel);
        }

        /**
         * Reads the input from the given texture, in a slot named after the input. Create color textures (base
         * color, emissive) with {@link Texture#srgb} for shading models that light in linear space; the generated
         * shader adapts to whichever storage the texture has.
         * */
        public Builder texture(SurfaceInput<?> input, Texture texture) {
            return texture(input, texture, input.type().defaultSwizzle());
        }

        /**
         * Reads the input from the given channels of the texture, in a slot named after the input.
         * */
        public Builder texture(SurfaceInput<?> input, Texture texture, String swizzle) {
            texture(input.name(), texture);
            format.texture(input, input.name(), swizzle);
            return this;
        }

        /**
         * Declares a texture slot without assigning inputs, e.g. for a packed texture read with
         * {@link #channel(SurfaceInput, String, String)}.
         * */
        public Builder texture(String slot, Texture texture) {
            format.slot(slot, texture.isSrgb());
            slotTextures.put(slot, Objects.requireNonNull(texture));
            return this;
        }

        /**
         * Reads the input from channels of a previously declared texture slot.
         * */
        public Builder channel(SurfaceInput<?> input, String slot, String swizzle) {
            if (!slotTextures.containsKey(slot)) {
                throw new IllegalArgumentException("Declare the texture slot " + slot + " first");
            }
            format.texture(input, slot, swizzle);
            return this;
        }

        public <T> Builder constant(SurfaceInput<T> input, T value) {
            checkConstantType(input, Objects.requireNonNull(value));
            format.constant(input);
            constants.put(input, value);
            return this;
        }

        public Builder vertexAttribute(SurfaceInput<?> input, VertexElement element, String swizzle) {
            format.vertexAttribute(input, element, swizzle);
            return this;
        }

        public Builder literal(SurfaceInput<?> input, String glsl) {
            format.literal(input, glsl);
            return this;
        }

        /**
         * Projects textures in world space instead of using texture coordinates.
         *
         * @param tile Texture repeats per world unit.
         * @param sharpness How sharply the three projections blend; higher is sharper.
         * */
        public Builder triplanar(float tile, float sharpness) {
            format.mapping(TextureMapping.TRIPLANAR);
            this.triplanarTile = tile;
            this.triplanarSharpness = sharpness;
            return this;
        }

        public Builder property(String name, Object value) {
            properties.put(name, value);
            return this;
        }

        public Material build() {
            MaterialFormat materialFormat = format.build();
            Material material = new Material(shadingModel, materialFormat);

            for (TextureSlot slot : materialFormat.getSlots()) {
                material.setTexture(slot.unit(), slotTextures.get(slot.name()));
            }
            material.constants.putAll(constants);
            material.properties.putAll(properties);
            material.triplanarTile = triplanarTile;
            material.triplanarSharpness = triplanarSharpness;
            return material;
        }
    }
}
