# Combat Content Protocol 0.31 — draft

## Tactical AI host profile

The `host_data` profile `combatcontent:tactical-ai/1` is an immutable capability
policy. Its `data` object has exactly these fields.

| Field | Domain |
|---|---|
| `difficulty` | `easy`, `medium`, `hard` |
| `targeting` | `nearest`, `opportunity` |
| `attackIntervalMs` | Integer 0–10000 |
| `memoryMs` | Integer 0–10000 |
| `strafeSwitchMs` | Integer 50–10000 |
| `jumpMs` | Integer 0–1500 |
| `jumpCooldownMs` | Integer from `jumpMs` to 10000 |
| `repathMs` | Integer 50–5000 |
| `maxLeadMs` | Integer 0–5000 |
| `boostReserve`, `retreatFraction` | Finite number 0–1 |
| `strafe`, `evade`, `jump`, `predict`, `transform` | Boolean |
| `specials` | `never`, `defensive`, `opportunity` |

The enclosing document and manifest retain the existing content identity and
SHA-256 contracts. Hosts qualify observed weapons and targets and submit the
chosen inputs to their own admitted action paths. This profile grants no damage,
resource or position write capability and contains no executable script.

## Map start poses and placement

A `combatcontent:map-start-poses/1` host-data document preserves one map's
ordinary arena start set in a common authored coordinate system. Its `slots`
list contains exactly twelve rows sorted by `slot` from 0 to 11. Each row
requires a finite float32 `position` and `direction` vector with three
components. Direction must have a horizontal component.

A separate `combatcontent:map-start-placement/1` host-data document binds
one set using `dimension` and `poses` content identifiers, a finite
three-component `origin` in Minecraft coordinates, and a positive
`unitsPerBlock`. Coordinates use the host's X, Y and Z basis. The host
scales the source position and adds the origin. It derives yaw and pitch
from the direction. One pack may contain unplaced pose sets for future
configuration. Placements must have distinct dimensions and reference pose
sets in the same hash-verified pack.

The Minecraft server reads the operator-selected `capsulearena.battleMapPacks`
path when a public round starts. The resulting binding is scoped to the
round. If a bound slot is unloaded, obstructed or outside the world border,
the warp does not pick an alternate slot. Rooms with no placement retain
their existing local warp behavior.

## Authored space map and placement

A `combatcontent:map-space/1` host-data document defines one space map with
a flat lower death plane. Its data has `floorY`, `terrainHalfX`, `terrainHalfZ`,
`playHalfX`, `playHalfZ`, `cellSize`, `columns`, `rows`, and
`terrainFlagsU32Le`. All dimensions use source map units. Play extents must
fit the terrain extents. Grid dimensions are positive truncated quotients of
the full terrain extents by the cell size. A map may supply up to 1048576 cells.
The flags are Base64-encoded, row-major little-endian unsigned 32-bit words.
Column zero is at negative X, row zero at positive Z. Sampling truncates the
cell index and clamps both axes. Unknown attribute bits remain available in the
raw sample.

A `combatcontent:map-space-placement/1` document references `space` in the
same pack. It gives the target `dimension`, the world-block `origin`, and the
positive `unitsPerBlock` factor. Use one space placement per dimension. AI
edges check the half-open play bounds, physical obstacle clearance, and the
lower plane. The server samples the exact authored cells for room actors.

## Map hazard volumes and placement

A `combatcontent:map-hazards/1` host-data document describes authored lethal
volumes in map coordinates. Its data has `zones`, a list of 1–256 records.
Each zone has `min` and `max`, both finite numeric arrays ordered X, Y, Z.
Every minimum must be strictly less than its maximum. The bounds describe the
resolved collision volume after authoring transforms have been applied.

A `combatcontent:map-hazards-placement/1` document references the hazard
document in the same pack with `hazards`. It provides `dimension`, a finite
three-axis `origin` in world blocks and a positive `unitsPerBlock`.
World coordinates equal `origin + authored / unitsPerBlock`. Use one
hazard placement per dimension in a pack. The converter validates these
documents through the existing prepared-map import.

## Map transport volumes and placement

A `combatcontent:map-transports/1` host-data document describes one map's
ordered `pads` array with 1 to 64 entries. Each pad has finite float32
three-component `position`, `direction`, `up`, and `halfExtents` vectors.
The half extents are positive. The direction and up lengths must be in
0.5–1.5, with an absolute normalized dot product of at most 0.02. The
positive `speed` is in source distance units per update (1–100), and
`duration` is in source updates (1–300).

A `combatcontent:map-transport-placement/1` document selects a `transports`
member in the same verified pack and binds it to a `dimension` with a
finite host-world `origin` and positive `unitsPerBlock`. The host scales
the positions and extents and adds the origin to the positions. Each
dimension has at most one transport placement. It may also have an
independent map-start placement.

The volume supplies an oriented overlap condition. An admitted actor's
displacement is resolved by the host's movement and contact owners on
each update. A route may forecast an endpoint. Its continuation depends
on the observed movement and landing.

## Script AI host profile

`combatcontent:script-ai/1` uses the same `host_data` manifest member.
The data object declares `vm` (`lua-5.0.3`), the callable `entrypoint`,
`callbacks` and `actorMethods` maps, `globals`, and an ordered `scripts` array.
Each script contains its logical `id`, the SHA-256 of its exact bytes and
`base64` encoded bytes. The package compiler preserves those bytes and the
declared initialization order. Bytecode must match the selected VM ABI.

Binding keys are Lua identifiers and values are semantic callback names
registered by the game host. A game host checks the complete declared binding
set before loading the program. Global values supply configuration and literal
constants. One match owns its VM and an actor table for each admitted actor life.
Actor methods receive the table as their first argument. The host resolves
authority from its own active dispatch context and admits actions against
current combat state.

An optional `globals.damageItems` object declares self-use item responses to
admitted enemy HP damage. It contains numeric `closeItem` and `focusItem` IDs,
a unique `closeRangeTypes` array of weapon range codes, and positive integer
`focusWindowSeconds`, `pendingSeconds` and `retrySeconds` in the match clock.
The focus response requires two distinct enemies within the declared window.
The close response has priority until the actor equips one legal item. The host
owns the per-match item choice, actual use weapon capacity and cooldown, mode
checks, action admission and use confirmation. The consumer may opt into this
policy in its selected difficulty. Omission preserves programs without it.

An optional `globals.unitLoadout` object supplies a one-based source `level`
(1–255) and optionally `parts`. The latter contains one `ranged` and one
`melee` preset, each with a positive `skillId` and `minimumSp` from 0 to
30,000. The host selects one preset from the initial weapon facts of each
bot life and routes admitted equipment through the existing skill consumers.
Equipment activation conditions such as health remain owned by the equipment
definition. Transforming within the same life does not select a second part.
A level alone initializes the source loadout with no optional part. The
level field does not prescribe stat scaling.

An optional nonempty `actorProfiles` array supplies the script roster. Each
entry declares a unique profile `id`, a unique host numeric `unitId`, a Lua
identifier `role`, and finite nonnegative `rangedAttackLength` and
`meleeAttackLength` in source-world units. The selected unit's profile is
bound at spawn and remains bound across forms and respawns. Its Lua actor
table carries `profileId` and `role`. Packages can use `role` to dispatch to
their loaded script functions. The `actor.getrangedattacklength`,
`actor.getmeleeattacklength`, and `actor.checkinattacklength` bindings need
profiles. The last binding resolves the target in the current match and
tests the three-dimensional root distance strictly below the configured
attack length. These length fields are used by script decisions.

An actor profile may also include an `attackCadence` object with the integer
fields `successionPauseUpdates` and `pulsePauseUpdates`. Both count ordered
source updates. Their ranges are 0–2147483647 and 0–2147483638, respectively.
A programme declaring `actor.setsuccessionattackflg` must supply cadence for
every actor profile. When both attack and succession are requested, the host
holds attack and reloads the succession pause. An ordinary request counts
down any remaining pause, then emits a pulse and reloads the pulse pause
plus the next combat random draw modulo ten. The movement controller can
temporarily retain the preceding output and pause. Releasing attack clears
the output and preserves the remaining pause. Each output goes through the
same attack admission rules as other actors.

The Minecraft host also exposes these bindings.

| Binding | Arguments after the method receiver | Result or effect |
|---|---|---|
| `actor.gethp`, `actor.getmaxhp` | None | Current or maximum HP in source units for the actor or a scene unit handle |
| `actor.checkhurt` | None | Reads and clears the recent received-hit flag. Remains true while the actor is held in a special hurt state |
| `actor.initaccdamage` | None | Clears the accumulated received packet damage for this actor life |
| `actor.checkaccdamage` | Integer threshold | Tests whether the accumulated signed packet damage strictly exceeds the threshold |
| `actor.rangedattacktest`, `actor.meleeattacktest` | Scene unit ID | Queries the loaded scene along the corresponding attack segment |
| `actor.unitenablehurt` | Scene unit ID | Tests ordinary opponent or special-capture-owner eligibility |
| `actor.getcommanderid`, `actor.setcommanderid` | None for the getter, integer scene ID for the setter | Reads or stores the actor's commander reference. Zero is the initial value for a new actor life |
| `actor.checkmove` | None | Tests whether the actor has an active movement goal or route, including changes staged by the current script update |
| `actor.clearactevent` | None | Clears the actor's scripted movement goals, jump requests and aim intent. The attack target and weapon controller keep their own state |
| `scene.searchlockplayer` | Active script actor's scene ID | The normal AI room scans pilots in scene order, choosing the nearest eligible target and the later scene ID at equal distance. A remaining NPC target can serve as a fallback. The selected scene ID goes through the weapon controller for actual lock admission |
| `scene.ourteamtargetsearch` | Active script actor handle | With two or more pilot seats, returns the nearest target already selected by an allied script actor within the caller's attack length. With one seat or no eligible claim it returns zero |
| `scene.searchlockonlyplayer` | Active script actor's scene ID | Selects the nearest eligible player-controlled opponent, or clears the script target when none is available. The separate combat controller still admits the actual target lock |
| `actor.initterrainrect` | Signed margin in source-world units | Captures the scene's horizontal bounds and expands them by the margin. A negative margin insets the rectangle |
| `actor.setterrainrectonoff` | Boolean | Enables or disables the captured rectangle for the actor's own movement |
| `actor.getnpcstate`, `actor.setnpcstate` | None for the getter, integer state for the setter | Reads or stores the per-life NPC state used by scene and script decisions |
| `actor.setboostgauge` | Integer gauge amount | Sets the active script actor's gauge after a successful script dispatch. The normal gauge consumer applies the current form's capacity and publishes the value |
| `actor.gettargetareapos` | Loaded target ID, direction, range in source-world units | Places an offset around the target using the normalized actor-to-target vector and the requested horizontal rotation. Zero range preserves the original actor-to-target distance |
| `actor.perceiveenemy` | Radius in source-world units | Returns the first live enemy in scene-ID order at strictly less than the three-dimensional radius, or zero. This query ignores terrain and excludes features 19, 21, and 35 plus the custom idle-stealth latch |
| `actor.shakemoveonoff` | Boolean | Enables or disables the actor's alternating lateral movement. A renewal consumes one combat random draw and holds its side for 20 through 39 source updates. The movement mode and ordinary action gates still apply. Disabling pauses the countdown |
| `actor.quickdash` | Boolean or zero/nonzero selector | Requests one lateral dash through the movement controller. Zero selects right and nonzero selects left. An active lateral dash keeps its ownership |
| `actor.setrotation_y_angle` | Relative degrees, duration in whole seconds | Requests a relative yaw turn. Zero duration applies the turn in one admitted source update. A positive duration applies 60 increments per second and clears the movement order at the last increment |
| `actor.rotationstop` | None | Cancels the pending yaw increments and preserves the heading reached so far |
| `actor.searchsafetyarea` | Active opponent's scene ID | Selects an eligible retreat point using the navigation mesh bound to this match and the actor's combat random stream |
| `actor.changeweapon` | Weapon slot | Requests a slot through the host weapon selection controller. Held scripted fire waits for that slot to be selected |
| `actor.setusemapweapon`, `actor.nowmapweaponuse` | Boolean for the setter, no arguments for the getter | Stores and reads a script flag on the NPC object. The getter sees writes within the current update. The weapon controller applies special selection, attack admission, resources and effect timing |
| `actor.setmoveshotpos` | Source-world target vector, optional travel direction | Requests a firing position from the bound map's candidate data. A map-free encounter uses the supplied target vector. The selected point uses ordinary route and collision admission |
| `actor.setmovetargetposrandom` | Optional direction | Requests a randomly sampled scene destination through the ordinary movement queue |

The directional position request accepts forward, backward, right and left
values 1 through 4. A missing or zero value uses forward. The positional
route owns the relative heading while the weapon's moving-fire and lock
rules determine whether a shot can use the current target during travel.
| `scene.arrivedhorizontal` | Scene unit ID, source-world position, threshold | Tests horizontal distance strictly below the threshold |
| `ai.randomvalue` | Nonzero integer divisor | Consumes one draw from the actor's combat random stream and returns its remainder |

The optional actor profile field `targetScanMode` carries the source scan mode.
A program binding `scene.searchlockplayer` supplies a value for each actor. The
normal AI room accepts mode 2 and scans the scene independently of terrain
occlusion. The weapon controller applies its own visibility and lock rules.

The optional `npcTargetAim` profile holds `rayMode` (0 through 3),
`maximumTurnDegrees`, `turnIncreaseDegrees` per source update, and a list of
`fixedHeadingWeapons` numeric weapon IDs.
A locked-target ray uses the current attack node and the target's scene
sphere. Modes 0 and 1 take the actor's horizontal heading and the target
elevation. Modes 2 and 3 use the vector to the target. The body turns toward
the target during eligible ordinary attack updates in modes 0 and 1. Each
update increases the turn budget to the authored maximum and clears it
when the target heading is reached. Fixed-heading weapons use the current
body heading.

The attack probes share a result and have separate 2,000 ms positive-result
recheck windows. An active attack can hold the result until it relinquishes
the controller. Target ID zero clears the result immediately. The host uses
the actor pose, the unit collision volumes, and loaded world colliders for
its observations.

In Minecraft the scene uses the match's configured rectangle, or the current
world border for an open-world match. An enabled rectangle bounds the actor's
horizontal movement endpoint. Movement still goes through collision and
platform contact. The setting is owned by the current actor life.

## Script navigation mesh

An AI pack may include one `combatcontent:navigation-mesh/1` host-data member.
Its `bounds` array holds minimum XYZ followed by maximum XYZ in map-local
source-world units. Its ordered `regions` array contains `center` and `corners`
coordinates along with an `enabled` flag. Three corners form one triangle.
Four corners form triangles 0/1/2 and 1/2/3.

`pathCosts` is a base64 string of little-endian float32 values. `clearPaths` is
a base64 string of packed bits in the same row-major order. Entry
`from * regionCount + to` describes directed passage or cost. Cost -1 denotes
an unreachable path. Bit zero denotes the first matrix entry and the unused
high bits of the final byte are zero.

An optional `neighbors` array provides an ordered, reciprocal list of region
indices for each region. A list contains no duplicate indices or links to its
own region. The order is preserved because the script's random stream selects
by index. A mesh without this field still supports the ranked search.

An optional `firingPositions` object provides map-local XYZ triples in `points`
and one ordered list of point indices per target region in `targets`. Each
target list has at most one entry per scene region. Preserve its order and
repeated references. The selector ranks proposals by directed path cost from
the actor, keeping the first proposal at each distinct cost. It then applies
the target distance, actor distance, and directed reachability checks. An
empty ranked list uses the target vector. If the ranked list has candidates
but none qualify, it uses the target region center. Script firing-position
queries on a bound mesh require this field. Navigation documents may use the
16 MiB protocol document limit to carry the ordered points and matrices.

A match binds the mesh's map-local origin to its world before spawning
scripted actors. Minecraft room packages place it using `globals.navigationPlacement`
in the accompanying script document. This object has a `dimension` resource ID
and an `origin` array of three world coordinates in Minecraft blocks. Opening
a room with a mesh requires placement in that room's actual dimension.
The ranked search resolves each participant's region through
the active map geometry. It ranks enabled candidate centers by height and
path cost from the opponent when the actor's region has direct passage. When
low-level candidates exist, the selection uses those below 20 source units.
The actor draws from the first three ranked points. The selected point is
only a movement request and uses the existing route and collision consumer.

When the ranked list is empty, the script can qualify an enabled neighbor at
most 700 source units above the actor's region. It retries rejected neighbors
in the same random stream, then returns the actor region center and consumes
the draw for that single result. A mesh without an eligible neighbor uses
the scene point sampler.

When a participant cannot be located in the mesh, the scene supplies a random
point. The original region draw selects from all but the last region. Without
a mesh, the actor draws X, Y and Z independently, using `500 - random % 1000`
in source-world units and clamping X/Z to the scene limits shifted by 500
units. A random movement request checks up to 30 samples for a connected
destination and uses the last sampled point if none connects. The ground
movement consumer still owns travel height, collision and admission.

In Minecraft, the server operator can select a local executable pack per
difficulty using `capsulearena.ai.script.easy`, `capsulearena.ai.script.medium`
or `capsulearena.ai.script.hard`. The selected VM stays with the match until it
closes. Bytes and bindings are validated at admission. Script decisions run at
the existing three combat updates in each server tick. Use operator-controlled
content for native VM execution. For a program with actor profiles, practice
rooms require the full declared roster's unit and form banks before starting.
Additional unit and form banks can be contributed as table fragments to
`runtime/room_unit_banks.json`. Its root contains `schemaVersion` (1) and
`banks`, an object keyed by the numeric unit ID as a string. Rows supply
`gradeByteRaw`, `costWordRaw`, `starByteRaw`, and `baseHpRaw` as integers
to the regular room lifecycle. Conflicting definitions for the same unit
are refused. Form links come from the loaded unit definitions.
Rows may mark a packed unit `roomOnly` with a Boolean. Such actors retain
their regular combat and client presentation definitions. The world
catalogue and creative spawn-egg registry exclude them.

## 1. Purpose and conformance

This is an authoring/interchange contract, NOT a wire protocol for gameplay
networking. Conversion may target this format, but the runtime must not require
the input application's filenames, table IDs, memory offsets or instructions.
Different original tools/formats must be able to produce the same contract.

Implemented now: `combat-pack`, `combat-model`, `combat-animation` and
`combat-presentation`, `combat-pose`, `combat-action`, `combat-weapon`, `combat-actor`, `combat-assembly`, `combat-form-set`, `combat-reaction`, `combat-model-effect`, `combat-feedback-cue`, binary CCAU audio version1 and CCTX texture version1, plus external `combat-skin` v1 and `combat-morph` v1 members; model required feature `rigid_mesh`.
A conforming reader MUST reject unsupported versions,
required features, member kinds and fields; it MUST NOT guess a replacement
animation, model, material or coordinate system. Unknown functionality is an
explicit conversion error, not a successful approximate import.

These are experimental documents. An incompatible revision requires a version
change; neither the draft number nor file extension is a stable release promise.

## 2. Encoding and identities

- UTF-8 without BOM; one strict JSON object, duplicate keys forbidden. Comments,
  trailing data and nonfinite numbers are forbidden. JSON numbers are numbers,
  never numeric strings. Case matters.
- Scalar geometry values are finite IEEE-754 binary32. Decode decimal directly
  to binary32, nearest representable value; encode a round-tripping decimal.
  Signed zero and subnormal values are retained by the reference codec.
- Logical content IDs are `namespace:path/segment`, lowercase ASCII letters,
  digits, `_`, `-` and `.`. Path segments `.` and `..` are forbidden. IDs identify
  content, not files or fetch locations. Maximum ID length: 256 characters.
