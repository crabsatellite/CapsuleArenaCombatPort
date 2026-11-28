# Offline glTF content producer

This independent tool converts an explicitly selected glTF2/GLB scene and motion
into the combat-content protocol. The runtime never loads glTF, ImageIO or this
tool. Use a Java21runtime; all tool/test launches are headless.

This first profile preserves rigid node hierarchy, mesh instances, triangles,
normals (or standard flat-normal expansion), UV0, unlit base colour/PNG8textures,
alpha coverage, double-sided state and independently timed TRS components.
STEP/LINEAR/cubic-Hermite keys keep their original binary32seconds and separate
sampler inputs; no resampling or integer-tick rounding is performed.

The selected profile now preserves four-influence skins/joints/inverse-bind
matrices and POSITION morph targets with optional NORMAL deltas and mesh default
weights. Node-level morph weights and conflicting defaults across selected meshes
are refused rather than guessed. PBR/default materials, vertex colours, compressed/sparse accessors,
cameras, mipmapped/distinct min/mag filters and mirrored wrapping remain
explicit unsupported errors. Do not strip them or claim a simplified conversion
preserves their appearance. Selected unsupported data refuses the whole candidate.
No whole glTF/reference-renderer or native-game visual parity is claimed.

Supply a`combat-gltf-import-plan`v1 (or v2 when morph weight tracks are needed)
with explicit IDs, scene, source-to-target matrix, default filter for
implementation-defined missing sampler values, numeric node/primitive-to-local-name
mappings, socket matrices and action/animation IDs. Plan v2 additionally carries
explicit normalized morph target weight tracks; the converter never invents them
from a static mesh weight.
The constant basis is a dedicated root; local animation data is not decomposed
or silently flipped/scaled. Source names are retained as provenance, not guessed
as semantic bones. All source files remain read-only and local to the selected
asset folder; HTTP/absolute/path escapes are refused.

CLI arguments: `source.glb plan.json NEW-output-directory [binding-pack]`.
The optional binding pack is a normal manifest/hash transport of user-authored
gameplay documents. It may refer to the imported IDs: dependency validation occurs
on the complete merged candidate, before output publication. Collisions reject.
No original-game source, model, texture or rule is bundled by this tool.

From the host project, use its canonical`mod-build.ps1 gradle
:gltf-content-converter:run --args='...'`entry. The tool also has independent
Gradle settings/build. Every result includes input hashes, chosen basis/mappings,
material disposition and output identities in`import-report.json`; license text
is a caller declaration, not proof of rights. Existing output directories are
never overwritten. The importer runs outside the game, not on resource reload.
