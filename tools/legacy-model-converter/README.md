# Optional legacy-model geometry converter (private, experimental)

This OFFLINE tool depends on the neutral protocol library. Neither the host nor
the protocol depends on this tool. It compiles the exact existing seven decoder
sources from `src/main/java/dev/capsulearena/format`, rather than maintaining a second
production decoder. Moving decoder ownership out of the host is a later step.
No game, native executable, Lua script, network fetch or content discovery runs.

The animation-curve mode additionally compiles the existing ANI parser/data
classes. It never introduces a second binary decoder or animation player.

`--model-programs <recipe.json> <NEW-directory>` extends `--model-inputs` with
compiled initialization/action events, shared/local resource identity and OBS
material inputs. It writes index profile3, neutral presentation documents and
PRIVATE semantic bindings. It qualifies the old consuming APIs at conversion;
the selected runtime materializes those APIs without invoking the OBS decoder.
This does not create another event executor or change event timing. Original
bytes remain loaded for reference identity, and unmigrated domains retain their
old dependencies. A semantic certificate checks conversion output consistency;
it is not independent proof of arbitrary converter output or content rights.
Profiles1/2remain supported; invalid declared inputs never fall back to raw data.

## Current mode is deliberately incomplete

`--geometry-preview` outputs a loadable **untextured white rigid geometry pack**
and a private `conversion-report.json`. It never claims full material, animation,
event, visibility, physics, collision, effects, gameplay or original visual parity.
`fullMigrationReady` is always false. Unsupported non-geometric semantics are not
silently treated as complete. This does not activate/replace a live player model.

Supported now: minor-5 model layout, rigid hierarchy including helpers, exact
source node order/index-based neutral identities, explicit uniform unit scale/
optional Z reflection, affine matrices including shear (no TRS decomposition),
per-material triangle splitting, UV and unit-normal conversion, caller-selected
triangle reversal. Duplicate original names remain separate by index. Weighted
meshes, bad/missing/overlapping face ranges, bad material references, singular or
inconsistent bind transforms and zero/nonfinite normals are refused, not flattened.

All original node names/flags/material words and inverse-bind matrices belong in
the PRIVATE report, not generic runtime fields. Reported float words are raw IEEE
754 bits in eight-digit hex, preserving nonfinite values and signed zero without
placing non-JSON numbers in the report. Input SHA-256 and opaque embedded-tail
range/hash bind the source; source files themselves remain external and unchanged.
Report metadata is not proof of rights or a promise of a future complete mapping.

## Explicit command

Through the canonical root wrapper:

```
mod-build.ps1 gradle :legacy-model-converter:run --args="--geometry-preview <source.mod> <NEW-directory> <namespace:id> <units-to-blocks> <identity-z|reflect-z> <retain-winding|reverse-winding> <license-declaration>"
```

All arguments are required; output parent must exist and output directory must
not exist. No guessed unit scale, flipped axis, original name, material/texture
fallback or license declaration is inferred. A verification recipe of0.01blocks
per source unit is NOT a calibrated gameplay movement/model scale. Camera and
input conventions do not follow from this model geometry conversion.

`C = unitsToBlocks * diag(1,1,zSign)` converts positions. Normals use the normalized
inverse transpose (uniform units cancel); explicit normalization count is reported.
Node matrices use `C * transpose(sourceRowMatrix) * inverse(C)`. Flat storage is
unchanged by the row-major/column-major transpose interpretation. Winding is a
separate required caller instruction, never guessed from a filename or normal.

Serialized LocalTM hierarchy is checked against static WorldTM at every node:
allowed element residual `1e-5 + 1e-6 * abs(expected)` in output units. A mismatch
is refused, not hidden by deriving a different hierarchy from world matrices.
Normal correction and accepted floating-point residuals are recorded explicitly.
Source budget64MiB; counts<=4096, output vertices<=100,000, document<=16MiB.

The report is written first, model next, hashed manifest LAST as a commit marker.
On semantic refusal return2 and write only a refusal report, never a pack. On
success return0 means **geometry produced**, not migration complete. Existing
output directories are never overwritten. Incomplete outputs must not be reused.

## Verification boundary

Four compact JVM groups cover an authored binary fixture, all transformed
triangle/normal/hierarchy values, duplicate source names, rejection families,
codec/folder loading, report/source identity and non-overwrite behavior. Selected
real source files require separately hashed conversion reports and independent
raw-byte geometry replay. Pure conversion is not a real-client render gate.
No extra Minecraft process is needed while `src/main` and the protocol stay
unchanged. Live-provider or renderer activation will require the actual-client
and applicable native behavior gates before replacing the old path.