- Local node/material/mesh/socket names are lowercase `[a-z0-9_.-]`, 1–128
  characters. Each collection has its own unique-name scope.
- Arrays preserve author-declared order. A consumer MUST NOT reorder the node
  bank, material references, triangle indices or later action events implicitly.

## 3. Folder package

The caller explicitly selects a directory containing `pack.json`:

```json
{
  "format": "combat-pack",
  "version": 1,
  "id": "example:training",
  "license": "LicenseRef-Private-Original-Example",
  "entries": [
    {
      "id": "example:probe",
      "kind": "model",
      "path": "models/probe.cmodel.json",
      "sha256": "<64 lowercase hex characters of the exact member bytes>"
    }
  ]
}
```

All displayed fields are required. `license` is a nonblank declaration of up to
256 characters, NOT an automatically verified license grant. The placeholder
digest above is illustrative and intentionally NOT accepted by the reader.

Member paths use lowercase portable segments separated by `/`, maximum 256
characters. Absolute paths, drive prefixes, URLs, backslashes, empty segments,
`.`/`..`, trailing-dot segments, Windows device basenames and duplicate member
paths/IDs are rejected. Resolved members MUST stay
within the selected real directory, including link/junction resolution.

Allowed member kinds are `model`, `model_rig`, `animation`, `animation_rig`,
`presentation`, `hud`, `ribbon_trail`, `material_program`, `skin`, `morph`,
`pose`, `texture`, `action`, `weapon`, `actor`, `assembly`, `form_set`,
`reaction`, `model_effect`, `audio`, `feedback_cue`, `unit`, `table_fragment`,
`host_data`, `mesh_data`, `presentation_program` and `media_index`. A `media_index`
member is a host-data document naming which members serve each media name; a
reader loads it at startup and reads the members it names only when that media
is first used. Older readers
that support only models MUST reject rather than partially accept newer packs.
Manifest/document identity MUST agree. Hashes cover exact bytes before parsing.
Reading, hashing and parsing use the same byte snapshot. The loader returns
only after ALL declared members pass. It does not install content in game state.
Opaque unrelated files in the directory are never scanned or automatically run.

Reference reader budgets: manifest 256 KiB; 1–256 total entries; each JSON
document 16 MiB, depth 48, one million JSON values; texture at most16MiB+278bytes;
total member bytes 64 MiB.
The directory is an explicit trusted caller selection, not a hostile concurrent
filesystem sandbox. Atomic publication/versioned directories are recommended;
the reader does not provide a secure-directory-handle race-proof sandbox.

An archive transport and unbounded filesystem discovery are NOT implemented.

## 4. Model document

Required root fields:

| Field | Meaning |
|---|---|
| `format` | literal `combat-model` |
| `version` | exact integer `1` |
| `id` | logical content ID matching the manifest |
| `requiredFeatures` | exactly `["rigid_mesh"]` in this increment |
| `nodes` | ordered hierarchy of local affine transforms |
| `materials` | named visual surface definitions |
| `meshes` | rigid triangle groups, each bound to one node/material |
| `sockets` | named attachment frames bound to existing nodes; can be empty |

Use `src/test/resources/original-probe.cmodel.json` as the complete accepted
example. Nodes/materials/meshes each contain 1–4096 entries, sockets 0–4096.
Total model vertices <=100,000, each mesh index count <=300,000 and divisible by3.

### Coordinates and transforms

The canonical basis is right-handed, +Y up, +Z forward, +X lateral. Length is
in host-world blocks, angles in radians. The format has no hidden global source
scale. An exporter MUST explicitly convert units, basis, normals, winding and
animation coordinate data at the boundary. Camera yaw/input conventions are
separate from the model basis.

Matrices are 16 binary32 values, COLUMN-MAJOR, operating on COLUMN vectors:
`world(node) = world(parent) * localMatrix(node)`; a root's world matrix is its
local matrix. Matrix translation is at elements12/13/14. The last row is
`[0,0,0,1]`; the3x3linear part MUST be nonsingular. Affine scale/shear/reflection
is representable; this is not a TRS-only hidden decomposition. Consumers use
inverse-transpose normals and correct winding for a negative world determinant.
Renderer conformance for this rule is a future gate, NOT proved by parsing.

Each node requires `id`, `parent` (another node ID or explicit null),
`localMatrix`. Multiple roots and non-topological list order are allowed.
All parent references must exist, and cycles are forbidden. No name-based
fallback to a different node is permitted.

### Materials

Each material requires `id`, `texture` (logical ID or explicit null), `color`
(linear RGBA), `emissive` (linear nonnegative RGB), `alphaMode`, `alphaCutoff`,
and `doubleSided`. Color/cutoff are in[0,1]; emissive may exceed1forHDR.

Alpha modes are `opaque`, `mask`, `blend` and `additive`; no engine/source numeric
enums cross this boundary. Texture RGB is sRGB, alpha is linear and straight,
not premultiplied. Unlit reference surface RGB is
`encodeSrgb(clamp(decodeSrgb(textureRGB)*colorRGB+emissive,0,1))`; null texture
uses linear white. Sampling decodes RGB BEFORE linear filtering. Alpha is
`colorA*textureA`, except opaque forces1. Mask discards strictly below cutoff.
Blend RGB is `srcRGB*srcA+dstRGB*(1-srcA)`; alpha is `srcA+dstA*(1-srcA)`.
Additive RGB is `srcRGB*srcA+dstRGB`, alpha is `srcA+dstA`, clamped by the LDR
target. These reference blends operate on encoded target RGB, matching the
explicit host adapter; they are not a linear-HDR composition claim.

Opaque/mask write depth; translucent surfaces do not. Reference preview can
explicitly disable depth, and sorting is opaque first then translucent groups
by center distance, NOT per-triangle OIT. Lighting, normal maps, ambient/specular
and original-game material parity are outside this unlit reference contract.
Every nonnull texture MUST resolve in the fully linked pack; no white/missing
texture fallback. Solid materials and older packs remain supported.

### CCTX texture document

Binary little-endian layout: ASCII `CCTX`(4bytes), uint32 version=1, uint32width,
uint32height, uint8filter(0nearest/1linear), uint8wrapU(0clamp/1repeat), uint8wrapV,
uint8colorSpace=1(sRGB RGB +linearA), uint16IDByteLength, ASCII logical contentID,
then exactly `width*height*4` RGBA8bytes. No padding, mipmaps, URLs or trailing
bytes. Width/height1..4096, totalpixels<=4,194,304, ID1..256bytes and must satisfy
section2. The manifest ID must equal the embedded ID. Rows run v=0 to v=1 with
row0 at v=0; no hidden image flip, color multiplication or premultiplication.
Clamp means CLAMP_TO_EDGE; repeat wraps each axis independently.

The protocol codec uses only the byte snapshot, not PNG/JPEG/DDS libraries.
Image decoding belongs in an external importer with source/decoder/output hashes.
The reference host allocates sRGB textures and owns one closeable generation per
explicit pack load; allocation failure, a missing member or a closed generation
is an error. Callers close it on unload/replacement, not leak a global asset cache.

### Geometry and sockets

Each mesh requires `id`, `node`, `material`, `vertices` and `indices`. A vertex
is `[px,py,pz,nx,ny,nz,u,v]`, with unit normal (squared-length tolerance0.001).
Indices are exact nonnegative int32 into that mesh's vertex list; triangle front
normal follows `(p1-p0) cross (p2-p0)`. Vertex duplication atUVseams is allowed.
Each mesh has one material: exporters split source material ranges explicitly.
No vertex/index/material-group layouts from another format are assumed.

Each socket requires `id`, `node`, `localMatrix`.
`socketWorld = nodeWorld * socketLocal`. These can represent muzzles, thrusters,
weapon mounts and effect origins. Their semantic role is assigned by a later
presentation binding, NOT guessed from an original bone name.

## 5. Animation document and playback contract

Required root fields: `format`=`combat-animation`, `version`=1, `id`, `model`
(logical modelID), `ticksPerSecond`(1..48000), `duration`(1..10,000,000 authored
ticks), `tracks`, `markers`. See the complete articulated-probe example.

Each track requires `node`, `interpolation`, `keys`. Each key requires exact
integer `tick`, finite `translation`XYZ, unit-quaternion `rotation`XYZW and
nonsingular `scale`XYZ. Keys are strictly increasing, begin at0and do not exceed
clipduration. Each node has at most one track. Budgets:4096tracks,100,000totalkeys.
The keyTRS REPLACES that node's local bind matrix; unanimated nodes retain their
full affine bind matrix. No decomposing sheared source matrices by guesswork.

`step` selects the last reached key. `linear_trs` interpolates translation and
scale linearly, rotation by normalized shortest-pathSLERP(nlerp near parallel).
The local matrix is T*R*S; world/socket composition uses section4. Consecutive
linear scales cannot change sign because that crosses a singular transform.
The last key holds untilclipduration. Sampling is caller-selected and never
implicitly starts an action, consumes an event or advances gameplay time.

Markers require `tick` and logical `event`ID, are ordered by tick, and preserve
list order for same-time declarations. They do NOT execute damage, scripts,
effects or sounds by themselves. Marker budget4096;domain0..duration inclusive.

Binary form. An `animation` member may instead hold the same document in its
binary encoding, recognised by its first four bytes `CCAN`; readers decode both
to the same document and apply the same validation. Big-endian layout: `CCAN`,
int32 version=1, string id, string model, int32 ticksPerSecond, int32 duration,
uint8 flag + binary32 exactDuration when the flag is 1, then four counted lists:
tracks (string node, string interpolation, keys: int32 tick + floats translation,
rotation, scale), markers (int32 tick, string event), interval tracks (string node,
string mode, floats matrix, spans scale, rotation, translation; a span is int32
start, int32 end, floats values) and component tracks (string node, floats
translation, rotation, scale, channels: string path, string interpolation, keys:
binary32 time + floats value, inTangent, outTangent). A list is an int32 count then
its items; floats are an int32 count then binary32 values stored by their exact
bits (signed zero included); a string is a uint16 byte length then strict UTF-8.
Trailing bytes, out-of-budget counts and truncation are refused. Size limit as for
the JSON form. Use it for bulk curve data; the JSON form stays the reference.

The reference player admits an explicit ACTION identity independently of the
clip filename. Restart creates a new epoch and emits tick0markers once. Retain
is legal only for the same action/clip content/loop mode and preserves time;
it may update the finite nonnegative rate(0pauses). A new action using the SAME
clip MUST explicitly restart. Stop retires the action and no terminal event is
invented. Seconds are converted with the clip's tickrate, not MinecraftTPS.

Advance emits markers in(oldTime,newTime]. Nonlooping playback clamps to the
endpoint and holds; further advances emit nothing. Looping playback wraps its
sampled time, but keeps eventcycle identity: a durationmarker of cycleN precedes
the tick0marker of cycleN+1at the same boundary. Identity is(epoch,cycle,ordinal).
One advance exceeding1024cycles or4096events fails BEFORE committing cursor
time; a caller must split legitimately large steps. No missed-event fallback.

## 6. Presentation document and linking

Required root fields: `format`=`combat-presentation`, `version`=1, `id`, `model`,
`sockets` and `actions`. Socket map keys are semantic role names, values exact
model socket IDs. Each action requires `id`(local name), `animation`(logicalID),
`loop` and `hiddenMeshes`(unique exact mesh IDs). Each lookup must resolve;
unknown action, missing clip/model/node/mesh/socket is an error, not a fallback.
Apply the active action's complete visibility policy, never accumulate hidden
or visible state from a prior action. Budgets4096roles/actions/hidden entries.

Folder linking is independent of manifest order and validates all cross-file
identities before returning a pack. Models, clips and presentations remain
separate immutable definitions. Runtime playback, socket role consumers and
framebuffer caches own distinct per-instance/action/generation state.

Host seat role (Minecraft adapter): when the active assembly's presentation maps
the semantic role `pilot.seat`, the controlling passenger is attached at that
socket's BIND-POSE model position, rotated with the actor yaw. It is not sampled
from the playing animation, adds no clock and changes no collider, camera mode or
input. Presentations without the role keep the host's previous top-of-collider
passenger point unchanged.

## 7. Separate contracts still incomplete

- Source-format retarget policy and model-provider activation/retention across
  live gameplay. External skin/morph documents, v2 phase-weight tracks and the
  reference unlit renderer are implemented;
  this does not imply every source rig or material backend.
- Action: prepare/active/recovery phases, marker-driven collision, continuous
  projectile cadence, root motion, ammo/energy and cancel/terminal policies.
- Forms: directed transitions, intermediate animation, per-form weapons and
  resource carry/reset rules. No assumption of exactly two reciprocal forms.
- Effects/audio: materials, emitter/trail/mesh geometry, spatial/lifetime clocks,
  persistent/action/contact ownership and event identities.
- Camera, adaptiveHUDand screen-space effects. Data never changes hardware input.
- Pack linking/network: authoritative gameplay definitions, matching client
  assets, versions/digests, generation-safe reload and bounded runtime budgets.

These contracts will be admitted one at a time with original fixtures and a
compatibility report. A `model` file alone never claims to contain these systems.

## 7a. Explicit static affine pose

Required root fields: `format`=`combat-pose`, `version`=1, `id`, `model` (logical
model ID), `space` (`local` or `model`) and `nodes`. Each node requires `node`
(exact local node ID) and `matrix` (section4 nonsingular column-major affine).
Every model node MUST occur exactly once; duplicate, missing or unknown nodes
and a wrong model ID are errors. Up to4096 nodes. Declaration order is retained
by the codec; complete linking is independent of manifest order.

In `local` space each matrix maps node to parent and the hierarchy composes it
normally. In `model` space each matrix maps node directly to model coordinates;
DO NOT multiply its parent again. Model space is NOT the host's world space.
The instance root transform remains a separate host/caller input. In both spaces
sockets use the resulting node-to-model matrix times socket-local matrix.
Full affine shear/reflection is preserved without a TRS decomposition/inversion.

A pose is immutable static content, not a clip/timebase, action instance,
movement root, skinning palette, source script or transition. It neither chooses
itself as a default nor changes `model.nodes[].localMatrix`. Existing animation
sampling still uses the model local hierarchy for unanimated nodes; a static
pose is NOT silently installed as that animation's base. Selection/lifecycle is
an explicit caller responsibility. No named pose order implies gameplay order.

This allows stored/static and animation/hierarchy information to coexist without
overwriting either. It does not claim when an original application selects each
state, or that its animation/material/visibility behavior has been converted.
See `poses/local.cpose.json` and `poses/model.cpose.json` in the articulated pack.

## 7b. Read-only projection of an existing action cursor

This reference API does not add a document kind or a clock. A caller supplies
an immutable `Cursor(semanticContentId, epoch, position, extent)` from its
EXISTING action owner: epoch>=0, finite0<=position<=extent, finiteextent>=0.
Extent0 requires position0 and represents a static single-frame owner.
The semantic-ID -> presentation action mapping is explicit caller content;
every mapped action must exist, and an unmapped input is an error, not fallback.

Projection maps the inclusive owner domain to the authored clip domain:
`clipTick = position * clip.duration / extent`, or0whenextent0. Implementation
avoids intermediate overflow and retains the inclusive endpoint. It does NOT
advance, normalize/wrap, predict, rewind or mutate the owner. The owner decides
loop/pause/restart/terminal behavior; presentation `loop` does not override it.
Epoch identifies action instances even when clip filenames match.

One immutable frame contains the selected clip/tick/action/owner identity,
complete pose, complete mesh-hide policy and semantic socket matrices derived
from THAT pose. Sampling twice must be idempotent. It emits no markers, damage,
sound, effects or gameplay commands. A host world-socket view applies the SAME
instance rotation/position and generation/frame identity; reading it is not a
second sampler or event clock. Conversion of original animation semantics and
actual weapon/effect consumers is a distinct migration obligation.

## 8. Converter and rights boundary

Original-application decoding belongs to a separate tool/plugin. It resolves
its own format/layout/versions and outputs only documented generic constructs.
Conversion reports preserve input identity, conversion parameters, unmapped
fields and losses privately or under appropriate authorization. The runtime
does not execute source scripts/native binaries or fetch missing assets.

Renaming/re-encoding is not a means of hiding content origin, establishing
independent authorship, obtaining permission, or discarding copyright notices.
The specification can be implemented for wholly original content. Release
review of code, converters, resources and their history is a separate decision.

## 9. Sampled action document (`action` pack member)

`format` is `combat-action`, exact integer `version` is1. Required fields are
`id`, nonnegative int32 `terminalFrame`, `timing` and ordered `controls`.
Timing has positive finite binary32 `secondsPerStep`, positive finite binary64
`framesPerSecond` and int32 `counterPeriod>=2`. Their frame quantum must be
representable/finite/positive. No default game update rate or counter width exists.
Terminal is inclusive and denotes a non-wrapping single action, not an actor state.

Controls number0..65536 and have nonnegative int32 `frame`/`ordinal`. They are
strictly ordered by frame then ordinal, unique within each frame; unreached
declarations beyond terminal remain legal. Exactly three closed variant shapes:

- `kind=rate`: fields `kind,frame,ordinal,value`; positive finite binary32 value.
- `kind=gate`: fields `kind,frame,ordinal,steps,suspend`; int32 steps in
  `[0,counterPeriod)` and boolean suspend. Zero cannot suspend; it cancels the
  scheduled restore without writing a rate.
- `kind=signal`: fields `kind,frame,ordinal,event,parameters`; event is a logical
  content ID, parameters an object of0..64local-name keys/finite binary32 values.
  Parameter names are sorted when encoding. Signed zero/subnormal values survive.

Whole frame advance precedes gate expiry and ordered control application. Rate
writes affect the following advance. Signals are inert data, not native opcodes,
script execution, network messages, damage or permission to dispatch twice. The
caller declares event handlers/units and binds the action to an actor/animation.
The protocol does NOT guess an event's meaning from its ID/parameter names.

`action` members are hashed/identity-checked like other local members. An action-
only pack is legal and needs no model. This document adds no model/animation/
presentation reference or implicit action selection. It is not a complete actor,
form/status/weapon profile, retained multi-slot clock or gameplay wire protocol.
Older protocol readers reject the new kind; existing model/texture/pose/animation
document versions and their behavior are unchanged. The runtime bridge is separate
from this format library; see the sampled-clock contract in the combat kernel.

## 13. Common weapon parameters (`combat-weapon` v1)

Required fields: `format,version,id,damage,reachBlocks,capacity,secondsPerStep,
cooldownSteps,chainLength,recovery`. Complete original example:
`examples/weapon-training`. A weapon-only pack needs no model/action/original file.
All fields and enum spellings are strict. Damage and reach are nonnegative finite
binary32; reach uses host-world blocks. Damage is a common parameter, NOT final
HP loss: explicitly bound delivery/damage/reaction/stat handlers still apply.
Capacity is nonnegative int32, zero means unbounded. Seconds/step is positive
finite binary64; cooldown is nonnegative int32 steps with finite duration product.
Chain length is1..1024. Hosts must reject unsupported time/chain domains, not
silently round or clamp external inputs.

Required recovery fields: `mode,threshold,updatesPerStep,overflow,full`. Mode is
NONE/PER_ROUND/EMPTY_MAGAZINE; threshold is nonnegative finite binary32;
updates/step is1..1024. Counter increment/accumulator share the author's declared
counter unit. Each ordered subupdate restores one round at threshold (PER_ROUND),
or advances only while empty then restores the whole pool (EMPTY_MAGAZINE).
DISCARD overflow resets at crossing, at most one recovery per subupdate. CARRY
repeatedly subtracts a positive threshold and requires PER_ROUND and full=CLEAR.
KEEP retains the full-magazine accumulator; CLEAR zeros it. NONE has exactly
threshold0, updates1, DISCARD/KEEP. A zero DISCARD threshold is valid.

