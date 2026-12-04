package com.branwilliams.cubes.save;

import com.branwilliams.bundi.engine.util.noise.OpenSimplexNoise;
import com.branwilliams.cubes.builder.evaluators.HeightBiasIsoEvaluator;
import com.branwilliams.cubes.builder.evaluators.IsoEvaluator;
import com.branwilliams.cubes.builder.evaluators.NoiseIsoEvaluator;
import com.branwilliams.cubes.terrain.LayeredMaterialRule;
import com.branwilliams.cubes.terrain.MaterialRule;
import com.branwilliams.cubes.terrain.NoiseTerrainGenerator;
import com.branwilliams.cubes.terrain.TerrainGenerator;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Everything (besides the seed) needed to generate a world's terrain: a generator type, its version, and its
 * parameters as key/value pairs. Saved in {@code world.dat}, so a world always reproduces its own generator, whatever
 * the code's defaults are now. A new generator type can add parameters without a format change.
 *
 * @param version Raise it when the same parameters would generate different terrain. Each saved column records the
 *                version it was generated with.
 */
public record GeneratorSettings(String type, int version, Map<String, Object> parameters) {

    public static final String NOISE = "noise";

    private static final int TYPE_INT = 0;

    private static final int TYPE_FLOAT = 1;

    private static final int TYPE_LONG = 2;

    private static final int TYPE_STRING = 3;

    public GeneratorSettings {
        parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    /**
     * @return The noise generator with today's defaults: rolling ground around y = 48, grass on top, rock below and
     * on steep slopes.
     * */
    public static GeneratorSettings defaults() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("noiseScale", 0.05F);
        parameters.put("groundHeight", 48F);
        parameters.put("groundFalloff", 20F);
        parameters.put("grassDepth", 3);
        parameters.put("grassMinUpness", 0.55F);
        parameters.put("grassMaterial", "grass");
        parameters.put("rockMaterial", "rock");
        parameters.put("seaLevel", 40);
        return new GeneratorSettings(NOISE, 1, parameters);
    }

    /**
     * @return A copy with one parameter changed.
     * */
    public GeneratorSettings with(String key, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(parameters);
        changed.put(key, value);
        return new GeneratorSettings(type, version, changed);
    }

    /**
     * @return True if the settings have the parameter (older worlds may not).
     * */
    public boolean has(String key) {
        return parameters.containsKey(key);
    }

    public float getFloat(String key) {
        return ((Number) require(key)).floatValue();
    }

    public int getInt(String key) {
        return ((Number) require(key)).intValue();
    }

    public String getString(String key) {
        return (String) require(key);
    }

    private Object require(String key) {
        Object value = parameters.get(key);
        if (value == null) {
            throw new IllegalStateException("Generator " + type + " needs the parameter " + key);
        }
        return value;
    }

    /**
     * Builds the generator.
     *
     * @param registry Materials are named in the parameters and looked up here.
     * */
    public TerrainGenerator create(long seed, TerrainMaterialRegistry registry, float isoLevel) {
        if (!NOISE.equals(type)) {
            throw new IllegalStateException("Unknown generator type " + type);
        }
        IsoEvaluator evaluator = new NoiseIsoEvaluator(new OpenSimplexNoise(seed), getFloat("noiseScale"))
                .andThen(new HeightBiasIsoEvaluator(getFloat("groundHeight"), getFloat("groundFalloff")));
        int grass = registry.get(getString("grassMaterial")).getId();
        int rock = registry.get(getString("rockMaterial")).getId();
        MaterialRule materials = new LayeredMaterialRule().layer(grass, getInt("grassDepth")).bottom(rock)
                .steep(rock, getFloat("grassMinUpness"));
        return new NoiseTerrainGenerator(evaluator, isoLevel, materials);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeUTF(type);
        out.writeShort(version);
        out.writeShort(parameters.size());
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            out.writeUTF(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof Integer i) {
                out.writeByte(TYPE_INT);
                out.writeInt(i);
            } else if (value instanceof Float f) {
                out.writeByte(TYPE_FLOAT);
                out.writeFloat(f);
            } else if (value instanceof Long l) {
                out.writeByte(TYPE_LONG);
                out.writeLong(l);
            } else if (value instanceof String s) {
                out.writeByte(TYPE_STRING);
                out.writeUTF(s);
            } else {
                throw new IOException("Unsupported generator parameter " + entry.getKey() + ": " + value);
            }
        }
    }

    static GeneratorSettings read(DataInputStream in) throws IOException {
        String type = in.readUTF();
        int version = in.readUnsignedShort();
        int count = in.readUnsignedShort();
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            String key = in.readUTF();
            int valueType = in.readUnsignedByte();
            Object value = switch (valueType) {
                case TYPE_INT -> in.readInt();
                case TYPE_FLOAT -> in.readFloat();
                case TYPE_LONG -> in.readLong();
                case TYPE_STRING -> in.readUTF();
                default -> throw new SaveFormatException("Unknown parameter type " + valueType + " for " + key);
            };
            parameters.put(key, value);
        }
        return new GeneratorSettings(type, version, parameters);
    }
}
