# Terrain flags

The combat engine reads a terrain flag word at a unit's position, the way the source game
reads a terrain cell. A world declares where each flag applies; the declarations add up.

| Flag | Bit | Effect |
| --- | --- | --- |
| `low_friction` | `0x0004` | Move coasts at 0.97 per source update instead of 0.9 (dash type 0, on the ground). |
| `low_gravity` | `0x0100` | Off the ground, Jump enters its air state; falling speed integrates at 0.2. |
| `flight` | `0x0400` | Jump stays in its air state (no landing) unless a scene object is below; the held curve uses `t*18`; released gravity is 0.002; falling speed integrates at 0.2; every press after the first unheld update is a second jump, without a limit. |
| `falling_space` | `0x0800` | Read by the boost terrain branch. |
| `reentry` | `0x1000` | Released gravity is 0.1; second jumps are unlimited. |

## Declaring flags

1. **Block tags** `capsulearena:<flag>_terrain`: the block at the position, below it, or on top
   of the column carries the flag.
2. **Dimension tags** `capsulearena:<flag>_maps` (dimension or dimension type): the whole
   dimension carries it.
3. **Terrain regions**: datapack registry entries in
   `data/<namespace>/capsulearena/terrain_region/<name>.json`, synced to clients:

   ```json
   {"dimension": "minecraft:overworld", "from": [0, -64, 0], "to": [63, 320, 63],
    "flags": ["flight"]}
   ```

   Both corners are inclusive; unknown or empty flag lists are refused. A cell bit the
   engine reads without a name is written as its single bit, such as `"0x0001"` (see
   [Environment adaptation](#environment-adaptation)).
4. **Code**: `SourceTerrainFlags.registerSource(id, (level, position) -> flags)` adds a
   `TerrainFlagSource`; `unregisterSource(id)` removes it. Sources run on both sides on every
   sample, so they must answer from world state both sides see, cheaply.

## Scene objects

The source game separates terrain from scene objects; standing on or just above an object
(within one block) keeps Jump in Ground on flight terrain. Blocks in
`capsulearena:scene_object_terrain` are objects; the tag ships empty, so every block is terrain
until a map tags its object blocks.

## Environment adaptation

Each unit's environment levels (`runtime/unit_environment.json`) change its move, dash and
motive levels on terrain cells as in the source game. When a unit's cell changes, except while
it charges or rushes, those levels return to the form's base, then:

| Cell bits | Effect |
| --- | --- |
| `0x0001`, `0x0002`, `0x0004`, `0x0008`, `0x0020`, `0x0080` (ground) | add the unit's ground delta |
| `0x0040`, `0x0100`, `0x0400` (space) | add the unit's space delta |
| `0x0800`, `0x1000` | move and dash become 0, and the unit shows the stopped-terrain effect |

The ground and space bits other than the named flags have no name; a terrain region declares
them by their bit. A transform re-adds the ground delta only on a cell that is exactly one
ground bit, and never the space delta.

## Water

Separately from the flag word, a unit can stand in water. The source game measures the depth
of a water volume overlapping the unit, from its surface down to the terrain under the unit:
below 60 source units (1.5 blocks) the water is shallow, otherwise deep. A unit in water adds
its environment level delta (`runtime/unit_environment.json`, shallow or deep) to its move,
dash and motive levels; quick step keeps its level. A hovering unit (dash type 1) stands on
the surface of shallow water and takes no delta there. Deep water puts a grounded unit in its
air state; in water a unit falls with the water gravity, and every form can dive. Entering
and leaving water play the unit's splash, and deep water its sound; Minecraft's own splash,
swim sounds, breath and drowning do not apply to units and their pilots.

Water is any fluid in the fluid tag `capsulearena:environment_water`, which holds all water
by default. Its surface is the top of the fluid column, and the depth is measured down to the
first block with a collision shape.