No delivery/action handler, hit confirmation, aim, actor installation or network
agreement is implied. Consumption/admission/inhibition/refill remain caller-owned.
This is not a complete playable actor/weapon/form contract. Private compatibility
packet-damage/delivery/admission bindings must not be described as generic rules.

## 14. Common actor-form inputs (`combat-actor` v1)

Required fields: `format,version,id,maximumHealth,attack,defense,motion,weapons`.
The complete original `examples/actor-training` pack has one actor and one weapon;
no original model/table/action/filename is needed. An unarmed actor may have an
empty weapons object. Named weapon keys use local-name syntax; values are logical
weapon IDs. All references must resolve in the selected pack, at most64names.
The loader refuses the whole pack on a missing member/hash/identity or unsupported
field/version. Collections are immutable; order is canonical by name on encode.

Maximum health is positive finite binary32; attack/defense are nonnegative int32
BASE parameters, not final HP damage or inferred affinity/type. Host-specific
modifiers, admission and value domains must remain explicit outside this document.

Required motion fields: `secondsPerStep,runBlocksPerStep,boostBlocksPerStep,
sideStepBlocksPerStep,animationRate,boostCapacity,boostRegenerationPerSecond,
boostDrainPerSecond`. Step time is positive finite binary64; animation rate is
positive finite binary32; other fields are nonnegative finite binary32. Distances
use velocity-contribution units of host-world blocks PER DECLARED STEP, not copied
original units or implicitly divided/multiplied by a game rate. They are NOT
terminal speed or final distance travelled per step. A host must explicitly bind
its inertia/response/subupdate dynamics; this document alone cannot turn an
input magnitude into a displacement. Regeneration/drain use
resource units/second. Animation rate is dimensionless and independent of speed.
These are application-point/resolved motion inputs; modifier stacks that produce
them, interpolation, vertical physics and animation/state clocks are NOT inferred.
Hosts reject unsupported time/value domains rather than silently clamping them.

This experimental member describes ONE form's common chassis/loadout inputs,
NOT a complete playable actor assembly. It declares no model/presentation/action
binding, directed form graph, damage/delivery/AI handler, status, spawn/recipe,
networking or persistence format. Those remain separate required capabilities.
The current private host's canonical per-form behavior-binding snapshot is private
adaptation, not part of this public-facing protocol. No source-number default,
automatic handler execution or asset/conversion-rights claim follows from loading.

## 15. Explicit assembly (`combat-assembly` v1)

Required fields: `format,version,id,actor,presentation,locomotion,idle,moving,
boost,defaultWeapon,weapons`. Complete original example: `examples/workshop`.
Actor/presentation/action/model/muzzle/node/mesh references must resolve before
the pack is returned. Named weapon roles match the actor's complete loadout.
Unknown kinds/fields/versions fail; handler IDs are inert logical declarations,
not Java/script names or permission to execute. The HOST resolves registered
delivery/damage consumers and rejects unavailable capabilities before install.

Locomotion declares substeps1..16, binary64 retention in[0,1), coasting retention
in[0,1], finite binary32 backwardScale in[0,1], nonnegative gravity/jumpImpulse/
boostEntryCost, positive collider width/height<=64blocks. Gravity uses blocks per
declared-step squared; jump impulse uses blocks/step; entry cost is resource units.
No original coefficient, counter cadence, unit scale or source-number default is
implicit. Public motion values remain inputs to this explicit dynamics binding.

Each weapon declares `role,action,pose,nodes,muzzle,signal,handler,damageRule,
projectileModel,projectileSpeed,lifetimeSteps,hiddenMeshes`. Nodes and hidden
mesh names are unique; nodes nonempty, each collection<=4096. Lifetime1..12000;
speed finite nonnegative blocks/step. Projectile model is an explicit model ID
or null, never a filename/fallback. Pose names refer to presentation actions,
muzzle is a declared semantic socket, signal is a declared action event. Role
order defines equipped indices. Explicit default is one declared role, or empty
only for an unarmed assembly. Common reader allows up to64roles; hosts may reject
smaller unsupported domains without silently clamping.

PoseSampler.sampleLayers applies explicitly ordered local-node masks. Unowned
tracks are not applied. One final hierarchy/socket composition follows, so actual
geometry and muzzle consumers share one pose. Layering never advances gameplay.
Animation markers and action signals remain distinct; no duplicate delivery is
inferred. Standard runtime currently rejects animation markers without consumers.

The selected in-memory/classpath transport uses the SAME manifest/hash/budget/
identity reader as a directory. Each selected byte member is cloned once before
hash/parse; unrelated members are ignored, never discovered or executed. Neither
transport installs entities or fetches remote assets. A package license remains
only metadata; no source/native parity or redistribution permission is implied.

## 16. Directed forms (`combat-form-set` v1/v2/v3; manifest kind `form_set`)

Required fields: `format,version,id,initial,forms,edges,pools,vitals`. Forms is a
nonempty map of local names to assembly IDs, maximum64. Initial names one member.
Each assembly resolves normally, including its own model/pose/loadout/motion.
There is no implicit inverse, MA/MS flag, shared filename or source-number rule.

Each edge requires `id,from,to,trigger,visual,pose,clock,commit,initialRate,
coastingRetention`. Local names obey the normal naming contract. At most256edges;
edge IDs and `(from,trigger)` pairs are unique. From/to exist and differ. Visual
is explicitly either from or to: it identifies the LATCHED assembly whose
nonloop presentation pose is sampled throughout this edge, independent from the
committed form. Clock references an action document. Commit is exactlyENTRYor
RELEASE. Initial rate is positive finite binary32; retention is binary64in[0,1].
V1 has exactly the fields above and means one clock advance per host step. V2
additionally REQUIRES integer `clockAdvancesPerStep` on EVERY edge, in[1,16].
Unknown fields remain errors. The encoder emits v1 unchanged when every edge has
cadence1; otherwise it emits v2 with explicit counts. V2 with all counts1 may
therefore normalize to v1 on encoding without changing its meaning.

V3 additionally REQUIRES `admission` on every edge: exactly `{ "all": [...] }`,
maximum16ordered clauses. Empty all means unrestricted; clauses are conjoined
with short-circuit evaluation, not a priority table or executable script.
Each clause has exactly the listed fields:

| kind | Other required fields | Meaning |
|---|---|---|
| `disabled` | none | Always refuse |
| `health_percent_below` | integer `percent` in[0,100] | Truncated binary32 health percentage is strictly below threshold |
| `magazine_full` | local `form,weapon` names | Enabled named magazine ammo equals capacity, including explicit0==0 |
| `magazine_at_least` | local `form,weapon`; integer `amount` in[0,1000000] | Enabled named magazine ammo is at least amount |

Magazine form/weapon names must resolve to an assembly weapon role in THIS graph
before installation; absent form/weapon/consumer is an error, not a fallback to
the active or first weapon. Predicate evaluation reads authoritative facts only;
missing facts refuse, and no resource is consumed/refilled, no clock advances,
and no form/epoch mutation occurs on refusal. Vitals are explicit finite binary32
health and positive finite binary32 maximum, NOT necessarily the model's size or
a client-supplied value. The health expression is precisely Java21
`(int)(max(0f,health) * 100f / maximum)` with binary32 multiplication/division,
followed by truncation toward zero and Java saturation on overflow. Do not
substitute a binary64 ratio, rounding or an extra max-health clamp.

Encoder uses v3 iff any edge has nonempty admission, otherwise the unchanged
v1/v2 rule applies. V3 always writes cadence and admission on every edge; older
versions reject these extra fields. Resource facts require0<=ammo<=capacity and
nonnegative capacities. A zero-capacity equality is literal, not an inferred
infinite-ammo/refill rule. Costs, skill/status/readiness/notification admission
and trusted fact transport remain explicit host policies outside this contract.

Required pool policy `form_local_tick_all` means separate persistent magazines,
recovery accumulators and cooldowns for every form, with all declared slots
advanced once each host step even while parked. Switching selects the existing
target pool and its assembly default weapon, never constructs/refills a pool.
Required vitals policy `preserve_absolute_clamp` preserves absolute HP/gauge,
clamps them to the target maxima on commit, never ratio-heals/refills. The standard
controller holds gauge (no regeneration/drain) while the transition is active.
Other policy strings are unsupported, not approximated.

The standard0.3runtime supports at most16forms and0.05s/host-step. Each edge's
action `secondsPerStep` must equal the binary32 rounding of the actor host time
divided by its declared cadence. Each host step performs the declared number of
ORDERED sampled advances, stopping at terminal; it never replaces them with one
multiplied frame delta. A rate change applies to subsequent advances, including
those within the same host step. Rate-only clocks must finish within12000HOST
steps. Signals/gates require
additional consumers and are refused here. Request requires no active attack,
no other transition and an explicit outgoing edge for that trigger; repeats have
no effect. ENTRYcommits before clock frame0; RELEASEcommits at release, including
interruption/stop, with no inferred rollback. Pose uses the same sampled clock;
render interpolation cannot commit or advance it.
Interpolation projects `partialHostStep * clockAdvancesPerStep` using the same
clock kernel, with a finite partial in[0,1], and never dispatches instructions.

During the edge, input selection/fire/boost/jump/directional acceleration are
locked. Existing horizontal momentum coasts under declared retention using the
active form's substeps; ordinary explicit gravity remains active. Target control
is admitted on the following step. Resource clocks advance before this branch.
This standard controller coasts first, then advances the form clock group; the
cadence field alone does not express arbitrary motion/clock interleaving.
One controller owns shared motion/gauge/action/form state; parked banks contain
only resource records. Host owns HP, collider change, admission and authoritative
input/network/persistence. A projectile freezes its birth assembly/weapon/epoch,
not whichever form its owner later selects. None of this implies a converted
original form graph, native skinning/animation or source-complete status policy.

## 17. Explicit inputs and durable catalogue metadata (draft0.13)

PackInput selects directory, caller-declared members/provider or a unique
classpath asset prefix. All paths feed the SAME FolderPack parser/binder and
retain its256-member/64MiBpack and per-document/texture budgets. Reads are cloned,
bounded and checked against the declared SHA-256 before use. Only declared
members are selected; no scripts, URL discovery or filename-based behavior.
Directory containment and byte/hash checks remain the previous loader policy.
Canonical reconstruction is offered only for hash-exact programmatic documents;
noncanonical source spelling/whitespace must use exact selected/provider bytes.
The catalogue never re-encodes art to pretend it has the original member hash.

`combat-content-catalog` v1 has exactly `format,version,current,defaultProgram`.
Current is a map of content program IDs to lowercase64hexgeneration digests,
maximum16384programs. Default is a current member ID or empty string for none.
This is functional active/default selection metadata, not a reverse-engineering
index or an execution owner. Generation identity is SHA256 of canonical
PackManifest.encode, preserving the prior host's digest calculation. Member
identity is the manifest's hash of its EXACT raw bytes.

`combat-content-bootstrap` v1 has exactly `format,version,bundled,folders,
defaultProgram,defaultPolicy`. Bundled contains explicit asset prefixes below
`assets/`, ending `/`, without relative segments. Folders contains portable
`[a-z0-9_-]{1,64}` selected child names under the host's pack root, never arbitrary
paths. Combined source count is at most32; duplicates/unknown fields fail.
Either source list may be empty, including both. Default policy is `if_missing`
or `replace`; defaultProgram is an explicit ID or empty/none. There is no inferred
first-actor, source-game name or hardcoded sample ID. Bootstrap seeds only absent
current aliases, not an automatic downgrade of a user's newer selection.

The reference durable layout has `objects/<memberSHA>.bin`,
`generations/<generationSHA>.json`, and `catalog.json`. Exact generations do NOT
depend on the current alias. Fully parsed/bound supported programs precede any
alias publication. Raw objects/manifests publish immutably; the active/default
index publishes last by atomic same-filesystem replacement. Unsupported atomic
replacement refuses, not a silent non-atomic fallback. File data is forced;
universal power-loss durability is NOT asserted. Failed imports may leave safe,
unselected immutable objects, never a partial active program. There is no auto
deletion/GC, remote download, permission grant or world/save discovery.

Only resolved generations occupy a bounded parse cache; catalogue capacity is
not that cache's size. Live actor/asset references retain immutable parsed
snapshots even if their cache entry is evicted. Fresh generation loads recheck
canonical manifest identity and every raw member; corrupt/missing data does not
borrow current content. One writer lock belongs to that declared storage root,
not to a machine/project list or unrelated mod. Multi-source bootstrap processes
individual installs in order; it is not a cross-pack transaction or multiplayer
content-distribution protocol. Existing cold saves require their exact archived
generation to be available, not a guessed current substitute.

## 18. Angular guided delivery (assembly v2, draft0.14)

Assembly v1remains byte-identical and has no guidance field. V2requires
`guidance` on EVERYweapon row: null for unguided roles, otherwise an object with
exactly `substeps,angles,geometry,armDistanceBlocks,release,target`. Encoder uses
v2iffanyrole has guidance; all-null v2may normalize to v1. Old constructors mean
null guidance. Only the explicitly registered `core:angular_guided_projectile`
handler may bind guidance, and it MUSTbind it; other handlers must not borrow it.

- substeps: integer1..16ordered steering/motion/contact advances per host step.
- angles: exactly incrementRadians/maximumRadians/releaseBelowRadians/
  deadbandRadians, finite nonnegative binary64. release-below0disables release.
- geometry: exactly meaningfulSquared/normalizationFloor/verticalReference,
  finite nonnegative binary64; reference threshold in[0,1]. These are explicit
  math/host tolerances, not model scale or inferred source constants.
- armDistanceBlocks: finite nonnegative binary32. Distance STRICTLYbelow arms
  the sticky release eligibility. Missing target does not acquire a new one.
- release: exactly mode/remainingRangeBlocks. `keep_range` requires range0and
  retains the existing limit; `fixed_range` requires positive finite binary32
  and sets limit=travelled+range at the release event. Neither changes the
  absolute lifetime budget. No implicit random reset/resource refill.
- target: exactly mode/acquisitionRangeBlocks. Current standard host accepts
  `nearest_visible_living`, positive finite binary32range<=96blocks (format
  permits<=256for other explicitly registered hosts). Acquire ONCEat birth,
  excluding owner/rider; launch direction remains actual aim direction. This is
  a declared ORIGINALhost policy, not recovered native lock-on/Sight admission.

Projectile speed remains blocks/HOSTstep. For guided delivery each substep uses
current target delta, one angular advance, speed/substeps translation and an
immediate world sweep. Terminal contact stops the loop BEFORE any later advance.
Lifetime is counted once per host step; range uses actual collision-resolved
distance. Owner/assembly/weapon/digest/epoch/ordinal freeze at birth. Rendering
does not advance guidance. Save/reload retains target UUID, rate, armed/released
state, substep count and range limit; loading replaces prior state without replay.
Unknown policies/handlers/data refuse at install, not model-name heuristics.

## 19. Reaction lifecycle definitions (experimental 0.15)

Pack member kind `reaction` reads a `combat-reaction` version 1 document with
exact fields `format`, `version`, `id`, `action`, `pauseSignal`, `holdSteps`,
`tailSteps`, `resumeRate`. IDs follow the normal namespaced contract. `action`
must resolve to a declared action document before installing the candidate pack.
Hold steps are 1..1,000,000; tail steps are 0..1,000,000; resume rate is positive
finite binary32. There are no defaults for these quantities or the action clock.
All counts use that action's explicitly declared step, not Minecraft ticks.

An action Signal matching `pauseSignal` marks a pause opportunity; other signals
remain opaque observations. Signal parameters do not change this match. A pause
signal need not occur in an action: such a reaction reaches its declared terminal
without a held interval. Missing dependency, unknown field/version, invalid
domain, identity or digest rejects the pack. Selected/folder/classpath/canonical
inputs all use the same FolderPack reader and preserve their own source hashes.

This document describes an animation lifecycle, not a complete combat effect.
It does not infer which hit chooses the reaction, actor movement/attack locks,
damage immunity, posture accumulation, animation/model binding, root motion,
blink appearance or networking. Actor integration must declare those consumers;
merely loading this document does not grant a standard actor that behavior.
The wholly authored `examples/reaction-clock` pair demonstrates this clock API
independently of a model or legacy reader; it is not an additional playable actor.

## 20. Actor impacts and reaction bindings (experimental 0.16)

Assembly v3 retains every v2 field, adds mandatory nullable `combat` at the root
and mandatory nullable `impact` on every weapon binding. Existing v1/v2 decode
and constructors remain; encoding emits their exact old schema when neither new
field is used. An Impact has exact fields `reaction` (empty or a semantic role)
and `pressure` (nonnegative int32). Values use the target author's pressure unit,
not a native stun byte or an implicit Minecraft effect. Empty role can deal
damage without a pose; threshold promotion may still choose the target's role.

CombatProfile exact fields: `pressureThreshold` (positive int32),
`thresholdReaction` (declared role), `immunityScope` (`attacks` or `all`),
`hurtCooldown` (`vanilla` or `per_contact`) and `reactions` (1..64 named bindings).
Every binding declares exact fields `reaction` (reaction-document ID), `pose`
(presentation action), `nodes` (unique existing model nodes), `knockdown`,
`updatesPerStep` (1..16), `recoveryInput` (`direction_or_jump` or `none`),
`interruption` (`cancel` or `retain_status`), `posePhases`, `movementLocks`,
`attackLocks`, `formLocks`, `damageImmunity`. All five phase lists are unique
subsets of `hurt`, `falling`, `held`, `getup`, `tail`, `detached`, `done`.

References bind before installation. Locks affect input/action admission rather
than inventing a physical impulse. No hit or animation behavior is inferred from
a model name. Receiver pressure persists across gaps/forms; a threshold crossing
selects the explicit threshold role and resets the counter. A candidate may
describe unsupported policies in the catalogue, but a concrete handler must
reject them rather than silently dropping behavior.

The P04l standard handler supported cancel interruption, matching reaction/
motion update cadence, one status-tail duration across its forms, nonlooping
reaction poses in owned movement phases and Rate/pause-Signal controls only.
It refuses retained status and arbitrary reaction events. This is a supported
handler subset, not a statement that the private native owner loses those
features. Complete native modifiers, guard, push, status effects and feedback
remain separate definitions/consumers.

## 20a. Attributed-attack guard admission (experimental 0.30)

Assembly v8 retains the v7 root and the v3/v4 combat fields. Its
`CombatProfile` adds a nullable `guard` object when present. The guard carries
`rejectsAttributedAttacks` and may explicitly declare finite `capacity`,
`absorptionMultiplier`, `recoveryPerStep`, `reflectionMultiplier` and one
`direction` from `any|front|rear|left|right`. A null guard preserves the v1-v7
encoding. Assembly v9 adds an optional `directions` array of one or more unique
members from `front|rear|left|right`; it represents a composite admission
sector and is used when a single direction name cannot express the source
policy. A v9 composite guard uses `direction: "any"` plus the explicit set.
The fields declare an admission policy, not a keyboard key or a source opcode:
the host supplies the semantic `guard` input and the actor owner publishes
whether it is held.

For the current neutral handler, an enabled guard rejects an attributed attack
before the host damage gate and before pressure/reaction mutation. Environmental
damage is not thereby rejected. Guard input cannot start an action while held,
and a held input is never restored from an actor snapshot. The policy does not
define stamina, push, counter attacks, timing windows or native shield semantics;
handlers must reject unsupported extensions instead of inventing them. The
neutral capacity, reflection and sector consumers are host adaptations with
their own receipts; they do not establish native shield parity. Older assembly
versions remain byte-compatible.

## 21. Independent status lifetime (experimental 0.17)

