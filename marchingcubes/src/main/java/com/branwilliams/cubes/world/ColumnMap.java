package com.branwilliams.cubes.world;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * The world's columns by position, in every state from {@link ColumnState#QUEUED} on. Used by the main thread only.
 * <br/><br/>
 * The last column looked up is cached, because lookups come in runs over neighboring points.
 */
public class ColumnMap {

    private final Map<Long, ChunkColumn> columns = new HashMap<>();

    private final Collection<ChunkColumn> view = Collections.unmodifiableCollection(columns.values());

    private ChunkColumn last;

    public ChunkColumn get(int x, int z) {
        ChunkColumn cached = last;
        if (cached != null && cached.getPos().x() == x && cached.getPos().z() == z) {
            return cached;
        }
        ChunkColumn column = columns.get(ColumnPos.key(x, z));
        if (column != null) {
            last = column;
        }
        return column;
    }

    public ChunkColumn get(ColumnPos pos) {
        return get(pos.x(), pos.z());
    }

    public void put(ChunkColumn column) {
        ChunkColumn previous = columns.put(column.getPos().key(), column);
        if (previous == last) {
            last = null;
        }
    }

    public ChunkColumn remove(ColumnPos pos) {
        ChunkColumn removed = columns.remove(pos.key());
        if (removed != null && removed == last) {
            last = null;
        }
        return removed;
    }

    public boolean contains(int x, int z) {
        return get(x, z) != null;
    }

    /**
     * @return The columns, as a live read-only view. Don't add or remove columns while iterating it.
     * */
    public Collection<ChunkColumn> values() {
        return view;
    }

    public int size() {
        return columns.size();
    }

    public void clear() {
        columns.clear();
        last = null;
    }
}
