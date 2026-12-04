package com.branwilliams.cubes.terrain;

import java.util.ArrayList;
import java.util.List;

/**
 * Assigns materials in layers by depth below open air, measured in grid points straight up: e.g. three points of
 * grass at the surface, then rock. Because depth follows the actual surface, layers wrap over hills and cave floors.
 * Empty points get the top layer's material, so filling empty space starts with the surface material.
 * <br/><br/>
 * Optionally, surfaces steeper than a limit get a steep material instead of the layers (e.g. rock cliffs). The
 * steepness comes from the density gradient, which changes smoothly, so the boundary is a clean contour.
 */
public class LayeredMaterialRule implements MaterialRule {

    private record Layer(int material, int maxDepth) {}

    private final List<Layer> layers = new ArrayList<>();

    private int bottomMaterial = -1;

    private int steepMaterial = -1;

    private float minUpness;

    /**
     * Adds the next layer down, used for points up to maxDepth points below open air.
     * */
    public LayeredMaterialRule layer(int material, int maxDepth) {
        if (maxDepth < 1 || (!layers.isEmpty() && maxDepth <= layers.get(layers.size() - 1).maxDepth())) {
            throw new IllegalArgumentException("Layers must be added from the surface down with growing depths");
        }
        layers.add(new Layer(material, maxDepth));
        return this;
    }

    /**
     * Sets the material below the last layer.
     * */
    public LayeredMaterialRule bottom(int material) {
        this.bottomMaterial = material;
        return this;
    }

    /**
     * Gives solid points under surfaces facing up less than minUpness (the up component of the surface normal) this
     * material instead of their layer. E.g. 0.55 turns slopes steeper than about 57 degrees to the material.
     * */
    public LayeredMaterialRule steep(int material, float minUpness) {
        this.steepMaterial = material;
        this.minUpness = minUpness;
        return this;
    }

    @Override
    public int material(float x, float y, float z, float density, int depth, float upness) {
        if (layers.isEmpty()) {
            throw new IllegalStateException("A layered material rule needs at least one layer");
        }
        if (depth > 0 && steepMaterial >= 0 && upness < minUpness) {
            return steepMaterial;
        }
        for (Layer layer : layers) {
            if (depth <= layer.maxDepth()) {
                return layer.material();
            }
        }
        return bottomMaterial >= 0 ? bottomMaterial : layers.get(layers.size() - 1).material();
    }

    @Override
    public int maxDepth() {
        return layers.isEmpty() ? 0 : layers.get(layers.size() - 1).maxDepth();
    }
}