Assembly v4 retains v3 and adds mandatory nullable `retention` to EVERY reaction
binding. A non-null value has exactly `clock` and `limit`. Clock is one of
`host_steps32`, `epoch_seconds32`, `explicit`; limit is int32 in 0..1,000,000.
`explicit` requires limit 0 and means host acknowledgement, never a guessed
timeout. A non-null lifetime requires `interruption: retain_status`. Old v1/v2/v3
documents still decode and retain their previous encoding when the new field
is unused. Catalogue-level `retain_status` without a lifetime remains readable,
but the standard executable handler rejects it before installing the pack.

The status owns its origin assembly/role, reaction epoch, initial timestamp,
phase and one status clock separately from its model/movement animation. An
admitted form replacement releases the old model under the declared interruption
policy; it does not restart the retained status deadline or select a different
binding from the new form. All forms still require coherent reaction cadence
and one shared declared tail duration. Current model and status projections do
not become independent mutable clocks.

Host-step time is the signed low 32 bits of the authoritative actor step. Epoch
seconds are an explicit authoritative host input, absent from client requests;
the shared runtime never reads wall time. Expiry uses signed low32 subtraction
`now - since > limit`, strictly greater. A missing required epoch input refuses
the incoming hit before committing damage, or rejects a step before mutation.
Neither clock implicitly advances with renderer calls. `clearRetainedStatus()`
is the explicit normal acknowledgement: it clears status protection while
preserving an active movement owner or form animation.

The original workshop declares separate 18-host-step and 5-epoch-second examples;
these author-chosen values are not source-game presets. This contract does not
define skill modifiers, stacking, dispel rules, visual blinking, VFX, audio or
native catalogue coverage. Those require their own definitions and consumers.

## 22. Timed model effects and weapon feedback (experimental 0.18)

Pack kind `model_effect` reads `combat-model-effect` v1, v2 or v3. Exact v1 fields are
`format`, `version`, `id`, `presentation`, `action`, `secondsPerStep`,
`durationSteps`, `localMatrix`. IDs resolve through the same pack. The action
must exist, must not loop and its clip must have no unhandled markers. Step
time is positive finite binary64; duration is1..1200steps and their product
must be finite. The matrix uses the existing finite, nonsingular column-major
affine contract. Version 2 adds a bounded authored `particle` record with count,
lifetime, size, start/end RGBA, velocity, acceleration, spread and explicit
`alpha_over`/`additive` blend. An optional v2/v3 `attachment` is a semantic socket
role resolved against the event owner's current presentation; missing owners or
roles refuse the visual instead of falling back to the frozen event point.
Particles are deterministic quads sampled from the same host age; they do not
add a random script, combat clock or native emitter interpreter. V1 bytes remain
unchanged when particle is absent.

Assembly v5 retains v4 and adds mandatory nullable `feedback` to every weapon.
A non-null value has exactly `release` and `admittedImpact`: ordered lists of
0..8effect IDs, at least one list nonempty. Repeated IDs retain their separate
list positions; they are not deduplicated. References bind before installation.
An executable standard binding requires the same step time as its actor/host.
V1..v4encoding stays unchanged when the new field is unused.

Release means one admitted authoritative weapon marker, whether or not a target
is present. Admitted impact means the production damage gate returned success;
contact with an invulnerable target does not invent that feedback. Other contact,
guard, deflect, miss, terrain or ongoing-boost triggers are not inferred. Native
adapters must preserve unsupported dependencies rather than map them silently.

The host freezes owner UUID/action epoch/marker ordinal/trigger/emission index,
originating assembly and exact pack generation, birth tick, world point and
forward direction. Its event root follows the host's canonical model basis;
the local matrix postmultiplies that root before the sampled model hierarchy.
These are world snapshots. No current-form lookup, live parent following or
owner-death cancellation is implicit. The Minecraft adapter takes projectile
points from the real ordered sweep; its existing cone-melee adaptation uses
the closest point on the admitted target box. Those are declared host choices.

The visual lifetime is half-open `[0,durationSteps)`. The host supplies age;
rendering neither advances combat nor dispatches action markers. A future event
waits for its announced time. Repeated identities and already-expired packets
cannot restart it. World/session reset clears visual instances; one-shot visuals
are not persisted/replayed across a cold join. Availability/distribution and
late-join ongoing effects remain separate host contracts. No audio, native
emitter parity or gameplay status is conferred by rendering a model effect; the
authored particle profile is a bounded neutral visual backend, not a native
particle-system reconstruction. Version 3 additionally requires a same-pack
CCTX texture ID and a sampler-only texture backend; its actual client pixel gate
remains separate from protocol closure.

## 23. PCM audio and composite feedback (experimental 0.19)

Pack kind `audio` reads CCAUv1. All multibyte header/sample fields are little
endian. Header: bytes0..3`CCAU`, uint32version1at4, uint32sample rate at8,
uint8channels at12, uint8sample bits16at13, uint16ASCIIcontent-ID length at14,
positive int32frame count at16, followed by that ID and exact interleaved signed
PCM16frames. Rate is8000..192000Hz; channels1or2; ID1..256bytes under ContentId
rules; PCM1complete frame through16MiB. Header/ID/frame-length/total-byte mismatch
refuses input. No platform decoder or executable source format is needed. The
pack's existing64MiBtotal transport budget still applies.

Pack kind `feedback_cue` reads `combat-feedback-cue` v1. Exact fields: `format`,
`version`, `id`, `secondsPerStep`, `acceptForSteps`, nullable `modelEffect` and
nullable `sound`; at least one component must exist. Time is positive finite
binary64, acceptance1..1200steps with finite product. Model reference/timebase
and audio references bind before publication. Existing assembly v5lists may
point to these cues or directly to a model effect; old document bytes remain.

Sound exact fields: `asset`, `bus`(ContentIds), `spatial`(`world_linear` or
`listener`), `audience`(`nearby` or `controller`), `gain`, `pitch`, `nearBlocks`,
`farBlocks`. Numbers are finite binary32; gain0..4, pitch0.5..2. World mode
requires mono PCM, near>=0, far>near. Listener mode permits mono/stereo and
requires near=far=0. Standard host registers `core:effects` to its effects bus
and far<=128blocks. Unknown bus/range refuses that executable binding. Stereo
world panning, streaming, loops and weighted/random selection are not inferred.

World mode submits the event's fixed world point and declared linear gain;
listener mode is centered and listener-relative. `controller` means the player
currently mounted on the exact event-owner UUID. Nearby visual recipients do
not thereby acquire a controller-only sound; a distant current controller also
receives its cue. These are explicit host admission policies, not source IDs.

One authoritative event supplies both components' identity, generation and
birth. Future events wait for their announced tick. Audio begins once from its
start at host submission, with measured asynchronous channel latency; no seek,
extra delay, guessed duration timer or retry is supplied. Model sampling catches
up to its explicit age. Acceptance-window expiry rejects late packets; visual
retention covers the model/window and actual live audio independently. Ending
the model must not cut a still-playing voice. Actual host completion/rejection
releases audio; world/resource teardown stops owned voices. Immutable decoded
buffers may remain in the host's normal asset cache. Cold replay, capability/
asset distribution, all source producers/pools and native DSP/prediction remain
separate obligations. Changing an encoding does not change asset rights.

### Reference Minecraft resource-pack transport

The host additionally accepts ordinary selected resource packs containing
`assets/combatcontent/sounds/external_pcm/pack/<sha256>.ccau`. The lowercase
64hex digest covers the entire CCAU document. A normal `sounds.json` FILE entry
names`combatcontent:external_pcm/pack/<sha256>`, with ordinary host event names,
weights and replacement semantics. The host aliases that resource to the
SoundManager's internal`.ogg`key; no OGG marker/decoder is used. The selected
resource snapshot and SoundBufferLibrary own caching/reload/lifetime. Inputs
are checked lazily on actual bounded decode; failed futures stay failed until
normal cache retirement. Unhashed/ambiguous names or more than2048resources
refuse the candidate index; wrong hashes/headers and streaming requests fail
without fallback. Existing selected-memory feedback inputs remain supported.
This is a separate host asset transport; it does not expand FolderPack's64MiB
budget, distribute packs, add looping/streaming or replace combat definitions.

### Experimental animation v2 interval tracks

The v1 fields and encoding remain unchanged. Version2 additionally requires
`intervalTracks`. Each row has exactly`node`, `mode`, `matrix`, `scale`, `rotation`,
`translation`. A node has one owner across ordinary and interval tracks. Total
tracks<=4096and keys<=100000. Existing model identity, timebase, markers, playback
and layering rules still apply. An empty interval list canonicalizes to v1.

Mode`affine`requires a finite nonsingular16-element affine and empty curves.
Mode`raw32_sqt`requires an empty matrix, nonempty rotation and explicitly declared
scale/translation curves (which may be empty). Scale/translation default to1/0
only under this declared profile; no rest-pose inference occurs. Each curve has
at most2000ordered spans`{start,end,values}`. Ends are nondecreasing, each interval
is inclusive with0<=start<=end<=10000000; values have width3/4/3and are finite
binary32. Raw rotation squared norm must be within.001of1; coefficients remain
unchanged, including signed zero. Scale is nonzero and cannot change sign across
successive spans. Unsupported inputs are refused, not normalized or resampled.

Within an interval its value holds. A shared/overlapping endpoint belongs to the
first containing record; beyond the final end use its value. Before the first
interval use its value. Gaps interpolate from previous.end to next.start using
binary32time/subtraction/division. The existing owner bounds time to duration;
spans may extend beyond that terminal boundary without being trimmed.

Scale/position use binary32`a+(b-a)*t`. Rotation uses XYZW raw spherical arithmetic:
dot order x,z,y,w; negative dot negates the second quaternion;1-dot<=ulp(1f)uses
un-normalized linear coefficients. Otherwise use binary32sqrt/atan2/sin weights
and no normalization. Float32PoseMath specifies the exact operation order. Raw
T*R*Scomposition also preserves coefficients. The resulting local matrices enter
the existing hierarchy/socket resolver; layered sampling has the same node mask.
This defines local pose data, not original rest/rig binding, forward-parent cache,
  crossfade ownership, source action clocks, materials or full ANI import.

### Animation rig metadata v1

Pack kind`animation_rig`reads`combat-animation-rig`v1with exact fields`format`,
`version`, `id`, `animation`, `nodes`. ID references an interval animation's model
key; animation references its clip ID. Nodes1..4096are ordered unique local IDs.
Each node has exactly`id`, `localReference`, `modelReference`, `scaleReference`,
`rotationReference`, `translationReference`, `auxiliaryScale`, `auxiliaryRotation`,
`auxiliaryTranslation`. Stored matrices are finite16-float affine columns with
last row0/0/0/1; singular references are preserved. Base S/Q/T have3/4/3finite
binary32values, unnormalized and independent from those matrices. They do not
invent a hierarchy, bind inverse, visibility, unit conversion or gameplay volume.

Auxiliary curves use the v2interval span schema/widths3/4/3and at most2000keys
per channel. Ends are ordered; rig and combined rig/clip totals<=100000keys.
Binding requires an interval-only clip with exactly the same node set. A raw SQT
track owns its curves and must not also have auxiliary curves. Affine tracks can
have independent auxiliary SQT for transition sampling while their visible
local remains its declared matrix. Missing affine transition channels use the
explicit base references. Raw SQT follows its declared identity-scale/zero-pos
profile and never substitutes a rest-matrix decomposition. Sampling uses the
same IntervalSampling/Float32PoseMath; it adds no clock or events. Model-space
references remain stored metadata, not recomputed parent products.

## Animation document v3: explicit finite degenerate poses

Version3 retains the version2 fields and adds interval modes
`raw32_sqt_degenerate` and `affine_degenerate`. They MUST be refused inside
version1/2documents. Existing version1/2encoding and admission do not change.
An encoder emits v3only when one of these explicit profiles is present.

`raw32_sqt_degenerate` uses the same bounded finite binary32spans, rotation
qualification, held intervals, gap interpolation and raw SQT composition as
`raw32_sqt`. Its scale values MAY contain positive/negative zero and cross zero;
no clamp, epsilon replacement, trimming or decomposition is applied.
`affine_degenerate` stores a finite16-element column-major affine matrix with
last row0/0/0/1and empty curves, allowing a singular linear part. Rig transition
SQT remains independent of such an affine visible pose.

The sampled in-memory pose accepts finite affine matrices, including rank loss.
Hierarchy/socket products allow that rank loss only when a selected v3 track
explicitly permits it. Existing public matrix multiplication remains nonsingular;
its older underflow/refusal behavior is preserved. Bind models, static
PoseDocument v1, ordinary TRS keys and the older interval modes remain subject
to their nonsingular contracts. A collapsed visual MUST NOT change gameplay
volumes, clocks, admission or resource state. A socket retains its literal
finite matrix/position; any consumer needing an inverse or unit direction must
qualify that operation rather than invent a replacement.

The current reference host is unlit and submits transformed triangles using
the existing determinant-sign winding rule. Exactly zero-area geometry produces
no fragments through ordinary rasterization; a rank-deficient transform need
not erase every face. There is no inverse-normal fallback, hiding threshold or
new visibility owner. Conformance for future lit/skinned renderers is separate.

## Standalone model-rig references v1

`format` is `combat-model-rig`, `version` is1. Exact root fields are
`format,version,id,model,evaluation,initialization,nodes`. IDs are ContentIds.
`model` identifies the externally bound geometry/frame; this document does not
define a source file format, unit scale, basis change, gameplay volume or clock.
`evaluation` is exactly `declared_order` and `initialization` is exactly
`stored_model_reference`. Array order is retained, never topologically sorted.
A backend using this profile updates in that order: an earlier parent supplies
its current update and a later parent supplies the preceding state, initially
the independent stored model reference. Creating/parking an action is not
permission to reseed a live model's history.

Nodes are0..4096 ordered unique local IDs with exact fields
`id,parent,localReference,modelReference,inverseBindReference,scaleReference,
rotationReference,translationReference`. Parent is null or another declared node;
self/cyclic/dangling parents are refused, forward references are allowed.
The three matrix references contain16words each; S/Q/T contain3/4/3words.
Each word is exactly eight lowercase hexadecimal digits encoding the raw IEEE754
binary32 bits. No floating-point JSON normalization, affine decomposition,
rest-matrix substitution or quaternion normalization is performed. The matrices
use the bound model's flat column storage (a row-vector transpose has the same
memory order). They are independent stored references, not recomputed products.

All bit patterns, including signed zero and opaque nonfinite reference values,
are preserved. This does not certify any such value as an executable pose,
invertible bind or renderable coordinate. A consumer must qualify the operation
it actually uses and refuse unsupported execution rather than invent values.
The inverse reference is stored data, not proof that it is an inverse.

An optional binding to ModelDocument v1 requires matching model/node identities,
parents and exact local-reference words. Geometry declaration order need not
replace the rig's declared update order. Actual pose/history selection belongs
to the explicit backend owner. This standalone format is not yet an additional
PackManifest kind or an implementation of weighted deformation/material loading.

## CCMD stored mesh/material inputs v1

The wire is a bounded binary document, all integers/IEEE754words in BIG endian.
It starts with ASCII `CCMD`, u32version1, a portable ContentId string, surface
count and surface rows, then node count and node rows. Strings are u16 UTF8byte
length followed by strict UTF8bytes (<=256); flags are exactly byte0or1. Trailing
bytes, unknown layouts, truncated banks or budget violations are refused.

Each surface has a unique local ID, a texture-present flag/optional ContentId,
and17literal finite binary32words: diffuseRGBA, ambientRGBA, specularRGBA,
emissionRGBA, shininess. Values are not restricted to[0,1]or normalized. Texture
IDs are structural aliases whose actual assets/policy belong to the binding.

Each node has a unique local ID, six finite stored minXYZ/maxXYZwords and a
mesh-present flag. Inverted/sentinel bounds remain data, not fabricated boxes.
A mesh contains layout byte0(positionXYZ/normalXYZ) or1(add UV), vertex count
and its6or8literal finite binary32words per vertex; index count and nonnegative
stored u32indices; then range count and rows of i32firstIndex,triangleCount,
surfaceSlot. A range may share indices with others. Active ranges must stay
inside the stored index bank; zero-count inactive descriptors preserve their
stored first/slot sentinels. Surface slots and stored indices are not silently
remapped/filtered. Consumers must separately admit renderable ranges/vertices/
surfaces; this document is not an executable draw program or shader definition.

Budgets:64MiBwire,4096surfaces/nodes,1,000,000vertices,3,000,000indices and
100,000ranges in aggregate. Index count is divisible by3. Normals, UVs, signed
zero, channels and declaration order remain literal. No basis, scale, winding,
lighting or animation conversion is implicit. Attribute layout0has no invented
UV bank. Model-rig binding requires this ID to match its model key and exact
ordered node IDs. It adds no parent/pose/history/clock owner. Pack registry and
complete generic renderer integration are separate; the selected reference
renderer consumes external weighted deformation members explicitly.

FolderPack can close a rig-only animation data pack without ModelDocument.
Geometry/presentation/assemblies still require their real models and cannot
consume a metadata rig as an implicit mesh. Model and rig identities cannot
collide. Existing FolderPack constructors and ordinary animation/model behavior
remain compatible. This does not define original aliases/layout, skinned geometry,
ordered parent-cache evaluation, materials or original-game parity.

## Compiled presentation program v1 (experimental)

This standalone JSON document has exact root fields `format,version,id,model,
materialCount,catalogComplete,materials,materialStages,aggregateResources,
resources,actions,catalog`. Format is `combat-presentation-program`, version is
1. IDs use ContentId; local descriptor/event IDs use ModelDocument local names.
This version is a stored-data interchange profile, not an executable script
language, a clock, a resource allocator or a new PackManifest kind.

`resources` is an ordered descriptor list with unique `id`, logical `kind` and
`asset` IDs and boolean `initializationReserved`. Descriptors with the same asset
remain distinct: equal filenames never authorize descriptor/instance merging.
`aggregateResources` is a separate ordered asset-ID list. Each action has exact
fields `id,animation,frameCount,initialization,resources,groups`; animation is a
nullable asset ID, initialization is boolean, and frameCount is 0..10000000.
Action-local resources contain `asset,binding`, where binding is null or a
declared descriptor ID with the same asset. Null explicitly means unresolved;
it is not permission to borrow a different action's resource. Arrays preserve
order and multiplicity. Model initialization is explicitly distinguished from
ordinary action playback; the document itself does not execute either.

Each group has `frame,events`. Frames are signed int32, strictly increasing
within an action; negative groups remain stored, without an invented scheduling
rule. An event has `id,targetSlot,handler,node,arguments`: globally unique local
ID, signed int32 slot, logical handler ID, nullable logical node ID and exactly
eight lowercase eight-digit raw binary32 words. All bit patterns are retained,
including signed zero/nonfinite words. A handler's backend contract determines
slot/parameter meaning, units and executable validity; storage admission does
not certify any unknown handler or nonfinite operand as executable. Repeated
event contents retain separate IDs and positions.

Materials have `slot,channels,texture`: slot 0..4095, seventeen literal binary32
words and nullable texture ID. Material-stage rows are ordered lists of asset
IDs, independent of materials. They do not select a shader or normalize values.
The ordered catalog has `ordinal,action,animation,controls`; animation may be
null. A control has `frame,ordinal,handler,value`, retaining signed int32 frame,
nonnegative ordinal, logical handler and one raw binary32 word. Catalog rows may
retain repeated action references: they are selection records, not a second
action definition or event owner. `catalogComplete` records the producer's
coverage declaration, not successful backend execution.

Limits: 16 MiB document; 4096 materials/stage rows/actions/catalog selections;
65536 aggregate assets/shared descriptors; 4096 local resources/action;
65536 groups/action; 4096 events/group; 100000 events and 100000 controls in total;
16 stages/row. Unknown/duplicate JSON fields, invalid word widths, duplicate
action/event/descriptor identities, missing bindings and mismatched binding
assets are errors. Backend closure checks, schema extensions and execution
policies remain explicit. A compatibility adapter may keep private names,
operation mappings and source diagnostics in a separate binding document; none
are part of this public format's required vocabulary.

