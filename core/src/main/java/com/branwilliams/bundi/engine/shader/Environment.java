package com.branwilliams.bundi.engine.shader;

import org.joml.Vector3f;

/**
 * The lights, ambient light and fog surrounding a scene.
 */
public class Environment {

    private Fog fog;

    private PointLight[] pointLights;

    private DirectionalLight[] directionalLights;

    private SpotLight[] spotLights;

    /** Nullable: when unset, the ambient colors of the directional lights are used. */
    private Vector3f ambient;

    /**
     * @return The ambient light applied once per surface. When none was set, this is the sum of the directional
     * lights' deprecated ambient colors, so environments written for per-light ambient keep their brightness.
     * */
    @SuppressWarnings("deprecation")
    public Vector3f getAmbient() {
        if (ambient != null) {
            return ambient;
        }
        Vector3f sum = new Vector3f();
        if (hasDirectionalLights()) {
            for (DirectionalLight light : directionalLights) {
                if (light != null && light.getAmbient() != null) {
                    sum.add(light.getAmbient());
                }
            }
        }
        return sum;
    }

    public void setAmbient(Vector3f ambient) {
        this.ambient = ambient;
    }

    public Environment(Fog fog, PointLight[] pointLights, DirectionalLight[] directionalLights, SpotLight[] spotLights) {
        this.fog = fog;
        this.pointLights = pointLights;
        this.directionalLights = directionalLights;
        this.spotLights = spotLights;
    }

    public boolean hasFog() {
        return fog != null;
    }

    public boolean hasPointLights() {
        return pointLights != null && pointLights.length > 0;
    }

    public boolean hasDirectionalLights() {
        return directionalLights != null && directionalLights.length > 0;
    }

    public boolean hasSpotLights() {
        return spotLights != null && spotLights.length > 0;
    }

    public boolean hasLights() {
        return hasPointLights() || hasDirectionalLights() || hasSpotLights();
    }

    public Fog getFog() {
        return fog;
    }

    public void setFog(Fog fog) {
        this.fog = fog;
    }

    public int getPointLightCount() {
        return hasPointLights() ? pointLights.length : 0;
    }

    public PointLight[] getPointLights() {
        return pointLights;
    }

    public void setPointLights(PointLight[] pointLights) {
        this.pointLights = pointLights;
    }

    public int getDirectionalLightCount() {
        return hasDirectionalLights() ? directionalLights.length : 0;
    }

    public DirectionalLight[] getDirectionalLights() {
        return directionalLights;
    }

    public void setDirectionalLights(DirectionalLight[] directionalLights) {
        this.directionalLights = directionalLights;
    }

    public int getSpotLightCount() {
        return hasSpotLights() ? spotLights.length : 0;
    }

    public SpotLight[] getSpotLights() {
        return spotLights;
    }

    public void setSpotLights(SpotLight[] spotLights) {
        this.spotLights = spotLights;
    }

}
