package com.branwilliams.cubes.save;

import com.branwilliams.cubes.terrain.TerrainChunkData;
import com.branwilliams.cubes.terrain.TerrainMaterial;
import com.branwilliams.cubes.terrain.TerrainMaterialRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Translates material ids between the running registry and a world's saved id space.
 * <br/><br/>
 * A world's region files store material ids in its own, stable id space, named in {@code world.dat}'s {@code MATS}
 * record. The space is only ever extended: a material the world hasn't seen gets a free saved id. So reordering or
 * extending {@code terrain_materials.json} is safe, and columns that weren't rewritten this session still read
 * correctly. A saved name that no longer exists reads as the default material, with a warning. Immutable once built;
 * shared by the main and IO threads.
 */
public final class MaterialMapping {

    private static final Logger log = LoggerFactory.getLogger(MaterialMapping.class);

    /** Running id → saved id. */
    private final int[] toSaved = new int[256];

    /** Saved id → running id. */
    private final int[] toCurrent = new int[256];

    private MaterialMapping() {}

    /**
     * Builds the mapping and extends the saved names with any registry material the world hasn't seen.
     *
     * @param savedNames Saved id → name from the world's header. New materials are added to it.
     * @param defaultMaterial The running id that unknown saved materials read as.
     * */
    public static MaterialMapping create(Map<Integer, String> savedNames, TerrainMaterialRegistry registry,
                                         int defaultMaterial) {
        MaterialMapping mapping = new MaterialMapping();
        Arrays.fill(mapping.toCurrent, defaultMaterial);
        mapping.toCurrent[TerrainChunkData.AIR] = TerrainChunkData.AIR;

        Map<String, Integer> savedIds = new HashMap<>();
        for (Map.Entry<Integer, String> entry : savedNames.entrySet()) {
            savedIds.put(entry.getValue(), entry.getKey());
        }
        for (TerrainMaterial material : registry.all()) {
            Integer saved = savedIds.get(material.getName());
            if (saved == null) {
                saved = freeId(savedNames);
                savedNames.put(saved, material.getName());
                savedIds.put(material.getName(), saved);
            }
            mapping.toSaved[material.getId()] = saved;
            mapping.toCurrent[saved] = material.getId();
        }
        // Ids the registry doesn't have (there shouldn't be any) are saved as the default material.
        for (int id = 1; id < 256; id++) {
            if (registry.get(id) == null) {
                mapping.toSaved[id] = registry.get(defaultMaterial) != null ? mapping.toSaved[defaultMaterial] : 0;
            }
        }
        for (Map.Entry<Integer, String> entry : savedNames.entrySet()) {
            if (registry.all().stream().noneMatch(m -> m.getName().equals(entry.getValue()))) {
                log.warn("This world uses the material '{}', which no longer exists; it is shown as material {}",
                        entry.getValue(), defaultMaterial);
            }
        }
        return mapping;
    }

    private static int freeId(Map<Integer, String> savedNames) {
        for (int id = 1; id < 256; id++) {
            if (!savedNames.containsKey(id)) {
                return id;
            }
        }
        throw new IllegalStateException("A world can name at most 255 materials");
    }

    /**
     * @return Ids that are the same in both spaces: for tests and worlds without a registry.
     * */
    public static MaterialMapping identity() {
        MaterialMapping mapping = new MaterialMapping();
        for (int id = 0; id < 256; id++) {
            mapping.toSaved[id] = id;
            mapping.toCurrent[id] = id;
        }
        return mapping;
    }

    public int toSaved(int currentId) {
        return toSaved[currentId & 0xFF];
    }

    public int toCurrent(int savedId) {
        return toCurrent[savedId & 0xFF];
    }
}