## Live actor model-rig binding (assembly v6)

Pack kind `model_rig` reads the existing `combat-model-rig` v1 document. The
member is hash-declared and linked to a real declared model; a metadata-only rig
does not create geometry. Model/rig node identities, parents and local reference
words must bind exactly; declared order may differ from geometry order.

Assembly v6 retains v5 fields and adds mandatory nullable `modelEvaluation`.
Its nonnull object has exactly `rig,updatesPerStep,phase,projection`: a declared
model-rig ContentId, integer1..16, literal `post_motion_before_sampled_release`
and literal `current_control_prediction`. Older assemblies keep their prior
encoding and stateless hierarchical projection when the option is absent.
Unknown policies refuse; these are explicit host-adaptation semantics, not a
claim about an original application's cadence or event scheduler.

The actor owns one model history per FORM, including parked forms that share
an asset. Load starts at revision1 using independent stored model/SQT references.
On a completed active host step, only the current visual form commits the
declared number of ordered model updates. Complete local candidate validation
precedes MODEL-state publication. Model ancestry uses current earlier nodes and
preceding later nodes; no topological sort or reconstruction of stored load
matrices occurs. Parked forms do not advance. Load references are never reapplied
merely because an action or form changes. A final form commit that switches its
visual form evaluates that form at its current cursor, explicitly.

For ordinary action steps, current control selection is sampled over that host
step at fractions i/updatesPerStep. Locomotion uses the just-completed motion
interval; the current action clock is projected from its pre-advance state.
Reaction projection uses its completed reaction cursor during this model batch.
Form transitions use their declared action clock. This is a sampled host policy:
all release markers crossed by a host action step use the resulting committed
model. It is not a duration-bearing melee collider or source subframe contact
scheduler. Earlier signal/contact/cancellation guarantees of the actor still
apply; cosmetic sampling does not dispatch more gameplay events.

Matrices and local S/Q/T remain separate values. Standard TRS tracks preserve
their sampled coefficients; raw interval tracks supply their literal sampled
coefficients. An affine-only track changes the local matrix and retains the
previous S/Q/T rather than inventing a decomposition; untracked nodes use the
declared local/load SQT references. The finite-affine backend refuses nonfinite
execution results while storage documents can retain opaque raw values. Current
complete mesh/skin import and all original retarget/transition policies remain
separate capabilities.

Authoritative actor views carry an optional `models` map, keyed by form name
(empty name for a single assembly). Each value has `rig,revision,words`: rig
ContentId string, positive i64 revision and Base64 checkpoint. Binary checkpoint
layout is BIG endian ASCII `CCPH`, u32version1, u32node count, followed by26raw
binary32words per declared node:16model-space matrix words and10local S/Q/T
words. Exact byte extent and complete form/rig domains are required. Revision1
must equal the actual load references; later revisions must be1+k*updatesPerStep
with k<=actor step. Actor definition/pack-generation binding supplies the rest
of checkpoint identity. Unsupported stored execution values, incomplete domains
or bad identities reject restore before the actor owner is replaced.

The registered host admits at most4096aggregate model nodes across at most16
forms. Each checkpoint string is bounded to600000characters. Pose projections
simulate the declared current control on a detached checkpoint at caller partial
time; repeated reads do not commit actor/model history, emit events or spend
resources. The same model-space matrices supply rendering and semantic sockets;
no second parent propagation occurs.

The Minecraft adapter uses its named NeoForge serializer `combatcontent:actor_view`
with1MiBmaximum characters and network registration version2. Legacy snapshots
remain under16000characters. Model-aware NBT writes UTF8 `ExecutionBytes` rather
than an NBT short-UTF string; old snapshots retain `Execution`. Writers remove
the opposite stale carrier, and readers reject simultaneous carriers/invalid
UTF8/oversized views. This is exact-state load/save acceptance, not a claim of
large-model multiplayer bandwidth or all-engine cold-world recovery.

## External HUD composition v1 (protocol 0.27)

Pack kind `hud` reads a strict standalone `combat-hud`, version1 document with
exact fields `format,version,id,compositing,canvas,signals,fonts,panels`.
Compositing is `encoded_srgb_straight`: CCTX RGB is decoded by the sampler,
multiplied by linear tint, encoded to sRGB and alpha-composited in encoded RGB.
Alpha is straight. This names the supported backend profile; it does not select
an unimplemented source shader or authorize changing source compositing rules.

Presentation v2 retains v1 fields and adds nullable `hud` ContentId; emission
uses v1 when HUD is absent. A nonnull reference must close within the same
immutable pack. HUD documents require their actual CCTX atlases/fonts and valid
regions before pack activation. No network fetch, filename search, executable
script, host-widget or host-font substitution is implied.

Canvas fields: `width,height` (1..16384), `minimumScale,maximumScale` (positive,
ordered, maximum<=16), `safeInset` (0..0.25of physical viewport), `pixelSnap`.
Scale is clamp(min(viewWidth/canvasWidth,viewHeight/canvasHeight),minimum,maximum).
The host passes its physical framebuffer viewport, independent of its GUI scale.
This is one declared fit policy; unsupported original scaling programs remain
unimplemented rather than being silently forced through it.

Signals have `id,type,scope`: local name, `NUMBER|TEXT|BOOLEAN`, `ACTOR|WEAPON`.
References require declared types and a reachable scope. An actor-scope element
cannot read a weapon-scope value. Runtime inputs are immutable finite numbers,
bounded single-line text and booleans. Stock actor admission refuses unregistered
names/types/scopes. Other adapters may feed the pure layout engine explicitly;
declaring a signal does not itself implement its producer or lifecycle.

A font has `id,texture,lineHeight,fallback,glyphs`. Fallback is a nullable Unicode
scalar; when present it must have its own declared glyph. A glyph has `codepoint,
region,offsetX,offsetY,advance`. Region fields `x,y,width,height` are positive
pixel extents within the actual texture (x/y can be0). Glyph metrics are finite,
advance>=0, absolute metric<=1024; lineHeight is positive<=1024. No implicit
glyph atlas, platform font, shaping, kerning, bidi or newline program is used.
Missing glyphs refuse unless the document explicitly selects a fallback.

A panel has exact fields `id,scope,anchor,pivot,rect,repeatOffset,constrain,elements`.
Anchor and pivot are normalized XYpairs. Rect `x,y,width,height` is source-canvas
offset/size; values are finite with absolute value<=16384, width/height positive.
RepeatOffset is a source-unit XYpair, zero for ACTOR. WEAPON repeats over actual
weapon scopes in declared order. A group spans panel size plus the absolute
repeat delta times(count-1); anchor/pivot position the WHOLE group, including
negative deltas. Constrain clamps that group inside the declared safe area;
groups too large to fit refuse. This is not automatic wrapping or overlap repair.

Each repeated parent origin is snapped once with round(x)when pixelSnap is true.
Children derive from that same origin; they do not snap separate parent copies.
The panel clips child output. Pixel snapping applies final quad boundaries;
clipping adjusts UVs together with geometry. Order is literal panel/element/
glyph/slice order, without transparency reordering. A rectangle is geometry,
not an input hit region or a button/focus consumer.

Sprite element fields: `kind:"sprite",id,rect,visibility,texture,region,mode,
borders,fraction,tint`. Modes are `plain,nine_slice,crop_left,crop_bottom`.
Borders are left/top/right/bottom nonnegative source pixels, zero outside
nine_slice. Opposite sums must stay below the source-region size and within
destination source-unit size. Nine-slice retains border dimensions under the
shared scale; center pieces stretch. Crop requires exactly one NUMBER signal,
clamped to[0,1], and clips geometry/UV together. Plain/sliced sprites have no
fraction signal. Tint is four finite[0,1]linearRGBAvalues. Source region is not
automatically flipped, padded, normalized to a different atlas or recolored.

Text element fields: `kind:"text",id,rect,visibility,font,value,format,align,tint`.
Formats are `literal,text,integer,fixed1,percent`; literal uses value itself,
text uses a TEXTsignal, others NUMBERsignals. Integer floors, fixed1 uses one
decimal, percent floors100*value and appends `%`, using ROOTlocale. Align is
left/center/right. Rect height sets lineHeight scaling; text is clipped to its
own rectangle and panel. Glyph offsets/advances remain independently declared.
Visibility is null or `{signal,expected}` over BOOLEAN; no expression language
or inferred gameplay admission is executed. Empty literal strings draw nothing.

Budgets:16MiBdocument,256signals,32fonts,8192glyphs/font and16384total,128panels,
512elements/panel and4096total,64repeated weapon scopes,65536output quads. Text
input/literal/formatted values are single-line<=256UTF16units. Unknown fields,
unsupported profiles and unresolved inputs are explicit errors. The current
host also has its existing9weapon-slot limit. A content author must choose a
layout that fits its count/viewport; a large repeated row is not auto-shrunk.

The stock actor adapter supplies ACTOR numbers `health.current,health.maximum,
health.fraction,boost.current,boost.maximum,boost.fraction`; ACTOR text `form.name,
control.exit_key`; ACTOR booleans `actor.alive,actor.transforming,action.active`.
WEAPON numbers are `weapon.ammo,weapon.capacity,weapon.ammo_fraction,
weapon.recovery_fraction,weapon.cooldown_fraction`; text `weapon.role,
weapon.ammo_text,weapon.key`; booleans `weapon.selected,weapon.has_ammo,
weapon.recovering,weapon.cooling_down`. Unlimited ammo text is `∞`. Key labels
come from actual host key mappings. UI readiness flags are facts, not authority
to bypass attack admission. Artwork should not infer damage from a shown value.

The current GPU backend uses nearest/clamp CCTX sampling as declared. At an
exact mathematical texel boundary, finite projection/interpolation may select
either adjacent texel. The actual-client oracle enumerates only those boundary
candidates at1e-9texel mathematical tolerance, without masking pixels, and allows
at most2RGBAlevels for framebuffer quantization. All nonboundary sampling and
source-over pixels are still checked. This numerical limit is not native UI
pixel equivalence or permission for arbitrary one-pixel offsets.

## External world-space HUD panel v2 (protocol 0.31)

HUD version2 retains every version1 field and adds required nullable `world`.
When non-null, `world` has exact fields `panel,socket,offsetX,offsetY,offsetZ,
scale,maxDistance,billboard`. `panel` must identify a non-repeating ACTOR panel
whose elements are sprites only; its typed inputs and atlas regions are the same
ones used by the screen HUD. `socket` is a semantic presentation socket and is
resolved by the host before activation. Offsets are local world units, `scale`
is positive world units per canvas unit, `maxDistance` is a positive culling
distance, and `billboard` is `camera` or `actor`. Missing sockets, a repeated
panel, text elements or invalid domains reject the pack. The protocol does not
infer a head node, create a vanilla boss bar, or supply a second clock. Version1
HUD bytes remain unchanged when `world` is absent.

The reference runtime exposes `HudLayout.WorldFrame`; the Minecraft adapter
projects it through the declared socket and draws the external atlas sprites in
world space. This is a host renderer contract, not a claim of source-game
nameplate, target HUD, minimap or cinematic parity.

## External paired ribbon trails v1 (protocol 0.28; assembly v7)

Manifest kind `ribbon_trail` reads `combat-ribbon-trail` v1. Exact root fields:
`format,version,id,interpolationDistance,decayPerUpdate,capacityPairs,
compactDeadVertices,updatesPerStep,centerArgb,edgeArgb,texture,blend,sampling,
aging,uvPolicy`. Distance is finite blocks in[0.0001,64], decay is binary32 in
[0,1], capacity is4..2048paired vertices, compaction is an even vertex count
2..2*capacity, updatesPerStep is1..16. Colours are lowercase8hex ARGB8words.
Texture is explicit null or a same-pack CCTX reference. Supported policies are
`blend:alpha_over|alpha_add`, `sampling:render_submission`, `aging:all_forms`,
`uvPolicy:update_parameterization`; unsupported policies fail before activation.

Assembly v7 retains the v6 root, including nullable `modelEvaluation`. Every
weapon explicitly adds `trails`, up to8bindings with unique local IDs. Each
binding has exact fields `id,trail,socket,center,edge,playSignal,stopSignal,
exitPolicy`. Socket is a declared presentation semantic role; endpoints are
finite3component block offsets relative to that socket, each component at most
64in magnitude. Endpoints must differ. Play/stop IDs differ from each other and
from delivery, have empty action parameters, and both occur within the action
terminal with a final stop. Exit policy is currently exactly`STOP`. A damaging
weapon must still declare its own reachable delivery signal. Binding a visual
signal never spends ammunition, creates a projectile or delivers damage.
The Java binding's optional `trails` component is null when empty, preserving
old generic Gson delivery records. Consumers use `trailBindings()` for its
immutable empty-list view. Assembly-v7 encoding still emits mandatory arrays.

An actor owns at most128form/weapon/binding resources, keyed by the exact form
name, zero-based slot and local binding ID. Only server action admission and
ordered markers issue their play/stop commands. Snapshots publish action epoch
and occurrence-preserving command/last-play serials, not geometry or poses.
Terminal, attack-lock interruption, explicit stop and admitted form replacement
stop owned playback. A rejected form request preserves the action and controls.
Restore validates exact resource membership and current action/cursor ownership
before adopting state. Old actors without trails omit this optional snapshot
field, preserving their old wire/JSON profile; old assembly v1..v6 remain valid.

The shared paired-edge geometry uses four current render-submission samples and
Catmull-Rom subdivision, replaces its provisional tail, ages packed alpha with
its explicit update policy, and compacts dead vertices. Play clears control and
pair counts while retaining buffer UV slots; Stop preserves pairs to fade.
Untextured centre/edge colours are explicit. Textured pairs use white vertex
RGB/initial alpha and their CCTX colours, updating lengthwise UVs on logical
updates; newly appended UV slots retain their previous/default values until
that update. This retained-slot policy is explicit, not a universal fresh-UV
parameterization. Long update gaps may skip only an exact storage fixed point,
not an invented lifetime or approximate alpha threshold.

The Minecraft consumer ages all allocated forms by authoritative actor-step
differences times the declared updatesPerStep. Rendering adds at most one
sample per resource per actual RenderFrameEvent.Pre identity, from the same
root and socket matrices submitted for the body. It does not replay missed
poses or advance action/damage. Fresh/late viewers start with empty geometry;
a current playing control permits only future actual samples. World origins
remain double precision and geometry stores small rebased float positions per
Play. World, entity object/UUID, program/digest and timeline replacement delimit
ownership. Removal/unload retires storage; parked forms age but do not draw.
Only matching current form/effective weapon resources draw, including their
stopped fade. The explicit backend draws paired triangle strips after particles,
uses encoded RGB/straight alpha with optional CCTX sampling, depth testing,
no depth writes, no culling and no Minecraft alpha-cutoff or particle renderer.
`alpha_over` uses source-over RGB and alpha; `alpha_add` uses SRC_ALPHA/ONE RGB
and ONE/ONE alpha. Changed GL/shader/matrix/texture state is restored.

The original authored `workshop_swordtrail` / `workshop_swordtrail_forms` fixture
opts in without changing old models, clips, assemblies or form graphs. This
contract does not itself migrate all native effect emitters, normal policies,
source controls/cadences/materials, full melee hit windows or other trail types.

## Ordered external material programs (protocol0.29)

`material_program` members read `combat-material-program` v1. Exact root fields:
`format,version,id,model,shading,ordering,surfaces`. The supported shading is
`unlit_encoded_srgb`, and ordering is exactly`mesh_then_pass`: model meshes in
file order, then that material's pass list in file order. There is no inferred
transparent sort for this profile. A program covers every model material exactly
once. A surface is`material,passes`; each has1..8passes with distinct local IDs,
up to4096surfaces and8192passes total. Unknown backend/policy/fields reject.

Pass fields are exactly`id,texture,color,emission,uvTransform,blend,alphaCutoff,
depthTest,depthWrite,cull`. Texture is explicit null (solid white input) or a
same-pack CCTX ID. Linear RGBA colour lies in[0,1]; linear emission is finite and
nonnegative. UV rows are six binary32values: u'=m0*u+m1*v+m2 and
v'=m3*u+m4*v+m5. The immutable CCTX filter/wrap and sRGB-RGB/linear-alpha policy
still apply. Shading is encodeSrgb(decodedTexelRGB*colorRGB+emission), with
straight source alpha=texelAlpha*colorAlpha. A nonnull cutoff in[0,1] discards
source alpha below the threshold, BEFORE opaque output forces alpha1.

Blend is`opaque`, `source_over` or`additive`. Opaque disables blending;
source-over uses SRC_ALPHA/ONE_MINUS_SRC_ALPHA RGB and ONE/ONE_MINUS_SRC_ALPHA
alpha; additive uses SRC_ALPHA/ONE RGB and ONE/ONE alpha. Depth test/write are
explicit booleans; write without test rejects. Cull is`back`or`none`. The host
preserves mirrored geometry winding and restores its changed graphics state.
Encoded RGB is written with framebuffer-sRGB conversion disabled, so explicit
multi-pass composition does not inherit a Minecraft lighting or alpha-cutoff
shader. There is no code/script field and no new simulation clock.

Presentation v3 retains v2 fields, requires nullable`hud`, and adds nullable
`materialProgram`. A nonnull reference must resolve to the same model and all
its pass textures before publishing the pack. Absent references retain old
v1/v2encoding and the old surface path. Authored actors and timed model effects
consume the selected immutable program. This profile does not define native
source materials, normal/PBR lighting, weighted deformation, animated uniforms,
per-triangle transparency sorting or a generic source shader interpreter.

### External morph target members v1/v2

`morph` members read `combat-morph` v1 or v2. Version 1 has exact root fields
`format,version,id,model,targets,defaultWeights`; version 2 adds
`weightTracks`. Each target supplies complete per-mesh POSITION deltas and
optional NORMAL deltas, with exact model/mesh/vertex closure checked before pack
activation. `defaultWeights` is one finite value in `[0,1]` per target.

Each v2 weight track names one target and contains strictly increasing normalized
`phase`/`weight` keys, both in `[0,1]`. Sampling clamps before the first and after
the last key and linearly interpolates between keys. A missing track uses its
default weight. Phase is supplied by an existing owner or effect age; the morph
document never advances a clock, dispatches combat, or interprets source
controller names. V1 encoding remains byte-compatible when no tracks exist.

### External component animation v4 and offline glTF producer

`combat-animation` v4 may use exact root fields
`format,version,id,model,ticksPerSecond,duration,tracks,markers,intervalTracks,
componentTracks,exactDuration`. v4 component tracks are an external authored
profile and cannot coexist with ordinary or interval tracks/markers. Each track
has a stable model node, bind-pose translation/rotation/scale and up to three
distinct channels. A channel path is `translation|rotation|scale`, its
interpolation is `step|linear|cubic_hermite`, and keys carry binary32 seconds,
values and (only for cubic) in/out tangents. Times are strict, finite and bounded;
`exactDuration` is positive and `duration=ceil(exactDuration)`. The host converts
seconds to the selected action clock only at the explicit runtime boundary. It
does not round, resample, or create a second animation clock. Rotation linear
sampling uses shortest-path normalized quaternion interpolation; cubic results
are normalized after evaluation. Component tracks preserve finite collapsed or
negative scale as an explicit affine pose profile; singular output still refuses.

