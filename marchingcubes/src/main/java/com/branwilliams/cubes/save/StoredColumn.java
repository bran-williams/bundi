package com.branwilliams.cubes.save;

import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.world.ColumnPos;

/**
 * A column's saved data: the densities and materials of its sections (light isn't saved; it is recomputed on load).
 * Material ids are those of the running registry; the store translates them to the world's saved ids.
 * <br/><br/>
 * Handing a column to {@link WorldStore#save} hands over its arrays: nobody may change them afterwards.
 *
 * @param generatorVersion The version of the generator the column was generated with.
 * @param edited True if the player changed the column after it was generated.
 */
public record StoredColumn(ColumnPos pos, TerrainChunkData[] sections, int generatorVersion, boolean edited) {}
