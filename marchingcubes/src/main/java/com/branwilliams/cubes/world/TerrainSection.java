package com.branwilliams.cubes.world;

import com.branwilliams.bundi.engine.material.Material;
import com.branwilliams.bundi.engine.mesh.Mesh;
import com.branwilliams.bundi.engine.shader.Transformable;
import com.branwilliams.bundi.engine.shader.Transformation;
import com.branwilliams.bundi.engine.shader.modular.Renderable;
import com.branwilliams.bundi.engine.shape.AABB3f;
import com.branwilliams.cubes.terrain.TerrainChunkData;
import org.joml.Vector3f;

/**
 * One section of a {@link ChunkColumn}: a block of grid points, and the mesh built from them. Sections are the unit
 * that is meshed, drawn and culled. Owned by the main thread.
 * <br/><br/>
 * <b>Versions.</b> Every change that affects the section's mesh (its own points, or neighbors' points within reach of
 * its cells) marks it dirty and increments {@link #getEditVersion()}. A mesh snapshot records the version; when the
 * mesh comes back it is uploaded, but the section stays dirty unless the version still matches.
 */
public class TerrainSection implements Renderable {

    private final ChunkColumn column;

    private final int sectionY;

    private final TerrainChunkData data;

    private final int originX;

    private final int originY;

    private final int originZ;

    private final Transformation transform;

    private final AABB3f bounds;

    private Material material;

    private Mesh mesh;

    private boolean dirty = true;

    private boolean urgent;

    private int editVersion;

    /** True once a mesh (or the knowledge that there is none) has been applied. */
    private boolean meshed;

    private boolean empty;

    private boolean meshJobInFlight;

    private int failures;

    /** The water's mesh, or null if the section shows no water. */
    private Mesh waterMesh;

    /** True while the water mesh is out of date, but nothing else is. */
    private boolean waterDirty;

    /** Counts changes to the section's water, as {@link #getEditVersion()} counts everything else. */
    private int waterVersion;

    private long lastWaterMeshNanos;

    /** Until when (System.nanoTime) the section has moving water: its water mesh is rebuilt every tick meanwhile. */
    private long flowingUntilNanos;

    /**
     * @param originX The grid coordinate of the section's first point. Likewise for Y and Z.
     * */
    public TerrainSection(ChunkColumn column, int sectionY, TerrainChunkData data, int originX, int originY,
                          int originZ, float cubeSize, Material material) {
        this.column = column;
        this.sectionY = sectionY;
        this.data = data;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.material = material;
        this.transform = new Transformation(new Vector3f(originX, originY, originZ).mul(cubeSize));
        // Padded by a cell: the bottom section builds an extra layer below itself, and displacement may push the
        // surface a little past the cells.
        this.bounds = new AABB3f((originX - 1) * cubeSize, (originY - 1) * cubeSize, (originZ - 1) * cubeSize,
                (originX + data.getSizeX() + 1) * cubeSize, (originY + data.getSizeY() + 1) * cubeSize,
                (originZ + data.getSizeZ() + 1) * cubeSize);
    }

    public ChunkColumn getColumn() {
        return column;
    }

    /**
     * @return The section's index in its column, 0 at the bottom.
     * */
    public int getSectionY() {
        return sectionY;
    }

    public TerrainChunkData getData() {
        return data;
    }

    public int getOriginX() {
        return originX;
    }

    public int getOriginY() {
        return originY;
    }

    public int getOriginZ() {
        return originZ;
    }

    /**
     * Marks the mesh out of date. Increments the edit version.
     *
     * @param urgent True if the player is likely looking at the change (an edit), so it is rebuilt ahead of
     *               streaming work.
     * */
    public void markDirty(boolean urgent) {
        dirty = true;
        this.urgent |= urgent;
        editVersion++;
    }

    public boolean isDirty() {
        return dirty;
    }

    public boolean isUrgent() {
        return urgent;
    }

    public int getEditVersion() {
        return editVersion;
    }

    /**
     * Applies a finished mesh job. The section stays dirty if it changed after the snapshot was captured.
     * */
    public void meshApplied(int snapshotVersion, boolean empty) {
        this.meshed = true;
        this.empty = empty;
        this.meshJobInFlight = false;
        this.failures = 0;
        if (snapshotVersion == editVersion) {
            dirty = false;
            urgent = false;
        }
    }

    /**
     * Forgets the section's mesh (after it was released), so it is built again from scratch when it is next needed.
     * */
    void resetMesh() {
        meshed = false;
        empty = false;
        dirty = true;
        urgent = false;
    }

    /**
     * Marks the water mesh out of date. Water moves often, so this has a version of its own: it doesn't invalidate
     * terrain meshes in flight.
     * */
    public void setFlowingUntilNanos(long flowingUntilNanos) {
        this.flowingUntilNanos = Math.max(this.flowingUntilNanos, flowingUntilNanos);
    }

    /**
     * @return True if the section's water was moving recently.
     * */
    public boolean isFlowing(long nowNanos) {
        return nowNanos < flowingUntilNanos;
    }

    public void markWaterDirty() {
        waterDirty = true;
        waterVersion++;
    }

    public boolean isWaterDirty() {
        return waterDirty;
    }

    public int getWaterVersion() {
        return waterVersion;
    }

    /**
     * Applies a water mesh built from a snapshot of the given water version.
     * */
    public void waterMeshApplied(int snapshotWaterVersion, long nowNanos) {
        meshJobInFlight = false;
        lastWaterMeshNanos = nowNanos;
        if (snapshotWaterVersion == waterVersion) {
            waterDirty = false;
        }
    }

    /**
     * @return When the water mesh was last applied, from {@link System#nanoTime()}.
     * */
    public long getLastWaterMeshNanos() {
        return lastWaterMeshNanos;
    }

    public Mesh getWaterMesh() {
        return waterMesh;
    }

    public void setWaterMesh(Mesh waterMesh) {
        this.waterMesh = waterMesh;
    }

    /**
     * Records a failed mesh job.
     *
     * @return The number of failures in a row.
     * */
    public int meshFailed() {
        meshJobInFlight = false;
        return ++failures;
    }

    public boolean isMeshed() {
        return meshed;
    }

    /**
     * @return True if the section's last mesh had no triangles.
     * */
    public boolean isEmpty() {
        return empty;
    }

    public boolean isMeshJobInFlight() {
        return meshJobInFlight;
    }

    public void setMeshJobInFlight(boolean meshJobInFlight) {
        this.meshJobInFlight = meshJobInFlight;
    }

    @Override
    public Transformable getTransform() {
        return transform;
    }

    /**
     * @return The uploaded mesh, or null if the section has none (not meshed yet, or empty).
     * */
    @Override
    public Mesh getMesh() {
        return mesh;
    }

    public void setMesh(Mesh mesh) {
        this.mesh = mesh;
    }

    @Override
    public Material getMaterial() {
        return material;
    }

    public void setMaterial(Material material) {
        this.material = material;
    }

    @Override
    public AABB3f getBounds() {
        return bounds;
    }

    @Override
    public String toString() {
        return "TerrainSection{" + column.getPos() + ", y=" + sectionY + ", state=" + column.getState()
                + ", dirty=" + dirty + ", version=" + editVersion + '}';
    }
}
