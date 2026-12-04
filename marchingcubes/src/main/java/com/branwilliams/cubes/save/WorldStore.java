package com.branwilliams.cubes.save;

import com.branwilliams.cubes.world.ColumnPos;

import java.util.function.Consumer;

/**
 * Where a world's columns are kept between sessions. Requests are carried out in the order they are made, so a load
 * made after a save of the same column always sees the saved data.
 */
public interface WorldStore extends AutoCloseable {

    /**
     * The result of a load.
     *
     * @param column The saved column, or null if it was never saved (or couldn't be read; then {@code error} says
     *               why, and the column should be generated again).
     */
    record LoadOutcome(ColumnPos pos, StoredColumn column, Throwable error) {}

    /**
     * Reads a column. The callback runs on the store's thread.
     * */
    void load(ColumnPos pos, Consumer<LoadOutcome> callback);

    /**
     * Writes a column, taking over its arrays (see {@link StoredColumn}).
     * */
    void save(StoredColumn column);

    /**
     * Blocks until every request made so far is done.
     * */
    void flush();

    /**
     * Finishes every request, closes the files and stops the store's thread.
     * */
    @Override
    void close();
}