`framework/gltf-content-converter` is an offline source adapter, never a runtime
dependency. Its caller supplies `combat-gltf-import-plan` v1 with a selected
scene, source-to-target affine matrix, numeric node/primitive mappings, sockets,
roles, animation IDs/actions, default sampler policy, license declaration and
stable output IDs. The converter supports only the declared rigid/unlit/PNG8/
TEXCOORD_0/triangle/component-motion closure. It accepts local relative/data
URIs with bounded bytes and records source hashes. The selected profile admits
four-influence skins/joints/inverse-bind and POSITION morph targets with optional
NORMAL deltas and declared mesh default weights. PBR/normal/occlusion/emissive
textures, compressed/sparse accessors, vertex colour, unsupported image/sampler/
wrap profiles, cameras and required extensions fail the complete candidate before
publication. It never guesses
bones, basis, scale, socket roles or gameplay bindings. Conversion does not
establish rights or native/reference-renderer parity.

## Runtime tables (draft)

Besides the protocol members above, the reference host reads per-content JSON
tables at the engine path `assets/<namespace>/<root>/runtime/<name>.json`, where
`namespace` and `root` come from the content identity descriptor
(`content-identity.json`). They bind engine behaviour the protocol documents do
not express yet. They are host data, NOT protocol documents: their readers are
engine adapters, and field names keep the engine's source-derived spelling. Their
`schemaVersion` fields, where present, belong to each table and are independent
of the protocol draft number. This section records what
the current readers accept so that a pack can be complete. It is derived from the
reader code only; anything the reader does not decide is marked "not determined
from the reader".

### Transport

With content packs configured, a runtime table comes ONLY from the packs'
`table_fragment` members: the merged table named `runtime/<name>.json`. A pack's
resource folders cannot supply or override it, and a table no fragment builds is
absent. Without packs the table is a resource at the engine path on the class
path or in the configured original content folder; exactly one source may
provide it.

A `table_fragment` member is a `combat-table-fragment` version1 document with
exact fields `format,version,id,rows`; each row has exact fields
`table,path,key,position,value`. One row per table is the skeleton: empty
`path`, null `key`, `position` 0 and an object `value` holding the table's scalar
fields plus every collection the fragments fill, each present and empty. Other
rows place `value` into the collection at `path` (1..16 member names from the
table root). Object collections need a `key`; array collections take a null key
and are filled in ascending `position`. Skeletons of one table must be identical
in every pack. Identical rows from several packs collapse; a differing row with
the same key or array position, or a row without a skeleton, is refused. A
skeleton value `{"derivedCount":[path...]}` becomes the size of that collection
once every row is in. Table names match `[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*\.json`
(at most 256 characters); a fragment holds 1..200,000 rows; keys and path members
are at most 256 characters. Scalar fields (`schemaVersion`, identity strings,
declared counts) therefore live in the skeleton; a declared count that has to
follow the rows can use `derivedCount`.

### Common reader behaviour

- The root is a JSON object. Readers look up only the fields listed below and
  ignore any others; unlike protocol documents, unknown fields are not errors.
- A reader loads its table once, on first use, and keeps it for the process.
  Every table is required except `content_missile_models`,
  `content_camera_programs` and `stage_rules`. A missing required table or field,
  a value of the wrong JSON type, an unparsable numeric key or a failed check
  fails the whole load (`IllegalStateException`, normally during the reader's
  class initialization); the reader then stays unusable. Nothing falls back to a
  default table, unit, weapon or approximate value.
- Readers marked "mapped" bind records by field name: an absent field reads as
  0, false or null, and the listed checks decide whether that passes. Elsewhere
  every listed field is required unless marked optional.
- At use, an id without a row means "no profile" unless the section says the
  lookup throws.

Identifiers. A unit id is the unit's numeric id written in decimal and used as a
string key; a directed form is its own unit, so "form" below is a unit id. The
declared unit count is the number of unit documents in all packs, or without
packs the length of `unitIds` in `<root>/unit-index.json`. Weapon, skill, status
and option ids are integers; as object keys they are decimal strings parsed as
int. Model ids, action names and animation ids are strings matched exactly; no
case folding or similar-name fallback.

Units and clocks. A field ending in `Raw` carries the original value unchanged;
the reader converts nothing. A source update is 1/60 s; a host tick (`Ticks20`)
is 1/20 s, three source updates. Animation frames are zero-based frames of a
30-frames-per-second clip. Unless a section says otherwise, an event at frame `f`
and play rate `r` lands on source update `max(1,ceil(2f/r))` and host tick
`max(1,ceil(2f/(3r)))`, computed exactly on the binary32 rate.

Action control tuple. Several tables carry an action's control stream as an
array of 4-element arrays `[frame, ordinal, type, value]`: `frame` int >=0,
`ordinal` int >=0, `type` int, `value` finite binary32. Tuples are ordered by
frame, with strictly increasing ordinal inside one frame. `type` is one of
12 (message: `value` rounded to an integer message number; 1, 7 and 8 are release
messages), 15, 16, 27 (displacement along a local axis by `value`, raw distance),
17 (play-rate change; `value` >0) or 18 (stop delay). Most clocks refuse type 18.
Where the reader builds controls at load, an invalid tuple fails the load;
otherwise it fails when the clock is first built.

Script program records. Several tables carry compiled Lua 5.0 functions:
a constant list (`constants` or `constantPool`) whose entries are null, boolean,
number or string; `codeWords`, the instruction words as JSON integers (32-bit);
`parameterCount`; `maxStackSize`; and `calls`, the recorded host-API call sites,
each with `api`, `dispatch`, `arguments` (list of JSON values) and `pc`
(instruction index). The engine executes them with its own bounded interpreter.

Overlay counts. Several readers compare a row count with a fixed base count plus
an optional `overlay...Count` field (default 0). The base count is the original
content's row count; added rows must be declared in that field. See
"Pinned counts and identities" at the end.

The identity string `E` below is
`e2dba73c10302b50cb0e6f2e58dd0a14effa8d224989ae570a7f8e05af79ff92`, the declared
SHA-256 of the original client executable. Readers compare it as text; they do
not hash anything.

### `ammo_features` (SourceUnitFeatureRegistry)

Maps each skill id to the one feature number it contributes while active. The
active skills' features form a 64-bit mask (feature `n` sets bit `n-1`) that
ammunition consumption and other feature queries read.

| Field | Type | Rule |
|---|---|---|
| `schemaVersion` | int | exactly 1 |
| `sourceSkillSha256` | string | pinned identity (see end) |
| `features` | object | skill id -> int feature number |
| `overlaySkillCount` | int, optional | default 0 |

`features` must hold exactly 305 + `overlaySkillCount` entries. A value 1..64
sets that bit; any other value (normally 0) sets none. At use a skill without a
row adds no bit; a single-feature query answers "unknown" for it unless another
active skill proves the feature.

### `animation_partitions` (SourceModelAnimationPartition)

Per-unit body partition: three named root nodes (core, upper, lower) and an
optional extra node, used to build the node mask that animates the upper part
separately.

Root: `schemaVersion` = 1; `profiles`: unit id -> profile. The key must be
decimal digits. `profiles` must hold exactly the declared unit count.

| Field | Type | Rule |
|---|---|---|
| `sourceFlag` | int | 0..255; consumers test exactly `== 1` |
| `sourceNames` | string | provenance text; not otherwise used |
| `sourceTable` | string | `0237` or `0011` (provenance) |
| `recordSha256` | string | 64 lowercase hex (provenance) |
| `enabled` | bool | must equal `sourceFlag == 1 && roots.length == 3` |
| `roots` | string[] | `[core, upper, lower]` node names when enabled |
| `additionalNode` | string | extra subtree root; empty for none |

At use: an unknown unit throws (no fallback). A disabled profile yields no
partition. Each root name resolves to the LAST model node with that name; if any
of the three is missing the partition is disabled for that model. Every node
that has children inside the upper root's subtree, and inside the additional
node's subtree when it resolves, is marked primary; leaves keep the default.

### `camera_profiles` (SourceCameraProfiles)

Per-unit normal orbit-camera inputs. Root: `units`: unit id -> array of three
finite binary32 `[heightRaw, distanceRaw, focusRaw]` with height >0, distance <0
and focus >0 (elements past the third are ignored). No `schemaVersion`. Raw
camera units; the conversion is in the camera, not determined from the reader.
At use an unknown unit throws; there is no generic chassis fallback.

### `charge_weapons` (SourceChargeWeapons, optional)

Weapons that charge. A listed weapon has no press command when a pilot fires
it: its key's release is the command. The charge starts after the weapon's
declared number of held updates. While charging, each update counts toward the current stage's hold and
the next stage starts when the count reaches it, up to the last stage; the
release fires the reached stage with that stage's own weapon record.

```json
{"schemaVersion": 3,
 "source": {"weaponTableSha256": "<sha256>", "chargeTableSha256": "<sha256>",
            "stageWeaponTableSha256": "<sha256>"},
 "weaponCount": 2,
 "weapons": {
   "<weapon id>": {"chargeRecord": 101, "holdStartUpdates": 11, "stages": [
       {"record": 101, "holdUpdates": 60, "weapon": 0,
        "start": {"nodes": "muzzle", "effect": "fxrs/charge.zfx", "scaleRaw": 120, "sound": "sdrs/charge.zsd"},
        "reached": {"nodes": "", "effect": "", "scaleRaw": 0, "sound": ""},
        "status": 0},
       {"record": 102, "holdUpdates": 0, "weapon": 9001,
        "start": {"nodes": "", "effect": "", "scaleRaw": 0, "sound": ""},
        "reached": {"nodes": "muzzle;core", "effect": "fxrs/flash.zfx", "scaleRaw": 400, "sound": "sdrs/ready.zsd"},
        "status": 0}]},
   "<weapon id>": {"chargeRecord": 201, "stages": []}}}
```

- `stages` holds at most four entries. Stage 0 is the weapon itself (`weapon`
  0) and starts at `chargeRecord`; every later stage names its own weapon id.
- Schema 3 may declare `holdStartUpdates` as an integer from 1 to 255.
  Schema 2 and omitted values use 11. The update that starts charging also
  counts as the first update of stage 0.
- `holdUpdates` is a byte: the updates the stage holds before the next one.
  The last stage's value is not read.
- An empty `stages` list fires on release but never charges.
- `start` is shown while the stage charges: when the charge starts, and when a
  stage other than the last is reached, the previous start effect is removed
  and the stage's own is attached, if it names one, with its sound for the
  pilot. The last stage keeps the previous start effect; the release removes
  it. A transform request accepted by the movement state, and the transform
  itself, also remove it.
- `reached` plays once when the stage is reached, if it names an effect and
  nodes, with its sound for the pilot.
- `nodes` is a `;`-separated list of model node names; every name, empty ones
  included, gets its own effect, attached only to a node of exactly that name.
  `scaleRaw` times 0.0001 is the effect's uniform scale.
- `status` (0: none) names a status whose move, dash, quick-step and motive
  level deltas apply while the stage's start effect is attached.
- Self-checks: schema 2, well-formed source identities, `weaponCount` equal to
  the rows, a stage record shared by two weapons is identical in both. A pack
  without this table has no charging weapons.

### `cinematic_special_callbacks` (SourceCinematicCallbackPrograms)

The script callback programs a cinematic special attack installs, bound exactly
by form, weapon, installing (writer) program, setter call site and callback
name. Callback names are not unique across scripts, so there is no name-only
lookup. Mapped.

Root fields: `schemaVersion` = 1; `sourceExeSha256` = `E`; `callbackCount`,
`formBindingCount`, `writerProgramCount` (each >0 and equal to the size of
`callbacks`, `formBindings`, `writerPrograms`); `unresolvedCurrentSetterCalls`.

`callbacks[]` (script program record):

| Field | Rule |
|---|---|
| `scriptFile`, `function` | nonblank |
| `prototypeSha256`, `scriptSha256` | 64 lowercase hex |
| `identity` | must equal `scriptFile|function|prototypeSha256`; unique |
| `parameterCount` | exactly 1 |
| `maxStackSize` | >=1 |
| `codeWords`, `calls`, `parents` | nonempty; `constants` non-null |
| `calls[]` | `pc` >=0; `api` one of `GetRangedAttackStartPos_A`, `GetRangedAttackStartPos_B`, `RangedAttackEffectScript`, `SetTargetDamageEffAxisY`, `SetTargetDamageEffSize`, `SetTargetDamageEffect`, `SetTraceEffSize`, `SetTraceEffect`, `SpecialTargetPos`, `vector3`; `vector3` has `dispatch` `global`, every other api `dispatch` `method` and `receiverSource` `actor` |
| `parents[]` | `callPc`, `callbackFunction`, `parentFunction`, `parentPrototypeSha256`, `scriptFile` |

`writerPrograms[]`: `function`, `scriptFile` nonblank; `prototypeSha256`,
`scriptSha256` hex; `programIdentity` = `function|prototypeSha256`, unique;
`setterCalls` nonempty `[{function, pc}]`; `currentForms` nonempty
`[{unit, sourceWeaponId}]`.

`formBindings[]`: `unit`, `parentFunction`, `parentProgramIdentity`, `scriptFile`
nonblank; `parentPrototypeSha256`, `unitSourceSha256` hex; `sourceWeaponId` int;
`setterCalls` nonempty `[{callbackIdentity, function, pc, resolution}]`.
`unit|sourceWeaponId|parentProgramIdentity` is unique. The binding must join a
writer with the same identity, function, prototype and script whose
`currentForms` lists this unit and weapon; every setter must match a writer setter
by `pc` and `function`. A setter with null `callbackIdentity` must have
`resolution` `source-callback-missing-open` (an OPEN site). Otherwise
`resolution` must be `exact-same-scp-prototype` and the callback must exist with
the same function and script and a `parents` entry matching this setter pc,
callback name, parent function, parent prototype and script. Site keys are unique,
and every callback must be referenced by at least one setter.

`unresolvedCurrentSetterCalls[]` `{unit, scriptFile, function, pc}` must equal
exactly the set of OPEN setters.

At use, resolving a site that is unknown or OPEN throws; an OPEN callback is never
replaced by another program.

### Special-attack camera programs

Three tables feed one registry (SourceSpecialCameraRegistry), all mapped and
read together on first use: `special_camera_profiles` (required),
`current_camera_programs` (required) and `content_camera_programs` (optional).
At use a weapon whose script gate declares a function and prototype selects the
program with identity `function|prototypeSha256` from all three; otherwise the
weapon's `roles["ranged"]` program in `special_camera_profiles`. Other role
names are supplied by the camera session's caller (not determined from the
reader). A missing program means no camera program.

Camera program record (`RoleProfile`), shared by all three tables:

| Field | Rule |
|---|---|
| `function` | nonblank |
| `prototypeSha256`, `controlFlowTemplateSha256` | 64 characters |
| `scriptFiles` | string[]; required nonempty in the two library tables |
| `constantPool`, `codeWords` | non-null; `codeWords` size = `controlFlow.instructionCount` |
| `maxStackSize` | 1..250 |
| `parameterCount` | 1..`maxStackSize` |
| `calls[]` | `api` one of `SetCameraPos`, `SetCameraPosEx`, `SetDestOffsetPos`, `SetCameraRotate`, `SetCameraNormal`, `SetAssailantLookAtRotate`; `pc` nondecreasing; `dispatch`, `arguments`, `allArgumentsLiteral`. `SetAssailantLookAtRotate` needs `dispatch` `method`, `allArgumentsLiteral` true and empty `arguments` |
| `controlFlow` | `instructionCount` >0; `basicBlockCount` = size of `basicBlocks`; `cameraCallAssignmentCount` = size of `calls`; `claimStatus` exactly `exact-lua50-pc-graph-runtime-predicate-values-not-inferred`; `entryPc`, `branchBlockCount`, `opcodes` read, unchecked |
| `controlFlow.basicBlocks[]` | `startPc`, `endPc` >= `startPc`, `successorPcs` (each a block start), `cameraCallPcs`; the union of `cameraCallPcs` must equal the set of call pcs |

#### `special_camera_profiles`

Root: `schemaVersion` = 1; `weapons`: weapon id -> `{roles: role name -> camera
program}`. The root also declares corpus counts that must hold exactly:
`weaponCount` = size of `weapons` = 593; `callCount`, `literalCallCount`,
`typedConsumerCallCount`, `controlFlowCameraCallAssignmentCount` = 19534 (and
`callCount` = the summed `calls` of every role); `unresolvedArgumentCallCount` and
`luaOverloadBindingReverseRequiredCallCount` = 0; `controlFlowTemplateCount` =
569; `apiSequenceTemplateCount` = 101; `directSetterSignatureCallCount` = 19247;
`luaTinkerNormalizedSignatureCallCount` = 287; `controlFlowProgramCount` = 593;
`controlFlowBasicBlockCount` = 51747; `controlFlowBranchBlockCount` = 18550;
`controlFlowOpcodes` has exactly 16 entries; `runtimeStatus` is exactly
`source-corpus-camera-runtime-consumed-current-client-original-differential-open`.
`signatureCallCounts` and `claimStatus` are read, unchecked.

#### `current_camera_programs`

Further programs keyed by identity. Root: `schemaVersion` = 1; `programs`:
`function|prototypeSha256` -> camera program, exactly `programCount` = 219
entries; `formBindings[]` `{unit, sourceWeaponId, programIdentity, scriptFile}`,
exactly `additionalFormCount` = 239; `declaredFormCount` = 868; `cameraCallCount`
= 9971 (summed calls); `scriptSha256`: script file -> 64 lowercase hex, exactly
218 entries; `claimStatus` exactly
`exact-current-scp-payload-not-original-client-or-pixel-parity`. A key must equal
its program's identity and must not repeat a `special_camera_profiles` identity;
every program script file needs a `scriptSha256` entry. Each binding's unit is
unique, its program exists and lists its `scriptFile`; every program is bound.
The runtime consumer of `formBindings` is not determined from the reader.

#### `content_camera_programs` (optional)

Programs a pack adds for its own units. Absent means none. Root:
`schemaVersion` = 1; `programCount` = size of `programs`; `formBindingCount` =
size of `formBindings`; `programs` and `formBindings` as in
`current_camera_programs`. A key must equal its identity and must not collide
with an original or current program; `scriptFiles` nonempty. Each binding has a
non-null unique `unit`, an existing program and a listed `scriptFile`; every
program is bound to at least one unit. No script-hash map is required.

### `missile_models` and `content_missile_models` (SourceMissileModelProfile)

Per-weapon model, scale and constructor branch of an ordinary moving projectile.

`missile_models` (required) has two arrays of rows: `profiles`, exactly 932
rows, and `itemProfiles` (combat-item weapons), exactly 3 rows. Weapon ids are
unique within each array. No `schemaVersion`.

| Field | Type | Rule |
|---|---|---|
| `weaponId` | int | key |
| `modelPath` | string | nonblank original model path |
| `scaleRaw` | binary32 | finite; model scale |
| `impactScaleRaw` | binary32 | finite; trace/impact scale |
| `event3ScaleRaw` | binary32 | finite |
| `sourceBranch` | string | `explicit-model`, `split-homing-fallback` or `standard-fallback-fixed10` |

The branch `standard-fallback-fixed10` also gives the projectile the engine's
fixed fallback effect `fxrs\0121.zfx` on node `tale_01`; the other branches have
none.

`content_missile_models` (optional; absent means no rows) holds rows for weapons
a pack adds: `schemaVersion` = 1, `profileCount` = size of `profiles`, `profiles`
rows as above. Each row must also follow its branch: `explicit-model` needs
`scaleRaw == event3ScaleRaw`; `split-homing-fallback` needs `modelPath`
`mdrs\1875.mod` and `scaleRaw == event3ScaleRaw`; `standard-fallback-fixed10`
needs `modelPath` `mdrs\0435.mod` and `scaleRaw` 10. A content row may not reuse
a weapon id of `profiles`. Lookup prefers `profiles`, then content rows.

### `custom_gauge_options` (SourceCustomGaugeRegistry)

