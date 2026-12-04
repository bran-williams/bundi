package com.branwilliams.bundi.engine.material;

import com.branwilliams.bundi.engine.shader.GlslType;
import com.branwilliams.bundi.engine.shader.dynamic.VertexElement;

import java.util.*;

/**
 * The shape of a material: which {@link SurfaceInput}s it provides, where each one comes from, which texture slots it
 * has and how textures are mapped. It never holds values, so materials that differ only in their textures and
 * constants share a format and a compiled shader.
 * <br/><br/>
 * Formats are immutable and compared structurally. Build one with {@link #builder()}, or let
 * {@link Material#builder} derive it.
 */
public final class MaterialFormat {

    /** A format with no inputs. Every surface field takes its default. */
    public static final MaterialFormat EMPTY = builder().build();

    private final Map<SurfaceInput<?>, InputSource> sources;

    private final List<TextureSlot> slots;

    private final TextureMapping mapping;

    private MaterialFormat(Map<SurfaceInput<?>, InputSource> sources, List<TextureSlot> slots,
                           TextureMapping mapping) {
        this.sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
        this.slots = Collections.unmodifiableList(new ArrayList<>(slots));
        this.mapping = mapping;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return A builder initialized with this format, for deriving a modified format.
     * */
    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.sources.putAll(sources);
        builder.slots.addAll(slots);
        builder.mapping = mapping;
        return builder;
    }

    /**
     * @return Each provided input mapped to its source, in declaration order.
     * */
    public Map<SurfaceInput<?>, InputSource> getSources() {
        return sources;
    }

    public InputSource getSource(SurfaceInput<?> input) {
        return sources.get(input);
    }

    public boolean hasInput(SurfaceInput<?> input) {
        return sources.containsKey(input);
    }

    public List<TextureSlot> getSlots() {
        return slots;
    }

    public TextureSlot getSlot(String name) {
        for (TextureSlot slot : slots) {
            if (slot.name().equals(name)) {
                return slot;
            }
        }
        return null;
    }

    public boolean hasTextures() {
        return !slots.isEmpty();
    }

    public TextureMapping getMapping() {
        return mapping;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MaterialFormat)) return false;
        MaterialFormat that = (MaterialFormat) o;
        return sources.equals(that.sources) && slots.equals(that.slots) && mapping == that.mapping;
    }

    @Override
    public int hashCode() {
        return Objects.hash(sources, slots, mapping);
    }

    @Override
    public String toString() {
        return "MaterialFormat{sources=" + sources + ", slots=" + slots + ", mapping=" + mapping + '}';
    }

    public static final class Builder {

        private final Map<SurfaceInput<?>, InputSource> sources = new LinkedHashMap<>();

        private final List<TextureSlot> slots = new ArrayList<>();

        private TextureMapping mapping = TextureMapping.UV;

        private Builder() {}

        /**
         * Declares a texture slot holding a texture with linear (non-sRGB) storage, assigned to the next free
         * texture unit. Declaring an existing slot is a no-op.
         * */
        public Builder slot(String name) {
            if (findSlot(name) == null) {
                return slot(name, false);
            }
            return this;
        }

        /**
         * Declares a texture slot, assigned to the next free texture unit.
         *
         * @param srgb True if the slot's texture is stored as sRGB.
         * */
        public Builder slot(String name, boolean srgb) {
            TextureSlot existing = findSlot(name);
            if (existing == null) {
                slots.add(new TextureSlot(name, slots.size(), srgb));
            } else if (existing.srgb() != srgb) {
                throw new IllegalArgumentException("Texture slot " + name + " is declared both as sRGB and linear");
            }
            return this;
        }

        /**
         * Reads the input from its own texture slot, named after the input, using the default channels for its type.
         * The texture is expected to have linear (non-sRGB) storage.
         * */
        public Builder texture(SurfaceInput<?> input) {
            return texture(input, input.name(), input.type().defaultSwizzle());
        }

        /**
         * Reads the input from its own texture slot, named after the input, using the default channels for its type.
         *
         * @param srgb True if the slot's texture is stored as sRGB.
         * */
        public Builder texture(SurfaceInput<?> input, boolean srgb) {
            slot(input.name(), srgb);
            return texture(input, input.name(), input.type().defaultSwizzle());
        }

        /**
         * Reads the input from channels of the given slot, declaring the slot if needed.
         * */
        public Builder texture(SurfaceInput<?> input, String slot, String swizzle) {
            checkSwizzle(input, swizzle);
            slot(slot);
            return put(input, new InputSource.TextureChannel(slot, swizzle));
        }

        /**
         * Reads the input from a material uniform.
         * */
        public Builder constant(SurfaceInput<?> input) {
            if (input.equals(SurfaceInputs.NORMAL)) {
                throw new IllegalArgumentException("A normal map must come from a texture");
            }
            return put(input, new InputSource.Constant());
        }

        /**
         * Reads the input from a vertex attribute.
         * */
        public Builder vertexAttribute(SurfaceInput<?> input, VertexElement element, String swizzle) {
            checkSwizzle(input, swizzle);
            return put(input, new InputSource.VertexAttribute(element, swizzle));
        }

        /**
         * Uses a fixed GLSL expression for the input.
         * */
        public Builder literal(SurfaceInput<?> input, String glsl) {
            return put(input, new InputSource.Literal(glsl));
        }

        public Builder mapping(TextureMapping mapping) {
            this.mapping = Objects.requireNonNull(mapping);
            return this;
        }

        public MaterialFormat build() {
            return new MaterialFormat(sources, slots, mapping);
        }

        private Builder put(SurfaceInput<?> input, InputSource source) {
            sources.put(Objects.requireNonNull(input), source);
            return this;
        }

        private TextureSlot findSlot(String name) {
            for (TextureSlot slot : slots) {
                if (slot.name().equals(name)) {
                    return slot;
                }
            }
            return null;
        }

        private static void checkSwizzle(SurfaceInput<?> input, String swizzle) {
            int expected = input.type().components();
            // A vec4 may be read from three channels; the fourth becomes 1.0.
            boolean ok = swizzle.length() == expected || (input.type() == GlslType.VEC4 && swizzle.length() == 3);
            if (!ok) {
                throw new IllegalArgumentException(String.format("Swizzle '%s' does not fit %s (%s)", swizzle,
                        input.name(), input.type().glsl()));
            }
        }
    }
}
