package com.branwilliams.bundi.voxel.voxels.model;

import com.branwilliams.bundi.voxel.util.LightUtils;
import com.branwilliams.bundi.voxel.voxels.VoxelFace;
import com.google.gson.*;

import java.awt.*;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

import static com.branwilliams.bundi.voxel.VoxelConstants.*;

public class VoxelPropertiesDeserializer implements JsonDeserializer<VoxelProperties> {

    private static final String ALL_FACES_KEY = "all";

    private static final String OPAQUE_KEY = "opaque";

    private static final String LIGHT_KEY = "light";

    private static final String RENDER_MODE_KEY = "renderMode";

    private static final String COLLIDEABLE_KEY = "collideable";

    @Override
    public VoxelProperties deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        JsonObject jsonObject = json.getAsJsonObject();

        Map<VoxelFace, VoxelFaceTexture> faces = readFaces(jsonObject.getAsJsonObject("faces"), context);

        boolean opaque = readOpaque(jsonObject);

        int light = readLight(jsonObject);

        int renderMode = readRenderMode(jsonObject);

        boolean collideable = readCollideable(jsonObject);

        return new VoxelProperties(faces, opaque, light, renderMode, collideable);
    }

    private Map<VoxelFace, VoxelFaceTexture> readFaces(JsonObject jsonObject, JsonDeserializationContext context) {
        if (jsonObject == null) {
            return new HashMap<>();
        }

        Map<VoxelFace, VoxelFaceTexture> faces = new HashMap<>();

        if (jsonObject.has(ALL_FACES_KEY)) {
            VoxelFaceTexture texture = context.deserialize(jsonObject.get(ALL_FACES_KEY), VoxelFaceTexture.class);

            for (VoxelFace face : VoxelFace.values()) {
                faces.put(face, texture);
            }

        } else {
            for (String key : jsonObject.keySet()) {
                VoxelFace face = VoxelFace.fromName(key);

                if (face != null) {
                    VoxelFaceTexture texture = context.deserialize(jsonObject.get(key), VoxelFaceTexture.class);
                    faces.put(face, texture);
                }
            }
        }

        return faces;
    }

    private boolean readOpaque(JsonObject jsonObject) {
        if (jsonObject.has(OPAQUE_KEY)) {
            return jsonObject.get(OPAQUE_KEY).getAsBoolean();
        }
        return true;
    }

    private int readLight(JsonObject jsonObject) {
        int light = ZERO_LIGHT;
        if (jsonObject.has(LIGHT_KEY)) {
            try {
                Color color = Color.decode(jsonObject.get(LIGHT_KEY).getAsString());
                int red = Math.max(0, Math.min(MAX_LIGHT_RED, color.getRed()));
                int green = Math.max(0, Math.min(MAX_LIGHT_GREEN, color.getGreen()));
                int blue = Math.max(0, Math.min(MAX_LIGHT_BLUE, color.getBlue()));
                light = LightUtils.pack(red, green, blue);
            } catch (NumberFormatException ignored) {
            }
        }
        return light;
    }

    private int readRenderMode(JsonObject jsonObject) {
        if (jsonObject.has(RENDER_MODE_KEY)) {
            return jsonObject.get(RENDER_MODE_KEY).getAsInt();
        }
        return RENDER_MODE_CUBE;
    }

    private boolean readCollideable(JsonObject jsonObject) {
        if (jsonObject.has(COLLIDEABLE_KEY)) {
            return jsonObject.get(COLLIDEABLE_KEY).getAsBoolean();
        }
        return true;
    }

}
