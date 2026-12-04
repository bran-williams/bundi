package com.branwilliams.cubes.world;

/**
 * A column of the world: a fixed stack of {@link TerrainSection}s. Columns are the unit that is loaded, generated,
 * lit and unloaded. Owned by the main thread, except {@link #isWanted()}, which workers read.
 */
public class ChunkColumn {

    /** In a heightmap: no solid point in this x/z. */
    public static final short NO_GROUND = -1;

    private final ColumnPos pos;

    private TerrainSection[] sections;

    private short[] heightmap;

    private ColumnState state = ColumnState.QUEUED;

    private ColumnState target = ColumnState.GENERATED;

    /** Read by workers, so a job for a column that left the load range can skip its work. */
    private volatile boolean wanted = true;

    private boolean needsSave;

    /** True once the player has changed the column. */
    private boolean edited;

    /** The version of the generator the column was generated with. */
    private int generatorVersion;

    private int generateFailures;

    /** Sections whose first mesh hasn't been applied yet; the column is READY when it reaches 0. */
    private int sectionsAwaitingMesh;

    public ChunkColumn(ColumnPos pos) {
        this.pos = pos;
    }

    public ColumnPos getPos() {
        return pos;
    }

    /**
     * @return True once the column's data is in place (it is at least {@link ColumnState#GENERATED}).
     * */
    public boolean hasData() {
        return sections != null;
    }

    /**
     * @return The sections from the bottom up, or null before the column is generated.
     * */
    public TerrainSection[] getSections() {
        return sections;
    }

    public TerrainSection getSection(int sectionY) {
        return sections == null || sectionY < 0 || sectionY >= sections.length ? null : sections[sectionY];
    }

    /**
     * Sets the column's data. Called once, on the main thread, when a generated column is published.
     * */
    void setData(TerrainSection[] sections, short[] heightmap) {
        this.sections = sections;
        this.heightmap = heightmap;
        this.sectionsAwaitingMesh = sections.length;
    }

    /**
     * @return The highest solid grid Y per local x/z (index {@code x * sizeZ + z}), or {@link #NO_GROUND}.
     * */
    public short[] getHeightmap() {
        return heightmap;
    }

    public ColumnState getState() {
        return state;
    }

    public void setState(ColumnState state) {
        this.state = state;
    }

    /**
     * @return The state the streamer wants this column in, from its distance to the camera.
     * */
    public ColumnState getTarget() {
        return target;
    }

    public void setTarget(ColumnState target) {
        this.target = target;
    }

    public boolean isWanted() {
        return wanted;
    }

    public void setWanted(boolean wanted) {
        this.wanted = wanted;
    }

    /**
     * @return True if the column changed since it was last written (it was generated or edited).
     * */
    public boolean needsSave() {
        return needsSave;
    }

    public void setNeedsSave(boolean needsSave) {
        this.needsSave = needsSave;
    }

    /**
     * Records an edit by the player: the column is edited and needs saving.
     * */
    public void markEdited() {
        edited = true;
        needsSave = true;
    }

    public boolean isEdited() {
        return edited;
    }

    public void setEdited(boolean edited) {
        this.edited = edited;
    }

    public int getGeneratorVersion() {
        return generatorVersion;
    }

    public void setGeneratorVersion(int generatorVersion) {
        this.generatorVersion = generatorVersion;
    }

    public int getGenerateFailures() {
        return generateFailures;
    }

    public int generateFailed() {
        return ++generateFailures;
    }

    int getSectionsAwaitingMesh() {
        return sectionsAwaitingMesh;
    }

    /**
     * Counts every section as needing its first mesh again, after the column's meshes were released.
     * */
    void resetMeshing() {
        sectionsAwaitingMesh = sections == null ? 0 : sections.length;
    }

    /**
     * @return True if this was the last section to get its first mesh.
     * */
    boolean sectionMeshedForFirstTime() {
        return --sectionsAwaitingMesh == 0;
    }

    @Override
    public String toString() {
        return "ChunkColumn{" + pos + ", state=" + state + ", target=" + target + '}';
    }
}
