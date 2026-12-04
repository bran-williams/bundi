package com.branwilliams.cubes.player;

import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.cubes.player.model.AnimationClip;
import com.branwilliams.cubes.player.model.Glb;
import com.branwilliams.cubes.player.model.Pose;
import com.branwilliams.cubes.player.model.Skeleton;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A skinned model for the player's avatar, read from a binary glTF (.glb) and kept on the CPU, so it can be checked
 * without a GL context; {@link PlayerAvatar} draws it.
 * <br/><br/>
 * Positions, joints and clips are in the file's scene space (the skeleton includes the armature's transform). The
 * {@link #getNormalization() normalization} maps scene space to model space, where the model in its rest pose is
 * scaled to a given height, stands with its lowest point at y = 0 and is centered in x and z. The orientation is kept;
 * for the goose that is up +Y, facing +Z.
 * <br/><br/>
 * Each part is one mesh with one flat-colored PBR material. Parts of double-sided materials get their back faces too,
 * since the terrain is drawn with back-face culling.
 */
public final class AvatarModel {

    /**
     * One mesh of the model and its material.
     *
     * @param positions x, y, z per vertex, in bind pose (scene space).
     * @param normals x, y, z per vertex.
     * @param joints Four joints per vertex.
     * @param weights Four weights per vertex, summing to 1; all 0 for a vertex that only follows the model.
     * @param indices Three per triangle, counter-clockwise from the front.
     * @param baseColor sRGB color and alpha, as {@link com.branwilliams.bundi.engine.material.SurfaceInputs#BASE_COLOR}
     *                  takes it.
     */
    public record Part(String name, float[] positions, float[] normals, int[] joints, float[] weights, int[] indices,
                       Vector4f baseColor, float roughness, float metallic) {

        public int vertexCount() {
            return positions.length / 3;
        }

        public int triangleCount() {
            return indices.length / 3;
        }
    }

    private final List<Part> parts;

    private final Skeleton skeleton;

    private final Map<String, AnimationClip> clips;

    private final Matrix4f normalization;

    private final float scale;

    private final Vector3f size;

    private AvatarModel(List<Part> parts, Skeleton skeleton, Map<String, AnimationClip> clips, float height) {
        this.parts = Collections.unmodifiableList(parts);
        this.skeleton = skeleton;
        this.clips = Collections.unmodifiableMap(clips);

        // Bounds of the rest pose, as drawn.
        Matrix4f[] skin = restSkin(skeleton, new Matrix4f());
        Vector3f min = new Vector3f(Float.POSITIVE_INFINITY), max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (Part part : parts) {
            float[] positions = new float[part.positions().length];
            Skinning.skin(part, skin, new Matrix4f(), positions, null);
            for (int i = 0; i < positions.length; i += 3) {
                min.min(new Vector3f(positions[i], positions[i + 1], positions[i + 2]));
                max.max(new Vector3f(positions[i], positions[i + 1], positions[i + 2]));
            }
        }
        this.scale = height / Math.max(1e-9F, max.y - min.y);
        this.normalization = new Matrix4f().scale(scale)
                .translate(-(min.x + max.x) * 0.5F, -min.y, -(min.z + max.z) * 0.5F);
        this.size = new Vector3f(max).sub(min).mul(scale);
    }

    /**
     * @return The skinning matrices of the rest pose, after {@code after}.
     * */
    private static Matrix4f[] restSkin(Skeleton skeleton, Matrix4f after) {
        Matrix4f[] globals = skeleton.newMatrices();
        skeleton.computeGlobals(skeleton.getRestPose(), globals);
        for (int i = 0; i < globals.length; i++) {
            globals[i] = new Matrix4f(after).mul(globals[i]).mul(skeleton.getInverseBind(i));
        }
        return globals;
    }

    /**
     * Reads a model from the classpath.
     *
     * @param resource E.g. {@link GooseRig#MODEL}.
     * @param height The height to scale the model to, in world units.
     * */
    public static AvatarModel loadResource(String resource, float height) throws IOException {
        byte[] bytes;
        try (InputStream in = IOUtils.getResourceAsInputStream(resource)) {
            if (in == null) {
                throw new IOException("No model resource " + resource);
            }
            bytes = in.readAllBytes();
        }
        try {
            return read(Glb.read(bytes), height);
        } catch (RuntimeException e) {
            throw new IOException("Unable to read the model " + resource, e);
        }
    }

    static AvatarModel read(Glb glb, float height) throws IOException {
        JsonArray nodes = glb.array("nodes");
        int[] nodeParents = new int[nodes.size()];
        java.util.Arrays.fill(nodeParents, -1);
        for (int i = 0; i < nodes.size(); i++) {
            for (JsonElement child : arrayOr(nodes.get(i).getAsJsonObject(), "children")) {
                nodeParents[child.getAsInt()] = i;
            }
        }
        Matrix4f[] worlds = new Matrix4f[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            worlds[i] = nodeWorld(glb, nodeParents, worlds, i);
        }

        // The skin used by the meshes; one per model.
        int skinIndex = -1;
        for (int i = 0; i < nodes.size(); i++) {
            JsonObject node = nodes.get(i).getAsJsonObject();
            if (node.has("mesh") && node.has("skin")) {
                int skin = node.get("skin").getAsInt();
                if (skinIndex >= 0 && skin != skinIndex) {
                    throw new IOException("Only one skin per model is supported");
                }
                skinIndex = skin;
            }
        }
        Skeleton skeleton = skinIndex >= 0 ? readSkeleton(glb, nodeParents, worlds, skinIndex) : emptySkeleton();
        Map<Integer, Integer> jointOfNode = new HashMap<>();
        if (skinIndex >= 0) {
            JsonArray joints = glb.get("skins", skinIndex).getAsJsonArray("joints");
            for (int j = 0; j < joints.size(); j++) {
                jointOfNode.put(joints.get(j).getAsInt(), j);
            }
        }

        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            JsonObject node = nodes.get(i).getAsJsonObject();
            if (!node.has("mesh")) {
                continue;
            }
            // A skinned mesh is placed by its joints; its node's own transform is ignored (as glTF specifies).
            Matrix4f bake = node.has("skin") ? null : worlds[i];
            JsonObject mesh = glb.get("meshes", node.get("mesh").getAsInt());
            JsonArray primitives = mesh.getAsJsonArray("primitives");
            for (int p = 0; p < primitives.size(); p++) {
                Part part = readPart(glb, mesh, primitives.get(p).getAsJsonObject(), bake);
                if (part != null) {
                    parts.add(part);
                }
            }
        }
        if (parts.isEmpty()) {
            throw new IOException("The model has no triangles");
        }

        Map<String, AnimationClip> clips = new LinkedHashMap<>();
        JsonArray animations = glb.array("animations");
        for (int a = 0; a < animations.size(); a++) {
            AnimationClip clip = readClip(glb, animations.get(a).getAsJsonObject(), jointOfNode, a);
            if (clip.getTracks().length > 0) {
                clips.put(clip.getName(), clip);
            }
        }
        return new AvatarModel(parts, skeleton, clips, height);
    }

    private static Matrix4f nodeWorld(Glb glb, int[] parents, Matrix4f[] worlds, int node) {
        Matrix4f local = localMatrix(glb.get("nodes", node));
        if (parents[node] < 0) {
            return local;
        }
        Matrix4f parent = worlds[parents[node]] != null ? worlds[parents[node]]
                : nodeWorld(glb, parents, worlds, parents[node]);
        return new Matrix4f(parent).mul(local);
    }

    private static Matrix4f localMatrix(JsonObject node) {
        if (node.has("matrix")) {
            return new Matrix4f().set(floats(node.getAsJsonArray("matrix")));
        }
        Vector3f t = vector(node, "translation", 0F);
        Quaternionf r = rotation(node);
        Vector3f s = vector(node, "scale", 1F);
        return new Matrix4f().translationRotateScale(t, r, s);
    }

    private static Skeleton readSkeleton(Glb glb, int[] nodeParents, Matrix4f[] worlds, int skinIndex)
            throws IOException {
        JsonObject skin = glb.get("skins", skinIndex);
        JsonArray jointNodes = skin.getAsJsonArray("joints");
        int count = jointNodes.size();
        Map<Integer, Integer> jointOfNode = new HashMap<>();
        for (int j = 0; j < count; j++) {
            jointOfNode.put(jointNodes.get(j).getAsInt(), j);
        }
        String[] names = new String[count];
        int[] parents = new int[count];
        Matrix4f[] rootParents = new Matrix4f[count];
        Pose rest = new Pose(count);
        float[] inverseBind = skin.has("inverseBindMatrices")
                ? glb.floats(skin.get("inverseBindMatrices").getAsInt()) : null;
        Matrix4f[] inverseBinds = new Matrix4f[count];
        for (int j = 0; j < count; j++) {
            int node = jointNodes.get(j).getAsInt();
            JsonObject json = glb.get("nodes", node);
            names[j] = json.has("name") ? json.get("name").getAsString() : "joint" + j;
            int parentNode = nodeParents[node];
            Integer parentJoint = parentNode < 0 ? null : jointOfNode.get(parentNode);
            if (parentJoint != null) {
                parents[j] = parentJoint;
            } else {
                for (int ancestor = parentNode; ancestor >= 0; ancestor = nodeParents[ancestor]) {
                    if (jointOfNode.containsKey(ancestor)) {
                        throw new IOException("Joint " + names[j] + " is below a node that is not a joint");
                    }
                }
                parents[j] = -1;
                rootParents[j] = parentNode < 0 ? new Matrix4f() : new Matrix4f(worlds[parentNode]);
            }
            if (json.has("matrix")) {
                Matrix4f m = localMatrix(json);
                m.getTranslation(rest.translations[j]);
                m.getUnnormalizedRotation(rest.rotations[j]).normalize();
                m.getScale(rest.scales[j]);
            } else {
                rest.translations[j].set(vector(json, "translation", 0F));
                rest.rotations[j].set(rotation(json));
                rest.scales[j].set(vector(json, "scale", 1F));
            }
            inverseBinds[j] = inverseBind == null ? new Matrix4f()
                    : new Matrix4f().set(java.util.Arrays.copyOfRange(inverseBind, j * 16, j * 16 + 16));
        }
        return new Skeleton(names, parents, rootParents, rest, inverseBinds);
    }

    private static Skeleton emptySkeleton() {
        return new Skeleton(new String[0], new int[0], new Matrix4f[0], new Pose(0), new Matrix4f[0]);
    }

    private static Part readPart(Glb glb, JsonObject mesh, JsonObject primitive, Matrix4f bake) throws IOException {
        if (Glb.intOr(primitive, "mode", 4) != 4) {
            return null;
        }
        JsonObject attributes = primitive.getAsJsonObject("attributes");
        if (!attributes.has("POSITION")) {
            return null;
        }
        float[] positions = glb.floats(attributes.get("POSITION").getAsInt());
        int vertexCount = positions.length / 3;
        int[] indices;
        if (primitive.has("indices")) {
            indices = glb.ints(primitive.get("indices").getAsInt());
        } else {
            indices = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                indices[i] = i;
            }
        }
        float[] normals = attributes.has("NORMAL") ? glb.floats(attributes.get("NORMAL").getAsInt())
                : smoothNormals(positions, indices);
        int[] joints = new int[vertexCount * 4];
        float[] weights = new float[vertexCount * 4];
        if (bake == null && attributes.has("JOINTS_0") && attributes.has("WEIGHTS_0")) {
            joints = glb.ints(attributes.get("JOINTS_0").getAsInt());
            weights = glb.floats(attributes.get("WEIGHTS_0").getAsInt());
            normalizeWeights(weights);
        } else if (bake != null) {
            bakeTransform(bake, positions, normals);
        }

        JsonObject material = primitive.has("material")
                ? glb.get("materials", primitive.get("material").getAsInt()) : new JsonObject();
        JsonObject pbr = material.has("pbrMetallicRoughness") ? material.getAsJsonObject("pbrMetallicRoughness")
                : new JsonObject();
        float[] color = floatsOr(pbr, "baseColorFactor", 1F, 1F, 1F, 1F);
        Vector4f baseColor = new Vector4f(linearToSrgb(color[0]), linearToSrgb(color[1]), linearToSrgb(color[2]),
                color[3]);
        float roughness = floatOr(pbr, "roughnessFactor", 1F);
        float metallic = floatOr(pbr, "metallicFactor", 1F);
        boolean doubleSided = material.has("doubleSided") && material.get("doubleSided").getAsBoolean();

        if (doubleSided) {
            positions = doubled(positions, 1F);
            normals = doubled(normals, -1F);
            joints = doubledInts(joints);
            weights = doubled(weights, 1F);
            indices = backFaceIndices(indices, vertexCount);
        }
        String name = mesh.has("name") ? mesh.get("name").getAsString() : "mesh";
        if (material.has("name")) {
            name += "/" + material.get("name").getAsString();
        }
        return new Part(name, positions, normals, joints, weights, indices, baseColor, roughness, metallic);
    }

    private static AnimationClip readClip(Glb glb, JsonObject animation, Map<Integer, Integer> jointOfNode,
                                          int index) throws IOException {
        String name = animation.has("name") ? animation.get("name").getAsString() : "animation" + index;
        JsonArray samplers = animation.getAsJsonArray("samplers");
        List<AnimationClip.Track> tracks = new ArrayList<>();
        for (JsonElement element : animation.getAsJsonArray("channels")) {
            JsonObject channel = element.getAsJsonObject();
            JsonObject target = channel.getAsJsonObject("target");
            Integer joint = target.has("node") ? jointOfNode.get(target.get("node").getAsInt()) : null;
            AnimationClip.Path path = switch (target.get("path").getAsString()) {
                case "translation" -> AnimationClip.Path.TRANSLATION;
                case "rotation" -> AnimationClip.Path.ROTATION;
                case "scale" -> AnimationClip.Path.SCALE;
                default -> null;
            };
            if (joint == null || path == null) {
                continue;
            }
            JsonObject sampler = samplers.get(channel.get("sampler").getAsInt()).getAsJsonObject();
            AnimationClip.Interpolation interpolation = AnimationClip.Interpolation.valueOf(
                    sampler.has("interpolation") ? sampler.get("interpolation").getAsString() : "LINEAR");
            float[] times = glb.floats(sampler.get("input").getAsInt());
            float[] values = glb.floats(sampler.get("output").getAsInt());
            if (times.length > 0) {
                tracks.add(new AnimationClip.Track(joint, path, times, values, interpolation));
            }
        }
        return new AnimationClip(name, tracks.toArray(new AnimationClip.Track[0]));
    }

    // --- Helpers

    private static void normalizeWeights(float[] weights) {
        for (int v = 0; v < weights.length; v += 4) {
            float sum = weights[v] + weights[v + 1] + weights[v + 2] + weights[v + 3];
            if (sum > 1e-6F) {
                for (int k = 0; k < 4; k++) {
                    weights[v + k] /= sum;
                }
            }
        }
    }

    private static void bakeTransform(Matrix4f transform, float[] positions, float[] normals) {
        Matrix4f normalMatrix = new Matrix4f(transform).invert().transpose();
        Vector3f v = new Vector3f();
        for (int i = 0; i < positions.length; i += 3) {
            transform.transformPosition(v.set(positions[i], positions[i + 1], positions[i + 2]));
            positions[i] = v.x;
            positions[i + 1] = v.y;
            positions[i + 2] = v.z;
            normalMatrix.transformDirection(v.set(normals[i], normals[i + 1], normals[i + 2])).normalize();
            normals[i] = v.x;
            normals[i + 1] = v.y;
            normals[i + 2] = v.z;
        }
    }

    private static float[] smoothNormals(float[] positions, int[] indices) {
        float[] normals = new float[positions.length];
        Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f();
        for (int t = 0; t + 2 < indices.length; t += 3) {
            int i0 = indices[t] * 3, i1 = indices[t + 1] * 3, i2 = indices[t + 2] * 3;
            a.set(positions[i1] - positions[i0], positions[i1 + 1] - positions[i0 + 1], positions[i1 + 2] - positions[i0 + 2]);
            b.set(positions[i2] - positions[i0], positions[i2 + 1] - positions[i0 + 1], positions[i2 + 2] - positions[i0 + 2]);
            a.cross(b, c);
            for (int i : new int[] {i0, i1, i2}) {
                normals[i] += c.x;
                normals[i + 1] += c.y;
                normals[i + 2] += c.z;
            }
        }
        for (int i = 0; i < normals.length; i += 3) {
            a.set(normals[i], normals[i + 1], normals[i + 2]);
            if (a.lengthSquared() > 0F) {
                a.normalize();
            } else {
                a.set(0F, 1F, 0F);
            }
            normals[i] = a.x;
            normals[i + 1] = a.y;
            normals[i + 2] = a.z;
        }
        return normals;
    }

    /**
     * @return The values followed by a copy of them, multiplied by the sign.
     * */
    private static float[] doubled(float[] values, float sign) {
        float[] doubled = new float[values.length * 2];
        System.arraycopy(values, 0, doubled, 0, values.length);
        for (int i = 0; i < values.length; i++) {
            doubled[values.length + i] = values[i] * sign;
        }
        return doubled;
    }

    private static int[] doubledInts(int[] values) {
        int[] doubled = new int[values.length * 2];
        System.arraycopy(values, 0, doubled, 0, values.length);
        System.arraycopy(values, 0, doubled, values.length, values.length);
        return doubled;
    }

    /**
     * @return The triangles, then each triangle again reversed and using the copies of its vertices.
     * */
    private static int[] backFaceIndices(int[] indices, int vertexCount) {
        int[] doubled = new int[indices.length * 2];
        System.arraycopy(indices, 0, doubled, 0, indices.length);
        for (int t = 0; t < indices.length; t += 3) {
            doubled[indices.length + t] = indices[t] + vertexCount;
            doubled[indices.length + t + 1] = indices[t + 2] + vertexCount;
            doubled[indices.length + t + 2] = indices[t + 1] + vertexCount;
        }
        return doubled;
    }

    private static JsonArray arrayOr(JsonObject object, String name) {
        return object.has(name) ? object.getAsJsonArray(name) : new JsonArray();
    }

    private static float[] floats(JsonArray array) {
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }

    private static float[] floatsOr(JsonObject object, String name, float... defaultValue) {
        return object.has(name) ? floats(object.getAsJsonArray(name)) : defaultValue;
    }

    private static float floatOr(JsonObject object, String name, float defaultValue) {
        return object.has(name) ? object.get(name).getAsFloat() : defaultValue;
    }

    private static Vector3f vector(JsonObject node, String name, float defaultValue) {
        float[] v = floatsOr(node, name, defaultValue, defaultValue, defaultValue);
        return new Vector3f(v[0], v[1], v[2]);
    }

    private static Quaternionf rotation(JsonObject node) {
        float[] q = floatsOr(node, "rotation", 0F, 0F, 0F, 1F);
        return new Quaternionf(q[0], q[1], q[2], q[3]).normalize();
    }

    private static float linearToSrgb(float value) {
        return (float) Math.pow(Math.max(0F, value), 1.0 / 2.2);
    }

    // --- Accessors

    public List<Part> getParts() {
        return parts;
    }

    public Skeleton getSkeleton() {
        return skeleton;
    }

    /**
     * @return The clip, or null if the model has none by that name.
     * */
    public AnimationClip getClip(String name) {
        return clips.get(name);
    }

    public Map<String, AnimationClip> getClips() {
        return clips;
    }

    /**
     * @return Maps scene space (where the skeleton and bind positions are) to model space.
     * */
    public Matrix4f getNormalization() {
        return normalization;
    }

    /**
     * @return How many model units one scene unit is.
     * */
    public float getScale() {
        return scale;
    }

    /**
     * @return The rest pose's width, height and length, in model units.
     * */
    public Vector3f getSize() {
        return size;
    }

    /**
     * @return Skinning matrices for the rest pose, into model space.
     * */
    public Matrix4f[] restSkinMatrices() {
        return restSkin(skeleton, normalization);
    }
}
