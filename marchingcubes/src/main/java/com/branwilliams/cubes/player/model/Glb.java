package com.branwilliams.cubes.player.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * A binary glTF 2.0 file (.glb): its JSON, and its binary chunk read through accessors.
 * <br/><br/>
 * Only what self-contained models need is supported: one buffer in the binary chunk, and accessors without sparse
 * storage.
 */
public final class Glb {

    private static final int MAGIC = 0x46546C67; // "glTF"

    private static final int CHUNK_JSON = 0x4E4F534A;

    private static final int CHUNK_BIN = 0x004E4942;

    private final JsonObject json;

    private final ByteBuffer bin;

    private Glb(JsonObject json, ByteBuffer bin) {
        this.json = json;
        this.bin = bin;
    }

    public static Glb read(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 20 || data.getInt(0) != MAGIC) {
            throw new IOException("Not a binary glTF file");
        }
        if (data.getInt(4) != 2) {
            throw new IOException("Unsupported glTF version " + data.getInt(4));
        }
        JsonObject json = null;
        ByteBuffer bin = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN);
        int offset = 12;
        int length = Math.min(bytes.length, data.getInt(8));
        while (offset + 8 <= length) {
            int chunkLength = data.getInt(offset);
            int chunkType = data.getInt(offset + 4);
            int start = offset + 8;
            if (start + chunkLength > length) {
                throw new IOException("Truncated glTF chunk");
            }
            if (chunkType == CHUNK_JSON) {
                json = JsonParser.parseString(new String(bytes, start, chunkLength, StandardCharsets.UTF_8))
                        .getAsJsonObject();
            } else if (chunkType == CHUNK_BIN) {
                bin = ByteBuffer.wrap(bytes, start, chunkLength).slice().order(ByteOrder.LITTLE_ENDIAN);
            }
            offset = start + chunkLength;
        }
        if (json == null) {
            throw new IOException("The glTF file has no JSON chunk");
        }
        return new Glb(json, bin);
    }

    public JsonObject json() {
        return json;
    }

    /**
     * @return The named top-level array, or an empty one.
     * */
    public JsonArray array(String name) {
        return json.has(name) ? json.getAsJsonArray(name) : new JsonArray();
    }

    public JsonObject get(String array, int index) {
        return array(array).get(index).getAsJsonObject();
    }

    public int count(int accessor) {
        return get("accessors", accessor).get("count").getAsInt();
    }

    public int componentCount(int accessor) {
        return switch (get("accessors", accessor).get("type").getAsString()) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4", "MAT2" -> 4;
            case "MAT3" -> 9;
            case "MAT4" -> 16;
            default -> throw new IllegalArgumentException("Unknown accessor type");
        };
    }

    /**
     * @return The accessor's elements as floats, components in order. Normalized integers become 0 to 1 (or -1 to
     * 1).
     * */
    public float[] floats(int accessor) throws IOException {
        JsonObject a = get("accessors", accessor);
        int components = componentCount(accessor);
        int count = a.get("count").getAsInt();
        int type = a.get("componentType").getAsInt();
        boolean normalized = a.has("normalized") && a.get("normalized").getAsBoolean();
        float[] out = new float[count * components];
        Reader reader = reader(a, components, type);
        if (reader == null) {
            return out;
        }
        for (int e = 0; e < count; e++) {
            for (int c = 0; c < components; c++) {
                int at = reader.at(e, c);
                out[e * components + c] = switch (type) {
                    case 5126 -> bin.getFloat(at);
                    case 5121 -> normalized ? (bin.get(at) & 0xFF) / 255F : bin.get(at) & 0xFF;
                    case 5123 -> normalized ? (bin.getShort(at) & 0xFFFF) / 65535F : bin.getShort(at) & 0xFFFF;
                    case 5120 -> normalized ? Math.max(bin.get(at) / 127F, -1F) : bin.get(at);
                    case 5122 -> normalized ? Math.max(bin.getShort(at) / 32767F, -1F) : bin.getShort(at);
                    case 5125 -> (float) Integer.toUnsignedLong(bin.getInt(at));
                    default -> throw new IOException("Unknown component type " + type);
                };
            }
        }
        return out;
    }

    /**
     * @return The accessor's elements as integers (indices, joint numbers).
     * */
    public int[] ints(int accessor) throws IOException {
        JsonObject a = get("accessors", accessor);
        int components = componentCount(accessor);
        int count = a.get("count").getAsInt();
        int type = a.get("componentType").getAsInt();
        int[] out = new int[count * components];
        Reader reader = reader(a, components, type);
        if (reader == null) {
            return out;
        }
        for (int e = 0; e < count; e++) {
            for (int c = 0; c < components; c++) {
                int at = reader.at(e, c);
                out[e * components + c] = switch (type) {
                    case 5121 -> bin.get(at) & 0xFF;
                    case 5123 -> bin.getShort(at) & 0xFFFF;
                    case 5125 -> bin.getInt(at);
                    case 5120 -> bin.get(at);
                    case 5122 -> bin.getShort(at);
                    default -> throw new IOException("Accessor " + accessor + " is not made of integers");
                };
            }
        }
        return out;
    }

    /** Where an element's component is in the binary chunk. */
    @FunctionalInterface
    private interface Reader {
        int at(int element, int component);
    }

    /**
     * @return A reader for the accessor, or null if it has no buffer view (all zeros).
     * */
    private Reader reader(JsonObject accessor, int components, int type) throws IOException {
        if (accessor.has("sparse")) {
            throw new IOException("Sparse accessors are not supported");
        }
        if (!accessor.has("bufferView")) {
            return null;
        }
        JsonObject view = get("bufferViews", accessor.get("bufferView").getAsInt());
        if (view.has("buffer") && view.get("buffer").getAsInt() != 0) {
            throw new IOException("Only the binary chunk's buffer is supported");
        }
        int size = switch (type) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> throw new IOException("Unknown component type " + type);
        };
        int base = intOr(view, "byteOffset", 0) + intOr(accessor, "byteOffset", 0);
        int stride = intOr(view, "byteStride", size * components);
        return (element, component) -> base + element * stride + component * size;
    }

    /**
     * @return The bytes of a buffer view, e.g. an embedded image.
     * */
    public byte[] bufferView(int index) throws IOException {
        JsonObject view = get("bufferViews", index);
        if (view.has("buffer") && view.get("buffer").getAsInt() != 0) {
            throw new IOException("Only the binary chunk's buffer is supported");
        }
        int offset = intOr(view, "byteOffset", 0);
        int length = view.get("byteLength").getAsInt();
        if (offset + length > bin.capacity()) {
            throw new IOException("Buffer view " + index + " runs past the binary chunk");
        }
        byte[] bytes = new byte[length];
        bin.get(offset, bytes);
        return bytes;
    }

    public static int intOr(JsonObject object, String name, int defaultValue) {
        JsonElement element = object.get(name);
        return element == null ? defaultValue : element.getAsInt();
    }

    public static float floatOr(JsonObject object, String name, float defaultValue) {
        JsonElement element = object.get(name);
        return element == null ? defaultValue : element.getAsFloat();
    }

    /**
     * @return The array of numbers as floats, or the default if absent.
     * */
    public static float[] floatsOr(JsonObject object, String name, float... defaultValue) {
        JsonElement element = object.get(name);
        if (element == null) {
            return defaultValue;
        }
        JsonArray array = element.getAsJsonArray();
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }
}