P03 remains IN PROGRESS: texture/material linking, exact animation/OBS conversion,
skinning where required, sockets/actions and full compatibility reports are not
implemented by this geometry-only increment. No public release is authorized.

## Explicit stored-pose mode (P03b)

The old `--geometry-preview` behavior remains strict. New `--geometry-poses`
accepts the same seven following arguments plus a required distinct `<pose-id>`
at the end. It writes the original converted LocalTM hierarchy in the model AND
all converted stored WorldTM values in `stored.cpose.json` (`space=model`).
Neither source matrix is derived from/replaced by the other. Differences are
reported as `PRESERVED_DIFFERENCE`, not suppressed or inferred as a source bug.
The hashed manifest includes both members and is still written last.

The consumer MUST explicitly select that pose; no implicit spawn/default or
animation-base change occurs. Known source5483 has a distinct node15 and is
representable in this mode while its old strict conversion remains refused.
This preserves static data, NOT animation timing, material parity, full model
playability or knowledge of when the original application uses each state.
`fullMigrationReady` remains false. Source/converted third-party content stays
local/private. Protocol version0.3 library and tool version0.2 remain experimental.

## External static texture import (P03c)

`--texture-import <source.png> <NEW.ctex> <namespace:id> <nearest|linear>
<clamp|repeat-U> <clamp|repeat-V> <license-declaration>` decodes a bounded static
8-bit RGB/RGBA PNG offline into CCTX v1. It does NOT import an original material.
Animated PNG and nontrivial iCCP/gAMA/cHRM profiles are refused, not silently
flattened. Input32MiB, side4096, pixels4,194,304. Transparent RGB, straight alpha
and row order are retained. Existing output/report files are not overwritten.
Reports bind source, decoder, raw RGBA and output hashes; license metadata is
not permission proof. The runtime library never loads an image decoder.
# External PCM import

The optional `--audio-pack <recipe.json> <NEW-output-directory>` command reads
explicit, hash-qualified RIFF integer PCM WAVE inputs. It accepts mono/stereo,
8/16-bit, 8000..192000 Hz, one data chunk and complete frames. PCM16 bytes are
unchanged. Unsigned PCM8 expands exactly to signed16 with `(sample-128)<<8`.
No codec, resampling, mixing, trimming, gain or timeline repair is inferred.
Ancillary RIFF chunks are skipped; this imports samples, not loop/cue behavior.

Recipe v1 has exactly `schemaVersion`, `licenseDeclaration`, `inputs`. Each
input has exactly `input` (absolute or relative to recipe), `sha256`, `id`
(neutral ContentId) and `event` (host namespace/event). Identities must be
unique. All inputs validate before output creation and are re-read/hash-checked
when written. A failed write leaves an undiscoverable partial folder without
the final `pack.mcmeta`; it never overwrites an existing folder. A declaration
records the user's assertion and does not grant asset rights.

Run through the enclosing guarded task:

```powershell
.\mod-build.ps1 gradle :legacy-model-converter:importAudioPack '-PaudioImportRecipe=C:/local/recipe.json' '-PaudioImportOutput=C:/local/new-pack'
```

Output contains independent CCAU v1 assets, ordinary host `sounds.json` bindings
with `replace:true`, and a per-input conversion report. The private source
recipe generator `scripts/prepare_arena_external_audio.py` binds the existing
archive-equal PCM and retained original ASI-decoded WAVE evidence. It inventories
missing decoded inputs and streaming exclusions explicitly. Neither that recipe
nor generated third-party audio belongs in a public framework export. The
Minecraft/protocol/runtime do not depend on this optional tool.

## External interval curves (P03h)

Run the optional source adapter with `--animation-curves <recipe.json> <NEW-output-directory>`, or:

```powershell
.\mod-build.ps1 gradle :legacy-model-converter:importAnimationCurves '-PanimationImportRecipe=C:/local/recipe.json' '-PanimationImportOutput=C:/local/new-pack'
```

Recipe v1 requires exactly `schemaVersion`, `licenseDeclaration`, `inputs`.
Each input has `input`, `sha256`, `sourceResource`, neutral `clip`/`rig` ContentIds,
and explicit `ticksPerSecond`. This host compatibility adapter uses30source
frames/second; the generic protocol has no implicit game rate. The optional
converter accepts the bounded version3layout with a positive terminal index,
checks the entire extent and refuses unknown tails, malformed counts and
unsupported curve domains. All candidates validate before output creation;
source hashes validate again at commit. `pack.mcmeta` is the final marker.

Rotation-keyed nodes export their literal scale/rotation/position intervals to
AnimationDocument v2. Source names remain only in the private conversion report;
neutral nodes use indices. Affine-only nodes export the literal LocalTM. Their
other keys may still affect transitions, so the report counts them as retained
original metadata. No source hierarchy, rest SQT, WorldTM, binding, animation clock,
unit/axis conversion, model, material, event or skinning is inferred here. `rig`
is an explicit local curve-vector contract, not a generated ModelDocument.