Custom-skill option definitions and per-skill option lists that adjust gauge
values (three binary32 gauges and one duration) and a separate custom feature
mask.

Root: `schemaVersion` = 1; `profileCount` = 544; `definitionCount` = 89;
`source` `{binarySha256, skillSha256, optionSha256}`, all pinned (see end);
`gaugeRelevantProfileCount` = number of gauge-relevant profiles; `definitions`
(exactly 89); `profiles` (exactly 544).

`definitions`: option id -> `{optionId (= key), applyTypeRaw, featureRaw,
minimumRaw, maximumRaw, timing0Raw, timing1Raw, gaugeTarget}`. `applyTypeRaw` and
`featureRaw` are 0..255. `gaugeTarget` is null or one of `BA0`, `BA4`, `BA8`
(binary32 gauges: `value + raw*0.001f`, clamped to `[minimumRaw*0.001f,
maximumRaw*0.001f]`) or `D3C` (duration in milliseconds: `value +
(raw/60)*1000`, integer division, clamped likewise); another string throws when
resolved. `timing0Raw`/`timing1Raw` are read, unused (not determined from the
reader).

`profiles`: skill id -> `{skillId (= key), name, gaugeRelevant, options[]}`;
option `{slot, optionId, valueTypeRaw, rawValue, auxiliaryValuesRaw}` with
`slot` 1..5 strictly increasing, `optionId` defined, `valueTypeRaw` 0..255 and
exactly four int `auxiliaryValuesRaw`. `gaugeRelevant` must equal "some option's
definition has a `gaugeTarget` or `featureRaw` 15 or 16". `name` is display
text only. Resolution: an unknown or repeated skill id throws; by default an
option with `applyTypeRaw` 0 is admitted and others stay unobserved.

### `engine_resources` (SourceEngineResources)

The resources the engine itself names, by role. Root: `schemaVersion` = 2;
`sounds`, `effects`, `models`, `textures` and `panels`: role -> resource name;
`textureSizes`: resource name -> `[width, height]` in pixels, one for every
name in `textures`; `skillActivationAlternateRange`: `[first, last]`, inclusive
skill ids. The framework uses a texture or panel by its id, the name's file
name without folder or extension. Roles:

- sounds: `acquired` (target acquisition, and the shared four-sample 2D voice),
  `funnelAcquired` (funnel initialization), `attackRefusalEmpty`,
  `attackRefusalCooling`, `unitDestroyed`, `unitDestroyedAlternate`;
