package com.branwilliams.bundi.engine.shader;

import com.branwilliams.bundi.engine.util.GsonUtils;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Environments are loaded from json by several scenes; lights use color and intensity, ambient light belongs to the
 * environment, and json written for the deprecated per-light colors still loads.
 */
public class EnvironmentJsonTest {

    @Test
    public void testColorIntensityAndAmbient() {
        String json = "{"
                + "\"pointLights\": [{\"position\": {\"x\": 1, \"y\": 2, \"z\": 3},"
                + "  \"color\": {\"r\": 1.0, \"g\": 0.5, \"b\": 0.0}, \"intensity\": 3.0,"
                + "  \"attenuation\": {\"constant\": 1.0, \"linear\": 0.09, \"quadratic\": 0.032}}],"
                + "\"directionalLights\": [{\"direction\": {\"x\": 0, \"y\": -1, \"z\": 0},"
                + "  \"color\": {\"r\": 1.0, \"g\": 1.0, \"b\": 1.0}}],"
                + "\"ambient\": {\"r\": 0.1, \"g\": 0.2, \"b\": 0.3}"
                + "}";
        Environment environment = GsonUtils.defaultGson().fromJson(json, Environment.class);

        PointLight point = environment.getPointLights()[0];
        assertEquals(new Vector3f(1F, 0.5F, 0F), point.getColor());
        assertEquals(3F, point.getIntensity());
        assertEquals(new Vector3f(3F, 1.5F, 0F), point.getRadiance(new Vector3f()));

        DirectionalLight directional = environment.getDirectionalLights()[0];
        assertEquals(1F, directional.getIntensity(), "a missing intensity defaults to 1");

        assertEquals(new Vector3f(0.1F, 0.2F, 0.3F), environment.getAmbient());
    }

    @Test
    public void testDeprecatedPerLightColorsStillLoad() {
        String json = "{\"directionalLights\": [{\"direction\": {\"x\": 0, \"y\": -1, \"z\": 0},"
                + "  \"ambient\": {\"r\": 0.25, \"g\": 0.25, \"b\": 0.25},"
                + "  \"diffuse\": {\"r\": 0.6, \"g\": 0.6, \"b\": 0.6}}]}";
        Environment environment = GsonUtils.defaultGson().fromJson(json, Environment.class);

        assertEquals(new Vector3f(0.6F), environment.getDirectionalLights()[0].getColor());
        assertEquals(new Vector3f(0.25F), environment.getAmbient());
    }
}