The private compatibility resource index at
`assets/<namespace>/animation-curve-inputs.json` binds a source resource/hash to the
converted resource/hash and clip/rig IDs. The existing animation loader parses
the original metadata, validates every selected interval/coefficient exactly,
then uses copied external curves in its existing AnimationClip. Original parsed
bytes and converted input keep distinct identities. Original action byte fences
are not disabled. An invalid explicit mapping refuses the load, with no fallback;
unmapped clips retain their ordinary path. This transitional input deliberately
still requires original metadata; it is not complete ANI externalization.

## Complete rig metadata inputs (P03i)

`--animation-rigs <recipe.json> <NEW-output-directory>` uses the same qualified
recipe and private30Hzbinding domain. Guarded task:

```powershell
.\mod-build.ps1 gradle :legacy-model-converter:importAnimationRigs '-PanimationImportRecipe=C:/local/recipe.json' '-PanimationImportOutput=C:/local/new-pack'
```

It additionally emits neutral AnimationRigDocument metadata and a private
alias/layout proof. Stored local/model matrices, base SQT, name order/padding
and rotationless transition-only channels remain distinct. The private proof
contains only the13-byte source header and fixed name cells; typed metadata and
curves are projected back through the shared source-layout encoder and must
reproduce the source bytes exactly. The runtime selected loader then builds its
animation data from these inputs without ZoaAniParser. Original reference bytes
remain loaded only for hash/equality validation; other raw-ANI consumers and model
hierarchy/materials/skinning are outside this mode. This is not original-free game
loading or a full model converter. Public protocol documents contain no aliases,
source byte layout, native IDs or source-name assumptions.

Within a newly owned candidate, identical hash-addressed layout-proof members
are reused byte-for-byte; a differing or linked existing member is refused.
This does not allow overwriting an existing output directory. The private fixed
catalogue/pose adapter can select the same complete inputs with the explicit
startup property `capsulearena.animationInputs.directory=<folder>`. It validates
and freezes the whole declared closure before activation; it has no hot reload
and cannot supply the class-loader's original reference bytes. Unmapped sources
retain the raw path. Snapshot admission defaults to64MiB; the explicit startup
property `capsulearena.animationInputs.maxBytes` can select a budget up to256MiB.
Oversized closures and invalid budgets are refused before activation.

The converter now selects animation v3's explicit degenerate profile for zero /
sign-changing raw scale or singular stored affine data. All source values,
intervals and layout projection remain exact. Previously supported inputs keep
their existing v2bytes; no clamp or input filtering is used. This fixes the
199-source candidate previously refused in P03j; it is not whole-corpus/model
or lit/skinned-renderer acceptance.

## Ordered model-rig reference inputs

`--model-rigs <recipe.json> <NEW-output-directory>` exports only ordered model
references. A version1recipe declares `licenseDeclaration` and `inputs`; each row
requires `input,sha256,sourceResource,rig,model`. All sources/IDs qualify before
output creation. Identical shared rig identities reuse a byte-identical member;
differing content under one identity is refused. Existing output folders are
never overwritten. Guarded task `importModelRigs` takes `modelRigImportRecipe`
and `modelRigImportOutput` properties.

Documents use neutral node IDs and exact raw binary32 reference words. Original
names, geometry, materials/properties/bounds and OBS remain in the private source
adapter. The source model manager validates all rig bits/order/parents and then
constructs its existing Baked references from the new data, with separate loaded
source/rig identities. It still parses the MOD for geometry/material/OBS and
reference comparison; no whole-model or no-decoder claim follows. New public
model-rig metadata is not yet a PackManifest model kind. No asset permission is
inferred from a recipe declaration or successful conversion.

## Complete typed model inputs

`--model-inputs` uses the same recipe as `--model-rigs`, writing a version2
private mapping with rig, CCMD geometry/material/bounds and small source layout
binding members. `importModelInputs` is the guarded task and uses the existing
modelRigImportRecipe/modelRigImportOutput properties. Every input qualifies
before the owned new folder is created; only identical shared members reuse.

The source geometry prefix is encoded from the typed data and private alias /
property cells, then compared byte-for-byte with the loaded reference. Selected
client loads construct the existing model objects without ZoaModParser; actual
per-thread entries must be zero. Raw and rig-only profiles remain in the same
session, with no fallback for a bad declared full input. Source bytes and OBS
(including material overrides) are still required. Fixed-domain consumers /
union carriers are not implicitly migrated. No complete generic model/skin/
shader/pixel or original-free/public-distribution claim follows.