- effects: `dive`, `boostForward`, `specialBoostForward`, `specialBoostRight`,
  `specialBoostLeft`, `customCritical`, `unitDestruction`, `mapDefeat`,
  `skillActivation` (`skillActivationAlternate` for a skill in the range),
  `missileFallback` (the standard fallback missile's constructor effect);
- models: `standardFallbackMissile`, `splitHomingFallbackMissile` (the models an
  ordinary missile without its own model takes);
- textures: `gridHudAtlas` (the grid and tag HUD panels), `playerInfoAtlas`,
  `radarAtlas`, `miniMapAtlas`, `miniMapOverlay`, `expandedMiniMapAtlas`,
  `sundryInfoAtlas` and `weaponSlotAtlas` (the battle HUD), `cursorAtlas`,
  `scopeCursorAtlas` and `cursorLabelAtlas` (the weapon cursors),
  `targetReticleAtlas` (the world target reticle), `unitHealthAtlas` (the world
  health billboard);
- panels: `respawnPanel`, `unitCatalogPanel` (also the room's ship picker),
  `roomSetupPanel`, `roomLobbyPanel`.

The optional `mobContactEffect` object has an `impactEffectPath` string and a
finite, nonnegative `impactScaleRaw` number. It selects the authored contact
effect for an accepted hit by a host mob. The normal contact renderer consumes
the path and scale. The damaged unit uses its authored ordinary hurt action
and that action's sound. The host damage path owns the health change.

A blank name, a texture without its size or another schema fails the load; a
role the reader asks for and the table lacks throws at use. A distribution
builds this table from what its exporter reads from the player's own original
client: every name from the client program, every texture size from the client
archive.

### `fang_actors` (SourceFangActorProfile)

Per-weapon actor record of a remote melee actor (the weapon launches separate
actors that move and strike).

Root: `schemaVersion` = 1; `weapons[]` rows, unique `weaponId`; no count check.

| Field | Type | Rule |
|---|---|---|
| `weaponId` | int | key |
| `actorRecordId` | int | actor record reference |
| `speedRateRaw`, `rangeRaw` | int | >0 |
| `actorModelPath` | string | actor model |
| `actorScaleRaw` | binary32 | >0 |
| `actorTypeRaw` | int | exactly 3 |
| `contactLimit`, `attackLimit` | int | >0 |
| `projectileInitFunction` | string | initializer name; only `FangInit01` counts as recovered |

### `fang_launch` (SourceFangLaunch)

Per-weapon model slots of the launched remote melee actors and default
animations of those models.

Root: `profiles`: weapon id -> `{modelPaths}`, exactly six strings, the first
nonempty; exactly 18 + `overlayProfileCount` (optional, default 0) profiles.
`defaultAnimations`: model file name (lowercase base name) -> animation path,
exactly 20 entries. No `schemaVersion`.

At use the launch slot id 0..5 picks a nonempty slot, otherwise slot 0; a weapon
without a profile throws. A model path is looked up by its lowercase base name
(backslashes read as `/`); no entry means no default animation.

### `funnel_actors` (SourceFunnelActorProfile)

Per-weapon record of a remote ranged actor: actor stats, the six per-actor model
slots and each model's attack timing.

Root: `schemaVersion` = 1; `weapons[]`, nonempty, unique `weaponId`.

| Field | Type | Rule |
|---|---|---|
| `weaponId` | int | >0; key |
| `requestedActorRecordId`, `resolvedActorRecordId` | int | >0 |
| `fallbackActorUsed` | bool | provenance |
| `speedRateRaw` | int | >=0; 0 means 30 |
| `rangeRaw` | int | >0 |
| `actorModelPath` | string | nonblank |
| `actorScaleRaw` | binary32 | finite, >0 |
| `actorTypeRaw` | int | 1, 2 or 4 (2 may acquire targets; 4 has no move timeout) |
| `collisionFlag262Raw` | int | read; meaning not determined from the reader |
| `contactLimit`, `attackLimit` | int | >0 |
| `readyDurationSecondsRaw`, `moveDurationSecondsRaw` | int | >0; seconds, x60 source updates (a move quarter of 0 updates becomes 22) |
| `rangedScriptFunction` | string | required field; the weapon's ranged script function |
| `resolvedActorModelSlots` | string[] | exactly 6; first = `actorModelPath` |
| `actorActionsByModel` | object | model base name (no folder, no extension) -> action |

Every slot model needs an action entry: `modelPath` (= the slot path),
`attackPointFrames` (int, nondecreasing, 0..terminal), `attackPointTickSequence`
(one per frame, each the host tick of that frame at rate 1),
`animationTerminalFrame` (>=0), `attackSoundPath` (string), optional
`preAttackDelayMessageFrame` (int, null or absent for none). Empty event lists
are allowed. The same model used by several weapons must have identical actions.

### `funnel_deployment` (SourceFunnelDeployment)

Per-unit node names of deployed remote ranged actors, by weapon slot. Root:
`profiles`: unit id -> `{defaultSlot: int, nodes: slot index -> string[]}`. No
other checks. With current ammo `a`, the deployed node is `nodes[a-1]`; nodes
from `a` up to the slot maximum are hidden. A unit without a profile has no nodes
and default slot -1.

### `funnel_links` (SourceFunnelLinkVisibility)

Per-form link-node visibility for remote ranged actors still attached, by normal
weapon slot. Root: `profiles`: unit id -> slot index (0..2 used) ->
`{maximum: int, enabled: bool, nodes: string[]}`. No other checks at load. When
refreshing a non-selected slot with ammo `a`, all its nodes are shown, then the
first `(maximum-a)*3` are hidden, so `nodes` needs at least `3*maximum` entries.
A node `0` is a placeholder and skipped. A disabled slot, or ammo above
`maximum`, ends the whole refresh there (later slots and the other bank are not
written). Unknown forms have no links.

### `hit_words` (SourceHitWordRegistry)

Atlas regions and sizes of the hit words drawn on impact. Root: `schemaVersion` =
1; `profiles`: id -> word (mapped), exactly 16 entries.

| Field | Rule |
|---|---|
| `id` | must equal the key |
| `name`, `texture` | strings; read, unchecked |
| `widthRaw`, `heightRaw` | >0; full size, not half size |
| `x`, `y` | >=0 pixel origin |
| `widthPixels`, `heightPixels` | `x+widthPixels <= textureWidth`, `y+heightPixels <= textureHeight` |
| `textureWidth`, `textureHeight` | >=1 |
| `drawFlag`, `animationType` | read; meaning not determined from the reader |

### `item_action_timing` (SourceItemActionTimeline)

Per-unit clock of the item-use action: its animation and control stream.

Root: `schemaVersion` = 1; `sourceExeSha256` = `E`; `profiles`: unit id ->
profile; `unitCount` = size of `profiles`.

| Field | Rule |
|---|---|
| `model`, `action`, `animation` | strings |
| `frames` | inclusive frame count |
| `initialRate` | exactly 1 |
| `nullHandle` | must equal `frames == 0` and `animation` empty |
| `controls` | control tuples; no type 18 |

At use a profile applies only if `model`, `action` and `animation` equal the
unit's model id and its movement-runtime `itemUse.action` and
`itemUse.animationId`; otherwise there is no profile. A null-handle profile lasts
one host tick and emits one release message.

### `jump_action_timing` (SourceJumpActionTimeline)

Per-unit jump-start animation and controls. Mapped. Root: `schemaVersion` = 1;
`sourceExeSha256` = `E`; `profiles`: unit id -> `{unit (= key), model, action,
animation, frames, controls}`, nonempty. `action` must be `jump_01`; `model`,
`animation` nonblank; `frames` >=1; `controls` non-null. Controls are checked
when used: every tuple must have four elements and type 17 or 18, otherwise using
the profile throws. A unit without a row has no jump clock; nothing is
substituted.

### `launch_direction` (SourceRangedLaunchProfile)

The set of weapons whose shots launch along the muzzle node's direction.
Root: `nodeDirectionWeaponIds` int[] without duplicates, exactly 81 +
`overlayNodeDirectionCount` entries; `source.recordCount` = 4128 +
`overlayRecordCount` (both overlay fields optional, default 0; `recordCount` is
the size of the weapon record domain the set was taken from). No
`schemaVersion`. Weapons not listed do not use the node direction.

### `map_weapon_timing` (SourceMapWeaponTiming)

Per unit and weapon: the two-part area-weapon action (intro clip, then a combo
clip with attack pulses and stop frames).

Root: `schemaVersion` = 2; `profiles`: `"<unitId>:<weaponId>"` -> profile;
`deferred[]` `{unitId, weaponId}` (known bindings without a profile);
`profileCount`, `deferredCount`, `sourceBindingCount` with `profiles` size =
`profileCount`, `deferred` size = `deferredCount` and their sum =
`sourceBindingCount`. A key must equal the profile's `unitId:weaponId`; a deferred
pair must be unique and have no profile.

| Field | Rule |
|---|---|
| `unitId` (string), `weaponId` (int) | identity |
| `introAnimation`, `comboAnimation` | nonblank |
| `introFrameCount`, `comboFrameCount` | >=2 |
| `attackPointFrames`, `stopFrames` | nonempty; each 0..`comboFrameCount-1` |

At use the weapon's animations must match: tokens `sp_map` and `sp_map_combo`
name these clips with these frame counts at play rate 1, otherwise the lookup
throws. Frames convert to host ticks as `ceil(2f/3)` (frame 0 is tick 0).

### `model_action_controls` (SourceActionControlRegistry)

Control streams of ordinary model actions, keyed by model and action, plus a
separate catalogue for actions that cinematic scripts install.

Root: `schemaVersion` = 2; `sourceExeSha256` = `E`; `models`: model id -> action
name -> `{animation, controls, presentationReleaseFrames}`; `cinematicActions`
(required): model id -> action name -> `{animation, controls}`. Each control
tuple must have exactly four elements and is checked at load.
`presentationReleaseFrames` are int >=0, strictly increasing: sound/attachment
presentation frames, not engine messages.

A lookup succeeds only when the stored `animation` equals the requested one; a
same-name action on another clip is not a substitute. Ordinary lookups (`models`)
and cinematic lookups (`cinematicActions`, which may have empty control lists)
are separate.

### `mouse_profile` (SourceMouseProfile)

One global record of imported mouse and keyboard look settings, independent of
the host's sensitivity curve: `mouseSettingRaw208` (int >0),
`keyboardSettingRaw20C` (int >0), `invertMouseY`, `invertKeyboardY` (bool). Read
when the mouse input controller initializes.

### `multi_damage_inputs` (SourceMultiDamageInputs)

Per custom-skill damage modifiers for multi-range weapons. Root: `profiles`:
skill id -> array of `{key, value, minimum, maximum}` (all int but `key`), exactly
544 entries. No `schemaVersion`.

Keys at resolve time: `power1`..`power3` add `value*0.001f` to a factor starting
at 1, clamped to `[1+minimum*0.001f, 1+maximum*0.001f]`; `pierce2`, `pierce3`
add `value` in byte arithmetic, clamped to the byte range `[minimum, maximum]`;
`shieldModifier` adds `value` as int16 (bounds unused). Other keys are not
checked at load and throw when resolved; an unknown skill id throws.

### `named_missiles` (SourceNamedMissileProfile)

Weapons whose projectile is created by a named script factory. Root:
`schemaVersion` = 1; `weapons[]`, unique `weaponId`, exactly 24 rows. Each row:
`projectileInitRaw` 0 or 2; `homing` = (`projectileInitRaw == 2`);
`factoryType` = 0x19 when homing, else 0x15; `returnsToOwner` must be false.

### `ranged_multi` (SourceRangedMultiRuntime)

Per-weapon geometry of a multi-target ranged sweep. Root: `profiles`: weapon id
-> `{widthRaw, heightRaw, pierce, pierceRate, impactScaleRaw, impactPath}`;
nonempty. Width, height and impact scale are finite and >=0 (raw source units,
converted by the volume builder); `pierce`, `pierceRate` int; `impactPath`
string. No `schemaVersion`. At use a weapon without a row throws.

### `ranged_script_programs` (SourceRangedScriptPrograms)

Ordinary ranged-attack script functions and the unit weapon slots that name
them. Mapped.

Root: `schemaVersion` = 1; `sourceExeSha256` = `E`; `slotCount` = 272 +
`overlaySlotCount` and = size of `slots`; `programs` size = 213 +
`overlayProgramCount`; `conflictingPrograms` (object) and `missingPrograms`
(array) present and empty. Overlay fields default 0.

`programs`: function name -> `{scriptFile, prototypeSha256 (64 characters),
constants (non-null), codeWords (nonempty), parameterCount (exactly 1),
maxStackSize (>=1), calls (non-null), opcodes, scriptFiles}`; a call is
`{api, dispatch, arguments, allArgumentsLiteral, pc}`. `slots[]`
`{unit, slot, weapon, function}`; every `function` must be a program.

A program is dispatchable only when it does not combine `CreateFang` with
another factory call (`RangedAttackProc`, `MissileAttackProc`,
`RangedMultiAttackProc`) and every node argument is a literal string, at most 64
distinct nodes. The node argument is
index 1 of `RangedAttackProc`, `MissileAttackProc`, `RangedMultiAttackProc` and
index 0 of `GetNodePos`, `GetNodeDir`, `GetNodeUp`, `CreateFang`. Other programs
stay loaded but are not dispatched.

### `reaction_timing` (SourceReactionTimeline)

Per unit and reaction action: the hurt or knockdown animation and controls.
Mapped. Root: `schemaVersion` = 1; `sourceExeSha256` = `E`; `units`: unit id ->
action name -> profile key, exactly the declared unit count of units;
`profiles`: profile key -> `{model, action, animation, frames, controls,
supportedClock}`. Profiles are not checked at load; building a clock requires
`supportedClock` true and `frames` >=1, otherwise it throws. The action-name
vocabulary is chosen by the hit-reaction consumers (not determined from the
reader). The engine's hold (120 source updates) and tail (60) are fixed, not
table fields.

### `rush_assignments` (RushRuntime)

Per unit, the weapon and the paired prepare/combo actions of a rush attack.
Root: `schemaVersion` = 1; `assignments[]`, each an array of exactly seven
values `[unitId (int), weaponId (int), model, prepareAction, prepareAnimation,
comboAction, comboAnimation]`; a unit id may appear once. At use the action
tokens `sp_rush` and `sp_rush_combo` are accepted only when model, action and
animation match exactly. A unit without a row has no authenticated rush motion.

### `skill_attachments` (SourceSkillAttachmentState)

Per form, effect objects attached while a skill is active. Root:
`schemaVersion` = 1; `sourceExeSha256` = `E`; `profiles`: unit id -> `{skills[]}`,
exactly 20 forms. Each skill row: `skillId` (int), `family` (string; meaning not
determined from the reader), `path` (effect resource), `node` (attachment node),
`position` (three binary32), `scale` (binary32), `shared` (one object for the
active and parked forms, else one per loaded form), `deleteOnRelease` (destroy
rather than detach on release).

### `skill_hud` (SourceSkillHud)

Skill icon crops for the four skill slots, special-attack icons and the inactive
progress overlay atlas.

`schemaVersion` = 1; `profileCount` = size of `profiles`; `profiles`: skill id ->
icon with `skillId` = key; `specialIcons`: special range-type id -> icon (key
need not equal `skillId`); `inactiveProgress` `{resource, atlasWidth,
atlasHeight}`.

Icon fields: `skillId`, `resource` (texture), `x`, `y` (>=0), `width` and
`height` (exactly 48), `atlasWidth`, `atlasHeight` (crop must fit), and the
activation rule `activationTypeRaw`, `activationValueRaw`,
`activationProducerKnown`. An icon is shown active only when the producer is
known, health is positive, the slot's skill gauge is reached (10000 per slot for
slots 0..2), and the type is 0 or 6 or the health percentage is at most
`activationValueRaw`.

`inactiveProgress.resource` must be exactly
`<namespace>:textures/<root>/skill-ui/0734.png`; its atlas is at least 48x48.

### `skill_materials` (SourceSkillMaterialState)

Which skills drive the skill material emission. Root: `schemaVersion` = 1;
`sourceExeSha256` = `E`; `profiles`: skill id -> `{skillId (= key),
visualTypeRaw}`. Exactly 305 + `overlayProfileCount` profiles, of which exactly 23
+ `overlayType2Count` have `visualTypeRaw` 2 (both overlay fields optional,
default 0). Only type 2 drives emission; the emission colour and material indices
are fixed in the engine.

### `stage_rules` (SourceStageRules) — optional

Automatic stage transforms: a form transforms when its health-activated skill
has latched and its health is at or below a percentage. Absent means no rules.
Read on first query. Root: `schemaVersion` = 1; `rules[]`
`{source, target, skill, maxHpPercent}`: `source` and `target` unit ids that
differ, `source` unique, `skill` int, `maxHpPercent` 1..99. Every form named in a
rule is managed: a manual transform request on it is refused unless its rule is
eligible. A rule is eligible when `0 < hp <= max` and `hp*100 <= max*maxHpPercent`
(integers).

### `status_pull` (SourceStatusPullTable)

Presentation of a Feature 33 drag, the SuperBoost a contact status starts. Root:
`schemaVersion` = 1; `startEffect` and `startSound`: the effect and sound played
on the dragged unit when the drag starts; `grips`: weapon id -> `{model, scale}`,
the model that grips the dragged unit while a drag started by that weapon runs,
at its source scale; `gripCount` = the number of grips (a pack that adds grips
uses `derivedCount`). A blank model or a non-finite scale fails the load; a
weapon without a row draws no grip. The grip sits on the dragged unit's collision
sphere (radius `unitExtentRaw31E`, centre height `unitCollisionCenterYRaw322`,
both times the unit's base scale) toward the attacker, one horizontal drag step
behind the unit, faces the attacker with up (0, 1, 0), shows its rest pose and
exists only while the drag runs.

### `transform_action_timing` (SourceTransformActionTimeline)

Per source form and bank: the clock of the directed transform animation. Mapped.

Root: `schemaVersion` = 2; `sourceExeSha256` = `E`; `directedEdgeCount` = 544 +
`overlayEdgeCount`; `branchCount` = 2 x `directedEdgeCount`;
`resolvedProfileCount` = 624 + `overlayResolvedProfileCount` = size of
`profiles`; `missingProfileCount` = 464 + `overlayMissingProfileCount`; overlay
fields default 0. `profiles`: `"<source>#<bank>"` -> profile.

| Field | Rule |
|---|---|
| `source` | form id; with `bank`, must match the key |
| `target`, `carrier` | read, unchecked |
| `bank` | 0 (standard) or 1 (alternate) |
| `action` | `change_ma` for bank 0, `change_ms` for bank 1 |
| `commitBeforeAnimation` | must equal `bank == 0` |
| `model`, `animation` | nonblank |
| `frames` | >=1 |
| `controls` | four-element tuples, every type 17 (play rate) |

Exactly 51 + `overlayPlayrateProfileCount` profiles have a nonempty `controls`.
At use a missing key means no transform clock.

### `type1_auto_transform` (SourceType1SkillState)

Server-side latches of skills that transform a unit automatically on low health.
Mapped. Root: `schemaVersion` = 1; `sourceServerSha256` pinned (see end);
`profiles`: skill id -> profile, exactly 15; `forms[]`
`{unitId, targetUnitId, slot, skillId, spThreshold}`, exactly 44 (rows not
otherwise checked; their consumer is not determined from the reader).

Profile: `skillId` (= key), `activationTypeRaw` (exactly 2), `activationValueRaw`
(health-percent threshold), `useTargetRaw` (exactly 0), `battleModeRaw` (0 or 1;
only 1 routes a transform), `partSpLevelRaw` (exactly 0, so slot `s` needs a
skill gauge of `(s+1)*10000`).

### `unit_environment` (SourceUnitEnvironment)

Environment adaptation: level deltas of each unit in water and on terrain cells.
Root: `schemaVersion` = 3; `profiles`: unit id -> `{typeRaw, spaceLevelDelta,
groundLevelDelta, shallowWaterLevelDelta, deepWaterLevelDelta, skyLevelDeltaRaw,
splashScaleRaw}`; `profileCount` = the number of profiles (a pack that adds units
uses `derivedCount`); `water` `{deepDepthRaw, shallowSplash, deepSplash,
deepSplashScale, deepLeaveSplashScale, deepSound, deepSoundRange: [minimum,
maximum]}`; `terrain` `{groundMask, spaceMask, stopMask, stopEffect,
stopEffectScale}`. A unit without a row
takes no adaptation and shows no splash. `typeRaw` only selects a label and
`skyLevelDeltaRaw` has no reader.

- Water: water deeper than `deepDepthRaw` (source units, from the surface down to
  the terrain under the unit) is deep, other water shallow. Entering adds the
  state's delta to the move, dash and motive levels, leaving subtracts it, and a
  change between shallow and deep swaps it. A dash type 1 form in shallow water
  stands on the surface and takes no delta. Entering a state plays its splash at
  the unit's x and z on the surface, and leaving plays the splash of the state
  left: `shallowSplash` at `s` = `splashScaleRaw`, `deepSplash` at
  `s * deepSplashScale`, and on leaving deep water x and y are multiplied by
  `deepLeaveSplashScale` once more. Deep water also plays `deepSound` once there,
  audible from `minimum` to `maximum`. A unit with scale 0 shows no splash.
- Terrain: when the unit's terrain cell changes, except while it charges or
  rushes, its move, dash and motive levels return to the form's base and add
  `groundLevelDelta` when `cell & groundMask` and `spaceLevelDelta` when
  `cell & spaceMask`; `cell & stopMask` sets move and dash to 0. A delta active at
  that moment (water, status, unit skill) is dropped and still subtracted when it
  ends. A transform re-adds the water delta and, on a cell that is exactly one
  ground bit, `groundLevelDelta`, without recomputing the speeds until the next
  level change; the space delta is never re-added.
- Stopped terrain also restarts `stopEffect` at the unit model's root node `NULL`
  (local scale `stopEffectScale`), and a cell without stop bits takes it off. A
  transform on a cell that is exactly one stop bit restarts it on the new model;
  otherwise it stays with the model it was attached to.

### `unit_skill_activation` (SourceUnitSkillActivation)

Activation rule of each skill on the three skill slots. Root: `schemaVersion` =
1; `profiles`: skill id -> `{skillId (= key), activationTypeRaw,
activationValueRaw, localAdmissionKnown}`, exactly 305 + `overlayProfileCount`
(optional, default 0). Slot `s` (0..2) activates when the skill gauge reaches
`(s+1)*10000`, health is positive, the admission is known, and the type is 0 or 6
or the health percentage is at most `activationValueRaw`. An unknown skill never
activates.

A type-4 profile with optional `battleAdmissionKnown: true` takes its
activation decision from the running match. In team time modes 1 and 13 a
pilot's latch sets at a deficit of 14 stars and resets at a lead of 5 stars.
In deathmatch modes 3 and 14 an eligible living pilot needs zero sortie
reserve. The slot's SP threshold still applies. Battle effects release with
the round and are reconstructed from match state instead of saved as local
HP latches.

### `unit_skill_stats` (SourceUnitSkillStats)

Stat modifiers of active skills. Root: `schemaVersion` = 1; `profiles`: skill id
-> `{skillId (= key), moveLevelDelta, dashLevelDelta, quickStepLevelDelta,
motiveLevelDelta, boostIncreaseRateDelta (binary32), boostPowerDelta,
attackDelta, defenseDelta, radarRadiusDelta}`, exactly 305 +
`overlayProfileCount` (optional, default 0). Active skills sum once per skill id:
move, dash, quick step, motive, attack and defense wrap as int16; boost-increase
rate starts at 1 and clamps to [1, 2.5]; boost power clamps to [0, 100]; radar
radius to [0, 6000]. Skills without a row add nothing. Optional `featureRaw` is
the uint8 feature value, defaulting to zero for earlier packs. Optional
`recipientRaw` preserves the source recipient scope: 0 self, 1 self and allies,
2 enemies. Older packs default to 0. Optional `linkedSkillId` identifies a
secondary effect applied to the owner alongside an admitted self skill. A
battle-driven profile can also declare an `attackModifier` with the same
fields as a unit's attack modifier. Linked effects and received group effects
have no skill-slot admission of their own.

Optional `fatalAttackPowerRaw` preserves the signed 32-bit fatal-power field.
Each admitted effect adds the field times binary32 `0.01` to the active fatal
accumulator, with a running clamp to [0, 1.75]. Equipment participates in the
same fold. A typed Feature 13 effect enables use of that accumulator. Earlier
unit rows without the field contribute no fatal power or enable flag. Melee and
ranged special damage use it after the first integer packet conversion. Map
specials apply it before that path's target conversion. Map recipient
attenuation reads the recipient's independent custom feature flag.

Feature 16 accepts the paired signed integer fields `activeRateRaw` and
`activeResultRaw` for melee critical chance and damage percentage. The active
effects share one accumulator with eligible equipment. Chance clamps to
[0, 100] and damage percentage to [0, 35] after each effect. A successful roll
adds a separately truncated increment to the completed melee damage packet.
Feature 1 uses the admitted actor and equipment effects when the weapon
actually fires in scope. Its damage mode combines the scoped shot with the
target's direction class. On the scoped, ranged standard bank of a paper
unit, the reload multiplier is 1.2 with the feature active and 1.1 otherwise.
Feature 14 clears and rejects effects marked removable by the source vaccine
rules, including flagged timed contact statuses.

### `weapon-contact-status` (SourceWeaponContactStatus)

Statuses a weapon contact can put on its victim, plus vaccine and hurt-override
flags. Read on first query. Root: `schemaVersion` = 1; `profiles`: status id ->
`{featureRaw, useTargetRaw, durationTicks20, vaccineRemovableRaw,
contactConsumerSupported}`; `vaccineFlags`: id -> int; `hurtFlags`: id -> int.
Each profile id must have a status record in the content's combat-item catalogue
(`<root>/combat-items.json`) with the same feature, use target and duration in
host ticks. Flags are true when the value is 1; absent ids are false. A supported
status with use target 3 is applied to the victim (weapon ids 48000..48999
excepted); feature 5 is the boost-zero status.

### Ranged owner status at release

A status record in `combat-items.json` can declare the runtime status
`source-ranged-release-owner-status-runtime-consumed`. The record carries a
positive source duration and use target zero. A zero-reach ranged weapon
references it through its special feature id. Its primary release point applies
the status to the owner. The action keeps its normal source clock, ammo and
cooldown policy. This release creates no collision actor.

Active status reload additions join the ordinary weapon's active skill
accumulator. Each source addition is clamped with that accumulator to
[-1, 10]. The slot's declared source magazine policy then consumes the
resulting rate during its own updates.

### `weapon_banks` (SourceWeaponBank)

Per form: the default weapon slot and the alternate form whose bank pairs with
it. Root: `profiles`: unit id -> `{defaultSlot: int, alternateFormId: string}`.
No other checks. A form without a row has no bank definition.

### `weapon_cursor` (SourceWeaponCursorRegistry)

Per weapon: the aiming cursor. Root: `profiles`: weapon id -> `{type: int,
auxiliaryLabel: bool}`. No other checks. A weapon without a row has no cursor;
another weapon's cursor is never borrowed. The meaning of `type` values is not
determined from the reader.

### `weapon_node_scripts` (SourceWeaponNodeScripts)

Per form and slot: the weapon-node writes a weapon's script makes during its
action sequence. Root: `profiles`: `"<form>:<slot>"` -> profile (mapped).

| Field | Rule |
|---|---|
| `form`, `slot` | must match the key |
| `sourceWeaponId` | lookups return the profile only for this weapon |
| `groupCount` | 0..4; display groups hidden by `ChangeWeaponNode` |
| `postSequenceHoldTicks20` | host ticks; upper bound of event delays |
| `actionSequence[]` | nonempty `{index (= position), sourceAction (nonempty), actionCallPc (>=0, strictly increasing)}` |
| `immediateNextActions` | int[], unique, each 0..`actionSequence.length-2`; actions that do not wait |
| `events[]` | 1..64 events |

Event: `operation` (`ChangeWeaponNode`, `RestoreWeaponNode` or `ChangeWeapon`),
`nodes` (non-null node list in the `weapon_visibility` grammar), `actionIndex`
(valid index), `action` and `actionCallPc` (must equal that action's
`sourceAction` and `actionCallPc`), `callPc` (>=0), `timing` (`action-entry`,
`post-sequence` or `cinematic-call`), `delayTicks20` (0..hold), `targetSlot`
(0..3 for `ChangeWeapon`). `ChangeWeaponNode` hides the first `groupCount`
display groups and shows `nodes`; `RestoreWeaponNode` hides `nodes` and shows the
selected group.

### `weapon_reload` (SourceWeaponReload)

Per-weapon ammunition recovery policy (the reload loop at 0x6B6570). Root:
`sourceUpdatesPerMinecraftTick` = 3; `profiles`: weapon id -> `{modeRaw,
thresholdRaw}`. `modeRaw` 0 is PER_ROUND and 1 is EMPTY_MAGAZINE; `thresholdRaw`
>=0. Both run three updates per host tick with DISCARD overflow and KEEP on full,
as in section 13. At use a weapon without a row throws.

### `weapon_selection` (SourceWeaponSelection)

Per form: the weapon swap animation and the shooting-out neutral flag. Root:
`profiles`: unit id -> `{animation: string, frames: int,
neutralAtShootingOut: bool (optional, default false)}`. A swap exists when
`animation` is nonblank and `frames` >0; it plays at rate 3, so `frames`
(inclusive count) lasts `max(1,ceil((frames-1)*2/9))` host ticks. When
`neutralAtShootingOut` is true, the shooting-out entry (0x6B1A70) queues neutral
at once. A form without a row has no swap and the flag is false.

### `weapon_visibility` (SourceWeaponVisibility)

Per form: four weapon display groups (one per slot) and the nodes hidden on
weapon selection. Root: `profiles`: unit id -> exactly four group strings;
`selectionHideNodes`: unit id -> string. The two key sets must be equal. No
`schemaVersion`.

Node-list grammar: tokens separated by `;` (empty tokens skipped). A token names
one model node and, by default, its whole subtree; a leading `$` limits it to
the node itself. A token starting with `~` (after any `$`) begins the exclusion
list: it and every later token are exclusions. Hiding a list hides its positive
tokens; showing a list shows the positive tokens, then hides the exclusions.
Names resolve to the first node with that name; unresolved names do nothing. On
selection the form's `selectionHideNodes` are hidden, all four groups are hidden
and the selected group is shown. A form without a profile has no groups.

### Counts and identities

Readers check a table against itself, never against a particular content set,
so a pack set without any original rows loads like any other:

- A declared count must equal the rows it counts (`custom_gauge_options`
  `profileCount`/`definitionCount`/`gaugeRelevantProfileCount`,
  `ranged_script_programs` `slotCount`, `transform_action_timing`
  `resolvedProfileCount`, `current_camera_programs` `programCount` and
  `additionalFormCount`, `special_camera_profiles` `weaponCount`,
  `item_action_timing` `unitCount`, `map_weapon_timing`, `skill_hud`,
  `cinematic_special_callbacks`, `content_missile_models` and
  `content_camera_programs` counts, the unit affinity `profileCount`).
- Relational counts must hold: `transform_action_timing` `branchCount` =
  2 x `directedEdgeCount`; `special_camera_profiles` `literalCallCount`,
  `typedConsumerCallCount` and `controlFlowCameraCallAssignmentCount` equal
  `callCount`, `controlFlowProgramCount` equals `weaponCount`, and
  `unresolvedArgumentCallCount` and
  `luaOverloadBindingReverseRequiredCallCount` are 0; `ranged_script_programs`
  has no `conflictingPrograms` or `missingPrograms`.
- A source identity (`sourceExeSha256`, `sourceSkillSha256`,
  `sourceServerSha256`, `custom_gauge_options` `source.*Sha256`) must be a
  lowercase hexadecimal SHA-256; which source it names is the pack's matter.
- `animation_partitions` `profiles` and `reaction_timing` `units` need a row
  for every unit of every loaded pack (the declared unit count).
- `overlay...Count` fields are no longer read; a distribution may keep them
  for its own checks.

A distribution that exports original content checks its exact rows and
identities itself, on its own export.

Other exact values a pack must still copy: `special_camera_profiles`
`runtimeStatus`, `current_camera_programs` `claimStatus` and every camera
program's `controlFlow.claimStatus`; `skill_hud` `inactiveProgress.resource`
(`<namespace>:textures/<root>/skill-ui/0734.png`); `weapon_reload`
`sourceUpdatesPerMinecraftTick` (3); `content_missile_models` fallback branches
(`mdrs875.mod`; `mdrs#5.mod` at scale 10). Fixed record shapes: camera
triples, six model slots in `fang_launch` and `funnel_actors`, four display
groups, four auxiliary option values, seven-value rush tuples, four-value
control tuples and 48x48 skill icons.

### Placed destructible supports

Host-data profile `combatcontent:map-supports/1` binds destructible scene
instances to the collision cells of a placed map. The payload contains one
`dimension` content ID, an integer block `origin` triple and `supports`.
Each support has a unique `id` and one or more `carriers`. A carrier has an
integer `cell` triple relative to the origin and the expected host block ID
in `block`. A cell can belong to exactly one support within the document.
There may be one binding document per dimension in a map pack.

The runtime compares the actor's actual physical support with the block hit
by the independent downward support probe. Both contacts must name the same
support instance and match their declared blocks. The map continues to own
block collision and removal. An occupied former footprint cannot masquerade
as lost support.

## Collectible packs

Minecraft hosts can load folder packs from `capsulearena/collectibles/`.
Each folder contains `pack.mcmeta`, `capsulearena-collectibles.json` with
`schemaVersion: 1`, and the corresponding Minecraft `assets/` and `data/`.
The catalogue is loaded at startup. Use the same catalogue on server and
client and restart both when changing registered IDs.

- `figureEntity` names the registered entity type for this folder's
  `figures`. Each figure declares a namespaced `id`, positive `unit` number,
  `name`, `rank`, `ready` boolean, `bounds.min` and `bounds.max` xyz vectors,
  and a namespaced `mesh` resource. The mesh is a gzip JSON frozen indexed
  mesh. Its groups contain positions, normals, UVs, triangle indices, texture
  name, bone, colour and emissive flag. Textures live under
  `textures/figures/` in the mesh namespace. Provide `base.png` there. Use a
  `minecraft:item/generated` model with a pre-rendered icon to keep inventory
  pages from loading the figure meshes. Packs can also provide a
  `minecraft:builtin/entity` item model for a 3D preview. A saved figure
  retains its entity type ID, integer `Unit` and pose. The creative catalogue
  shows initial forms.
- A `records` entry declares its namespaced item `id` and `song` registry ID
  in the pack's vanilla `data/<namespace>/jukebox_song/`. An optional `sound`
  declares the sound event ID to register for that song. Supply the sound
  mapping, streaming Vorbis audio, item model and language file in `assets/`.
  Entries can supply `stackSize`, `rarity` and `foil`. An entry without a
  song keeps its item ID available for existing saves.

The server can use the same catalogue and `data/` without the client media.
The optional `files` map records SHA-256 digests for distribution verification.

## Scoped camera overlay

Available from Capsule Arena v0.1.22. A Minecraft resource pack can provide
`assets/capsulearena/hud/scope_overlay.json` to draw a model below the aiming
reticle and battle interface while the local camera is scoped. Packs may omit
the file. Existing model and animation readers resolve the resource IDs and
material textures.

- `version` is the integer `1`.
- `model` and `clip` are resource IDs for the rigid overlay model and its
  looping animation. The model is authored in camera space with Y up and
  positive Z away from the eye.
- `distance` is the positive distance ahead of the eye in the model's units.
  `playbackRate` is a positive multiplier of the clip's 30 frame-per-second
  clock.
- `scale` defines the envelope evaluated at 60 updates per second.
  `initial`, `engageTarget`, `settled` and `releaseThreshold` are positive
  and satisfy `engageTarget < settled < releaseThreshold < initial`.
  `engageRate` and `releaseRate` are fractions in `(0, 1]`. On each
  engagement update the scale moves toward `engageTarget` and stops at
  `settled`. The hidden release phase moves toward `initial` and re-arms
  at `releaseThreshold`.

The projection uses the field of view and physical viewport aspect ratio.
GUI scale does not resize the model. Texture opacity and per-mesh blend
modes are honored before the reticle and weapon strip are drawn.

## Melee tracking distance option

From Capsule Arena v0.1.24, custom movement schema 7 accepts the optional
`meleeTrackingRangeMultiplier` runtime key in `optionDefinitions`. The
selected loadout applies its deltas and per-option clamps in the declared
order. Melee tracking multiplies the weapon's raw range by the resolved
value before comparing it to accumulated source movement. The multiplier
defaults to 1 when older content omits the option.

Terrain regions can set mask `0x40000000` at a destination. When its target
unit reports grounded contact, ordinary melee uses the direct swing.
