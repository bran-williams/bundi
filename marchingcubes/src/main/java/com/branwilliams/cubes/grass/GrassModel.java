package com.branwilliams.cubes.grass;

import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.cubes.player.model.Glb;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The shape of one kind of grass in blade space, on the CPU: a blade (or a clump of blades) standing on the origin,
 * Y up, one unit tall. The vertex shader bends it along the blade's curve: a vertex's {@code y} (0 at the root, 1 at
 * the top) is how far along the curve it is, and its {@code x} (across) and {@code z} (forward) are its offset from
 * the curve, in units of the blade's height. See {@code grass.vert}.
 * <br/><br/>
 * Models come from glTF binaries ({@link #load}), or are made here: a flat procedural blade ({@link #blade}), or a
 * flat strip following another model's spine ({@link #simplify}), its lower level of detail.
 */
public final class GrassModel {

    /** Floats per vertex of each attribute. */
    public static final int POSITION_SIZE = 3, NORMAL_SIZE = 3, UV_SIZE = 2, COLOR_SIZE = 4, SPINE_SIZE = 2;

    /** Height bands the spine is measured in. */
    private static final int SPINE_BANDS = 8;

    private final String name;

    private final float[] positions;

    private final float[] normals;

    private final float[] uvs;

    private final float[] colors;

    private final int[] indices;

    /** Per vertex: the middle (x, z) of the model at the vertex's height, which widening scales about. */
    private final float[] spines;

    /** True for a flat strip (seen edge-on, it thins to a line), false for a model with volume. */
    private final boolean flat;

    /** The base color texture as an encoded image (PNG or JPEG), or null. */
    private final byte[] image;

    /** Fragments with texture alpha below this are discarded; 0 to keep every fragment. */
    private final float alphaCutoff;

    private GrassModel(String name, float[] positions, float[] normals, float[] uvs, float[] colors, int[] indices,
                       boolean flat, byte[] image, float alphaCutoff) {
        this.name = name;
        this.positions = positions;
        this.normals = normals;
        this.uvs = uvs;
        this.colors = colors;
        this.indices = indices;
        this.spines = computeSpines(positions);
        this.flat = flat;
        this.image = image;
        this.alphaCutoff = alphaCutoff;
    }

    // --- Loading

    /**
     * Loads grass from a glTF binary (.glb) resource: every mesh in the default scene, or only those whose node or
     * mesh is named {@code meshName}, with their node transforms applied. The result is normalized to blade space:
     * standing on y = 0 and one unit tall, with its base centered on the origin.
     * <br/><br/>
     * The first base color texture found is kept, with its alpha cutoff when the material is alpha masked. Each
     * primitive needs positions; normals, texture coordinates and vertex colors are optional.
     *
     * @param meshName The node or mesh to load, or null for all of them.
     * */
    public static GrassModel load(String resource, String meshName) throws IOException {
        return load(resource, meshName, false);
    }

    /**
     * @param rootAtOrigin True if the model's origin is where it meets the ground: it is centered on the origin and
     *                     scaled so its top is at y = 1, and what reaches below the origin keeps its negative y, to be
     *                     buried. False to stand the model's lowest point on y = 0, centered on its base.
     * @see #load(String, String)
     * */
    public static GrassModel load(String resource, String meshName, boolean rootAtOrigin) throws IOException {
        return load(read(resource), resource, meshName, rootAtOrigin);
    }

    /**
     * @return A glTF binary resource, read and parsed: to load several meshes from it without reading it again.
     * */
    public static Glb read(String resource) throws IOException {
        ByteBuffer buffer = IOUtils.readResourceAsByteBuffer(resource, 64 * 1024);
        if (buffer == null) {
            throw new IOException("Missing grass model " + resource);
        }
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        org.lwjgl.system.MemoryUtil.memFree(buffer);
        return Glb.read(bytes);
    }

    /**
     * Loads grass from a parsed glTF binary named {@code resource}.
     * @see #load(String, String, boolean)
     * */
    public static GrassModel load(Glb glb, String resource, String meshName, boolean rootAtOrigin)
            throws IOException {
        return loadNamed(glb, resource + (meshName == null ? "" : "#" + meshName), meshName, rootAtOrigin);
    }

    static GrassModel load(Glb glb, String name, String meshName) throws IOException {
        return loadNamed(glb, name, meshName, false);
    }

    private static GrassModel loadNamed(Glb glb, String name, String meshName, boolean rootAtOrigin)
            throws IOException {
        Builder builder = new Builder();
        JsonArray scenes = glb.array("scenes");
        int sceneIndex = Glb.intOr(glb.json(), "scene", 0);
        List<Integer> roots = new ArrayList<>();
        if (scenes.size() > sceneIndex) {
            for (var node : scenes.get(sceneIndex).getAsJsonObject().getAsJsonArray("nodes")) {
                roots.add(node.getAsInt());
            }
        } else {
            for (int node = 0; node < glb.array("nodes").size(); node++) {
                roots.add(node);
            }
        }
        for (int root : roots) {
            visit(glb, root, new Matrix4f(), meshName, false, builder);
        }
        if (builder.vertexCount() == 0) {
            throw new IOException("No grass mesh " + (meshName == null ? "" : "named '" + meshName + "' ")
                    + "in " + name);
        }
        return builder.normalized(name, rootAtOrigin);
    }

    private static void visit(Glb glb, int nodeIndex, Matrix4f parent, String meshName, boolean selected,
                              Builder builder) throws IOException {
        JsonObject node = glb.get("nodes", nodeIndex);
        Matrix4f world = new Matrix4f(parent).mul(localMatrix(node));
        String nodeName = node.has("name") ? node.get("name").getAsString() : "";
        boolean chosen = selected || meshName == null || meshName.equals(nodeName);
        if (node.has("mesh")) {
            JsonObject mesh = glb.get("meshes", node.get("mesh").getAsInt());
            String name = mesh.has("name") ? mesh.get("name").getAsString() : "";
            if (chosen || meshName.equals(name)) {
                for (var primitive : mesh.getAsJsonArray("primitives")) {
                    builder.add(glb, primitive.getAsJsonObject(), world);
                }
            }
        }
        if (node.has("children")) {
            for (var child : node.getAsJsonArray("children")) {
                visit(glb, child.getAsInt(), world, meshName, chosen && meshName != null, builder);
            }
        }
    }

    private static Matrix4f localMatrix(JsonObject node) {
        if (node.has("matrix")) {
            return new Matrix4f().set(Glb.floatsOr(node, "matrix"));
        }
        float[] t = Glb.floatsOr(node, "translation", 0F, 0F, 0F);
        float[] r = Glb.floatsOr(node, "rotation", 0F, 0F, 0F, 1F);
        float[] s = Glb.floatsOr(node, "scale", 1F, 1F, 1F);
        return new Matrix4f().translationRotateScale(t[0], t[1], t[2], r[0], r[1], r[2], r[3], s[0], s[1], s[2]);
    }

    // --- Made here

    /**
     * @return A flat procedural blade: a strip of {@code segments} segments, widest at the root and narrowing to a
     * point, with normals tilted outward along its edges so it shades like a curved blade.
     *
     * @param widthRatio The root's width over the blade's height.
     * */
    public static GrassModel blade(int segments, float widthRatio) {
        float[] spine = new float[(segments + 1) * 2];
        float[] widths = new float[segments + 1];
        for (int row = 0; row <= segments; row++) {
            float t = row / (float) segments;
            widths[row] = widthRatio * (1F - (float) Math.pow(t, 1.4));
        }
        return strip("blade(" + segments + ")", segments, spine, widths, null, 0F);
    }

    /**
     * @return A flat strip of {@code segments} segments following this model's spine (the middle of each height
     * band) at its width there: a cheaper stand-in for a single blade far away. Not meant for clumps of blades,
     * whose bands average to nothing in particular.
     * */
    public GrassModel simplify(int segments) {
        float[] spine = new float[(segments + 1) * 2];
        float[] widths = new float[segments + 1];
        for (int row = 0; row <= segments; row++) {
            float t = row / (float) segments;
            float band = 0.5F / segments;
            float sumX = 0F, sumZ = 0F;
            int count = 0;
            float nearest = Float.MAX_VALUE;
            int nearestVertex = 0;
            for (int v = 0; v < vertexCount(); v++) {
                float dy = Math.abs(positions[v * 3 + 1] - t);
                if (dy < nearest) {
                    nearest = dy;
                    nearestVertex = v;
                }
                if (dy <= band) {
                    sumX += positions[v * 3];
                    sumZ += positions[v * 3 + 2];
                    count++;
                }
            }
            if (count == 0) {
                sumX = positions[nearestVertex * 3];
                sumZ = positions[nearestVertex * 3 + 2];
                count = 1;
            }
            float cx = sumX / count, cz = sumZ / count;
            spine[row * 2] = cx;
            spine[row * 2 + 1] = cz;
            float width = 0F;
            for (int v = 0; v < vertexCount(); v++) {
                if (Math.abs(positions[v * 3 + 1] - t) <= band) {
                    float dx = positions[v * 3] - cx, dz = positions[v * 3 + 2] - cz;
                    width = Math.max(width, 2F * (float) Math.sqrt(dx * dx + dz * dz));
                }
            }
            widths[row] = row == segments ? 0F : width;
        }
        float[] color = averageColor();
        return strip(name + " (" + segments + " segments)", segments, spine, widths, color, 0F);
    }

    /**
     * A flat strip: two vertices per row (left, right) and a tip.
     *
     * @param spine Per row, the strip's middle (x, z).
     * @param color The color of every vertex, or null for white.
     * */
    private static GrassModel strip(String name, int segments, float[] spine, float[] widths, float[] color,
                                    float alphaCutoff) {
        int vertices = segments * 2 + 1;
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uvs = new float[vertices * 2];
        float[] colors = new float[vertices * 4];
        for (int row = 0; row < segments; row++) {
            float t = row / (float) segments;
            for (int side = 0; side < 2; side++) {
                int v = row * 2 + side;
                float sign = side == 0 ? -1F : 1F;
                positions[v * 3] = spine[row * 2] + sign * widths[row] * 0.5F;
                positions[v * 3 + 1] = t;
                positions[v * 3 + 2] = spine[row * 2 + 1];
                // Facing forward (+z), tilted outward at the edges.
                float length = (float) Math.sqrt(1F + 0.45F * 0.45F);
                normals[v * 3] = sign * 0.45F / length;
                normals[v * 3 + 2] = 1F / length;
                uvs[v * 2] = side;
                uvs[v * 2 + 1] = t;
            }
        }
        int tip = segments * 2;
        positions[tip * 3] = spine[segments * 2];
        positions[tip * 3 + 1] = 1F;
        positions[tip * 3 + 2] = spine[segments * 2 + 1];
        normals[tip * 3 + 2] = 1F;
        uvs[tip * 2] = 0.5F;
        uvs[tip * 2 + 1] = 1F;
        for (int v = 0; v < vertices; v++) {
            for (int c = 0; c < 4; c++) {
                colors[v * 4 + c] = color == null ? 1F : color[c];
            }
        }
        int[] indices = new int[(segments * 2 - 1) * 3];
        int i = 0;
        for (int row = 0; row < segments - 1; row++) {
            int a = row * 2, b = a + 1, c = a + 2, d = a + 3;
            indices[i++] = a;
            indices[i++] = b;
            indices[i++] = d;
            indices[i++] = a;
            indices[i++] = d;
            indices[i++] = c;
        }
        int last = (segments - 1) * 2;
        indices[i++] = last;
        indices[i++] = last + 1;
        indices[i] = tip;
        return new GrassModel(name, positions, normals, uvs, colors, indices, true, null, alphaCutoff);
    }

    /**
     * @return Per vertex, the middle of the model at its height: the average of the vertices in each height band,
     * interpolated between bands.
     * */
    private static float[] computeSpines(float[] positions) {
        int vertices = positions.length / 3;
        float[] sumX = new float[SPINE_BANDS + 1], sumZ = new float[SPINE_BANDS + 1];
        int[] counts = new int[SPINE_BANDS + 1];
        for (int v = 0; v < vertices; v++) {
            int band = Math.max(0, Math.min(SPINE_BANDS, Math.round(positions[v * 3 + 1] * SPINE_BANDS)));
            sumX[band] += positions[v * 3];
            sumZ[band] += positions[v * 3 + 2];
            counts[band]++;
        }
        float[] bandX = new float[SPINE_BANDS + 1], bandZ = new float[SPINE_BANDS + 1];
        for (int band = 0; band <= SPINE_BANDS; band++) {
            // An empty band takes the nearest band with vertices.
            int source = band;
            for (int reach = 0; counts[source] == 0 && reach <= SPINE_BANDS; reach++) {
                if (band - reach >= 0 && counts[band - reach] > 0) {
                    source = band - reach;
                } else if (band + reach <= SPINE_BANDS && counts[band + reach] > 0) {
                    source = band + reach;
                }
            }
            if (counts[source] > 0) {
                bandX[band] = sumX[source] / counts[source];
                bandZ[band] = sumZ[source] / counts[source];
            }
        }
        float[] spines = new float[vertices * 2];
        for (int v = 0; v < vertices; v++) {
            float f = Math.max(0F, Math.min(SPINE_BANDS, positions[v * 3 + 1] * SPINE_BANDS));
            int low = Math.min(SPINE_BANDS - 1, (int) f);
            float t = f - low;
            spines[v * 2] = bandX[low] + (bandX[low + 1] - bandX[low]) * t;
            spines[v * 2 + 1] = bandZ[low] + (bandZ[low + 1] - bandZ[low]) * t;
        }
        return spines;
    }

    private float[] averageColor() {
        float[] sum = new float[4];
        for (int v = 0; v < vertexCount(); v++) {
            for (int c = 0; c < 4; c++) {
                sum[c] += colors[v * 4 + c];
            }
        }
        for (int c = 0; c < 4; c++) {
            sum[c] /= Math.max(1, vertexCount());
        }
        return sum;
    }

    // --- Accessors

    public String getName() {
        return name;
    }

    public int vertexCount() {
        return positions.length / 3;
    }

    public int triangleCount() {
        return indices.length / 3;
    }

    public float[] getPositions() {
        return positions;
    }

    public float[] getNormals() {
        return normals;
    }

    public float[] getUvs() {
        return uvs;
    }

    public float[] getColors() {
        return colors;
    }

    public float[] getSpines() {
        return spines;
    }

    public int[] getIndices() {
        return indices;
    }

    public boolean isFlat() {
        return flat;
    }

    public byte[] getImage() {
        return image;
    }

    public float getAlphaCutoff() {
        return alphaCutoff;
    }

    /**
     * @return The model's extent across (x) and forward (z) over its height: about 0.1 for a blade, more than 1 for a
     * wide clump.
     * */
    public float getSpread() {
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int v = 0; v < vertexCount(); v++) {
            minX = Math.min(minX, positions[v * 3]);
            maxX = Math.max(maxX, positions[v * 3]);
            minZ = Math.min(minZ, positions[v * 3 + 2]);
            maxZ = Math.max(maxZ, positions[v * 3 + 2]);
        }
        return Math.max(maxX - minX, maxZ - minZ);
    }

    /**
     * @return The furthest any vertex is from the model's root across the ground (x, z), over its height.
     * */
    public float getRadius() {
        float radius = 0F;
        for (int v = 0; v < vertexCount(); v++) {
            float x = positions[v * 3], z = positions[v * 3 + 2];
            radius = Math.max(radius, x * x + z * z);
        }
        return (float) Math.sqrt(radius);
    }

    @Override
    public String toString() {
        return "GrassModel{" + name + ", " + vertexCount() + " vertices, " + triangleCount() + " triangles"
                + (image != null ? ", textured" : "") + '}';
    }

    /**
     * Gathers the primitives of a glTF model in world space.
     */
    private static final class Builder {

        private float[] positions = new float[0], normals = new float[0], uvs = new float[0], colors = new float[0];

        private int[] indices = new int[0];

        private byte[] image;

        private float alphaCutoff;

        int vertexCount() {
            return positions.length / 3;
        }

        void add(Glb glb, JsonObject primitive, Matrix4f world) throws IOException {
            int mode = Glb.intOr(primitive, "mode", 4);
            if (mode != 4) {
                throw new IOException("Grass models need triangles (primitive mode 4), not mode " + mode);
            }
            JsonObject attributes = primitive.getAsJsonObject("attributes");
            if (!attributes.has("POSITION")) {
                return;
            }
            float[] p = glb.floats(attributes.get("POSITION").getAsInt());
            int count = p.length / 3;
            float[] n = attributes.has("NORMAL") ? glb.floats(attributes.get("NORMAL").getAsInt()) : null;
            float[] uv = attributes.has("TEXCOORD_0") ? glb.floats(attributes.get("TEXCOORD_0").getAsInt()) : null;
            float[] color = null;
            int colorSize = 0;
            if (attributes.has("COLOR_0")) {
                int accessor = attributes.get("COLOR_0").getAsInt();
                color = glb.floats(accessor);
                colorSize = glb.componentCount(accessor);
            }
            int[] index = primitive.has("indices") ? glb.ints(primitive.get("indices").getAsInt()) : null;
            if (index == null) {
                index = new int[count];
                for (int i = 0; i < count; i++) {
                    index[i] = i;
                }
            }

            Matrix3f normalMatrix = new Matrix3f(world).invert().transpose();
            boolean mirrored = new Matrix3f(world).determinant() < 0F;
            int base = vertexCount();
            positions = Arrays.copyOf(positions, (base + count) * 3);
            normals = Arrays.copyOf(normals, (base + count) * 3);
            uvs = Arrays.copyOf(uvs, (base + count) * 2);
            colors = Arrays.copyOf(colors, (base + count) * 4);
            Vector3f v = new Vector3f();
            for (int i = 0; i < count; i++) {
                world.transformPosition(p[i * 3], p[i * 3 + 1], p[i * 3 + 2], v);
                positions[(base + i) * 3] = v.x;
                positions[(base + i) * 3 + 1] = v.y;
                positions[(base + i) * 3 + 2] = v.z;
                if (n != null) {
                    normalMatrix.transform(n[i * 3], n[i * 3 + 1], n[i * 3 + 2], v).normalize();
                } else {
                    v.set(0F, 0F, 1F);
                }
                normals[(base + i) * 3] = v.x;
                normals[(base + i) * 3 + 1] = v.y;
                normals[(base + i) * 3 + 2] = v.z;
                if (uv != null) {
                    uvs[(base + i) * 2] = uv[i * 2];
                    uvs[(base + i) * 2 + 1] = uv[i * 2 + 1];
                }
                for (int c = 0; c < 4; c++) {
                    colors[(base + i) * 4 + c] = color == null ? 1F : c < colorSize ? color[i * colorSize + c] : 1F;
                }
            }
            int indexBase = indices.length;
            indices = Arrays.copyOf(indices, indexBase + index.length);
            for (int i = 0; i < index.length; i += 3) {
                // A mirroring transform flips the winding; keep it counter-clockwise.
                indices[indexBase + i] = base + index[i];
                indices[indexBase + i + 1] = base + index[mirrored ? i + 2 : i + 1];
                indices[indexBase + i + 2] = base + index[mirrored ? i + 1 : i + 2];
            }

            if (image == null && primitive.has("material")) {
                JsonObject material = glb.get("materials", primitive.get("material").getAsInt());
                JsonObject pbr = material.getAsJsonObject("pbrMetallicRoughness");
                if (pbr != null && pbr.has("baseColorTexture")) {
                    int texture = pbr.getAsJsonObject("baseColorTexture").get("index").getAsInt();
                    JsonObject source = glb.get("images", glb.get("textures", texture).get("source").getAsInt());
                    if (source.has("bufferView")) {
                        image = glb.bufferView(source.get("bufferView").getAsInt());
                        boolean masked = material.has("alphaMode")
                                && !"OPAQUE".equals(material.get("alphaMode").getAsString());
                        alphaCutoff = masked ? Glb.floatOr(material, "alphaCutoff", 0.5F) : 0F;
                    }
                }
            }
        }

        /**
         * @return The model in blade space: base centered on the origin, standing on y = 0, one unit tall. With
         * {@code rootAtOrigin}, the model's own origin is the root and its top is at y = 1; parts below the origin
         * keep their negative y.
         * */
        GrassModel normalized(String name, boolean rootAtOrigin) {
            float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (int v = 0; v < vertexCount(); v++) {
                minY = Math.min(minY, positions[v * 3 + 1]);
                maxY = Math.max(maxY, positions[v * 3 + 1]);
            }
            float baseX = 0F, baseZ = 0F;
            if (rootAtOrigin) {
                minY = 0F;
            } else {
                // The base: the middle of the vertices in the lowest tenth.
                int baseCount = 0;
                for (int v = 0; v < vertexCount(); v++) {
                    if (positions[v * 3 + 1] <= minY + (maxY - minY) * 0.1F) {
                        baseX += positions[v * 3];
                        baseZ += positions[v * 3 + 2];
                        baseCount++;
                    }
                }
                baseX /= baseCount;
                baseZ /= baseCount;
            }
            float height = Math.max(1e-6F, maxY - minY);
            float[] normalizedPositions = new float[positions.length];
            for (int v = 0; v < vertexCount(); v++) {
                normalizedPositions[v * 3] = (positions[v * 3] - baseX) / height;
                normalizedPositions[v * 3 + 1] = (positions[v * 3 + 1] - minY) / height;
                normalizedPositions[v * 3 + 2] = (positions[v * 3 + 2] - baseZ) / height;
            }
            return new GrassModel(name, normalizedPositions, normals, uvs, colors, indices, false, image,
                    alphaCutoff);
        }
    }
}
