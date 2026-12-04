// Per-material tables, indexed by material id. Requires MAX_TERRAIN_MATERIALS.

// x = top layer, y = side layer, z = texture repeats per world unit.
uniform vec4 terrain_materials[MAX_TERRAIN_MATERIALS];

// x = top displacement scale (world units), y = top mid level, z = side displacement scale, w = side mid level.
// Scales are 0 for texture sets without a displacement map.
uniform vec4 terrain_displacement[MAX_TERRAIN_MATERIALS];
