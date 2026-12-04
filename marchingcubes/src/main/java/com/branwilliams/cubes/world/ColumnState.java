package com.branwilliams.cubes.world;

/**
 * Where a column is in its life. States are ordered: a column that is {@code READY} is also lit and generated.
 * <pre>
 * ABSENT ──► QUEUED ──► GENERATING ──► GENERATED ──► LIT ──► READY
 *              │        (worker)        ▲
 *              └──► LOADING (IO thread) ┘   (a saved column: read, then lit on a worker)
 * any state ──► (unloaded, saved if it needs it) ──► ABSENT
 * </pre>
 */
public enum ColumnState {
    /** Not in the world. */
    ABSENT,
    /** Waiting to be loaded or generated. */
    QUEUED,
    /** The IO thread is reading it from the world's save. */
    LOADING,
    /** A worker is generating it (or lighting it, if it was loaded). */
    GENERATING,
    /** Its data is present: densities, materials, and light from within the column. */
    GENERATED,
    /** Light has been exchanged with its neighbors, so its data is final. */
    LIT,
    /** Every section has a mesh or is known to be empty. */
    READY;

    public boolean isAtLeast(ColumnState other) {
        return ordinal() >= other.ordinal();
    }
}
