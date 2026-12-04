package com.branwilliams.cubes.builder;

import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.dynamic.VertexFormat;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Reuses the meshes (a VAO and its VBOs) of sections that were unloaded or turned empty, so streaming doesn't create
 * and delete GL objects all the time. Meshes beyond the pool's capacity are destroyed. Main thread only.
 */
public class SectionMeshPool {

    public static final int DEFAULT_CAPACITY = 256;

    private final VertexFormat<?> vertexFormat;

    private final Deque<Mesh> free = new ArrayDeque<>();

    private final int capacity;

    private int created;

    public SectionMeshPool(VertexFormat<?> vertexFormat) {
        this(vertexFormat, DEFAULT_CAPACITY);
    }

    public SectionMeshPool(VertexFormat<?> vertexFormat, int capacity) {
        this.vertexFormat = vertexFormat;
        this.capacity = capacity;
    }

    /**
     * @return A mesh with this pool's vertex format: a reused one, or a new one.
     * */
    public Mesh acquire() {
        Mesh mesh = free.poll();
        if (mesh == null) {
            mesh = new Mesh();
            mesh.setVertexFormat(vertexFormat);
            created++;
        }
        return mesh;
    }

    /**
     * Returns a mesh for reuse. Its buffers keep their storage until they're refilled.
     * */
    public void release(Mesh mesh) {
        if (free.size() < capacity) {
            mesh.setVertexCount(0);
            free.push(mesh);
        } else {
            mesh.destroy();
            created--;
        }
    }

    /**
     * @return Meshes in use: created and not in the pool.
     * */
    public int getInUse() {
        return created - free.size();
    }

    public int getFree() {
        return free.size();
    }

    public void destroy() {
        for (Mesh mesh : free) {
            mesh.destroy();
        }
        created -= free.size();
        free.clear();
    }
}
