package com.branwilliams.bundi.engine.material;

import java.util.regex.Pattern;

/**
 * A named texture of a material, bound to a fixed texture unit.
 *
 * @param name The slot name; the shader samples it through the uniform {@code material_<name>}.
 * @param unit The texture unit the slot is bound to.
 * @param srgb True if the slot's texture is stored as sRGB (see
 *             {@link com.branwilliams.bundi.engine.texture.Texture#srgb}), so sampling already returns linear color.
 *             The generated shader converts colors based on this.
 */
public record TextureSlot(String name, int unit, boolean srgb) {

    private static final Pattern NAME_PATTERN = Pattern.compile("[a-zA-Z][a-zA-Z0-9]*");

    public TextureSlot {
        if (!NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("Texture slot names must be alphanumeric identifiers: " + name);
        }
        if (unit < 0) {
            throw new IllegalArgumentException("Texture unit must not be negative: " + unit);
        }
    }

    /**
     * @return The name of the sampler uniform for this slot.
     * */
    public String uniformName() {
        return "material_" + name;
    }
}
