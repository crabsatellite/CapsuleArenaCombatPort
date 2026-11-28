# Combat Content Protocol — experimental 0.31

`TacticalAiPolicy` validates `combatcontent:tactical-ai/1` documents carried by
the existing hashed `host_data` member. The runtime supplies capability-based
target and weapon selection. Host observation, navigation and admitted control
requests remain explicit adapter responsibilities. See the tactical AI profile
in SPEC.md.

`hud` members now declare external atlases, explicit glyph metrics, source canvas,
viewport anchors/shared containers, repeated weapon panels, nine-slice/cropped
gauges and typed visibility/text inputs. HUD v2 additionally declares an
optional sprite-only world panel bound to a semantic presentation socket.
Presentation v2 optionally selects a HUD; v1 encoding is unchanged. The runtime
supplies pure physical-pixel plans and actor-state bindings; the host draws their own artwork/fonts without a
Minecraft widget/font fallback. Complete source UI programs, interactions,
minimap, shaping and camera/cinematic composition remain separate open work.

`model_rig` is now an explicit hashed pack member. Assembly v6 can opt into a
declared-order model evaluation policy by rig ID; absence preserves v1..v5.
The runtime actor owns its form-local histories and commits before sampled
weapon release. Renderer predictions read detached checkpoints. This adds no
implicit mesh format, affine decomposition, native event policy or skinning.

PresentationProgramDocument stores ordered initialization/action event groups,
logical handlers, shared descriptors and action-local resource bindings. It is
an interchange document, not a script VM, scheduler or new FolderPack kind.
Execution requires a backend's explicit handler/parameter contract; opaque
extension IDs do not imply supported execution. See SPEC.md.

CCMD MeshDataDocument stores exact mesh attribute/index banks, draw descriptors,
material channels and bounds independently from model-rig references. Backend
admission, texture resolution and shader policies remain explicit. This stored
data format does not add a public pack model kind or certify generic rendering.

Standalone model-rig documents now carry ordered hierarchy and independent
stored references as exact binary32 words. They are adapter inputs, without
changing existing model/animation codecs or adding a pack-registry model kind.
Geometry/material loading and actual backend admission remain separate; see SPEC.

Animation v3 adds explicit finite degenerate interval profiles for collapsing /
mirroring presentation parts. Version 1/2 and static model/pose contracts retain
their prior admission rules. See SPEC.md; the reference host is currently unlit,
and this does not certify lit/skinned rendering or source-game content rights.

An independently defined content interchange contract. It has no game loader,
renderer, original-file decoder, executable, network client or proprietary data
dependency. A content author can implement a writer using this specification
without studying another application's formats.

The current implementation reads **local folder packs, rigid models, external
weighted-skin and morph members, local-TRS animations, explicit affine poses,
RGBA8 textures, presentation bindings and sampled action-clock/signal documents
and reaction lifecycle definitions**.
Texture members are independently encoded CCTX v1 documents, not a source game's
format or an image-library dependency. Complete texture linking is required;
missing references fail rather than showing a fallback. The reference host also
executes authored actors, weapons, directed forms, guidance and declared impacts/
reactions through these documents. Morph v2 phase-weight tracks are sampled by
the existing owner phase; complete source-game conversion, dynamic
status/skill/effect definitions and full native behavior remain open.
Loading an arbitrary model does not invent a playable machine's combat bindings.
The document versions are experimental and
not yet a stable public compatibility promise.

See [SPEC.md](SPEC.md) for exact semantics and rejection rules. The geometric
probe in `src/test/resources/original-probe.cmodel.json` is an authored test
fixture, not a converted third-party asset or a finished playable machine.

## Build independently

Requires JDK 21, Gradle 9.2.1 and Maven dependencies Gson 2.10.1/JUnit 5.10.2.
From this folder, `gradle test jar` uses only this folder's settings/sources.
The enclosing development project can also run `:content-protocol:test` and
`:content-protocol:jar`. Its verified infrastructure gate remains in effect.
P02 explicitly adds this library to the enclosing host runtime and packages
only its code through Jar-in-Jar. Examples/tests and external content are not
library resources or implicitly embedded content. The library does not depend
on that host or its rendering/gameplay classes.

## Import API

`examples/action-training` is a complete hash-declared ACTION-ONLY pack. No model,
original file or executable is required to load it. `pack.actions()` returns
immutable `ActionDocument` values with explicit clock timing, rate/gate controls
and named numeric signals. This library does not execute those signals or depend
on the combat kernel. The host's pure `ActionClockDocuments` bridge can compile
them into the SAME sampled clock used by its private compatibility adapter.
Signal handlers/parameter units, actor admission and gameplay remain host contracts;
loading an action document is not a fully playable machine/imported attack.

```java
FolderPack pack = FolderPack.load(userSelectedDirectory);
ModelDocument model = pack.models().get(new ContentId("example:probe"));
byte[] normalizedDocument = ModelCodec.encode(model);
```

`examples/articulated-probe` is a complete authored folder pack: one clip, two
same-clip actions with mutually exclusive tool meshes, and a moving socket.
`AnimationPlayer` receives explicit caller time and emits identified markers;
`PoseSampler` samples an immutable hierarchical pose. A renderer does not
advance an action merely because it happens to draw another frame.

`ReadOnlyPresentation.Driver` is a separate pure view for hosts that ALREADY own
their action clock: explicit semantic mapping + owner epoch/position/extent ->
authored clip/pose/visibility/socket frame. It never advances or normalizes that
owner, wraps a loop, restarts an action or dispatches markers. Repeated reads at
the same cursor produce the same immutable result. This is not a gameplay clock.

`PoseDocument` preserves an explicitly selected complete static pose, in local
or model space. It does not overwrite the model's local hierarchy or animation
base, infer a default pose, decompose shear, or execute a gameplay transition.
`PoseSampler.sample(model, pose)` applies that pose; the existing animation API
keeps its original behavior. The example includes both spaces and mirrored draws.

`pack.json` declares each model's logical ID, kind, relative path and SHA-256.
Only declared local members are read; no filename guessing, URL downloads,
script execution or fallback to other directories. Parse failure does not
register a partial model. Consumers should install a completely validated
pack atomically and hold their own generation/lifetime tokens.

## Rights and publication boundary

Draft0.19 adds strict CCAU PCM16 assets and composite model/audio cues. One
assembly v5event can reference either a direct model effect or a composite cue.
All old member bytes remain. The original audiovisual workshop variant supplies
small authored mono/stereo tones; it contains no original sound file. See SPEC23
for audience, gain/timebase and unsupported-mode boundaries.

Draft0.18 adds timed authored model effects and assembly v5release/admitted-hit
feedback. Model-effect v2 can also render a bounded deterministic authored
particle profile through the same host age; it is not a native particle reader
or gameplay clock. V1..v4bytes remain when feedback is absent. See SPEC22 and
the wholly original workshop pulse/feedback example. Native particles,
attachment/trails, audio and HUD still require separate work.

Draft0.17 adds assembly v4 explicit independent status lifetime and normal
acknowledgement. Form/model replacement cannot rearm an originating status.
Host-step, host-supplied epoch-second and explicit-ending policies are distinct;
old v1/v2/v3 encodings remain. See SPEC21 and the original retained workshop
examples. Full skill effects, modifiers and feedback remain separate work.

Draft0.14 adds assembly v2explicit angular-guidance parameters/cadence/target/
release policies. Unchanged non-guided assemblies retain their v1encoding.
Guidance is not inferred from a missile name/model. The additional workshop
guided program uses original author-chosen values, not a native source preset.
Native selection/random range-reset/status consumers remain separate. See SPEC18.

Draft0.13 adds explicit PackInput transports plus strict catalogue/bootstrap
metadata. All transports use the SAME FolderPack parse/bind rules. A durable
store can preserve exact declared input bytes; canonical reconstruction is NOT
a substitute for noncanonical source bytes. No script execution or remote asset
discovery is added. See SPEC17; existing model/action/form versions are unchanged.

Draft0.12 adds declarative form admission: a bounded conjunction of explicit
health-percent, named magazine-full/minimum-round or disabled predicates. V3
edges carry these conditions; older v1/v2 bytes remain unchanged when unrestricted.
No source condition code, source slot number, cost or status is inferred. See SPEC16.

Draft0.11 adds explicit ordered clock cadence to directed forms. V1 retains one
clock advance per host step and unchanged encoding. V2 declares1..16advances;
the runtime performs each advance in order, including mid-step rate changes.
The original one-way workshop example uses3advances; no original inputs are used.
This does not add native form admission/status/skill policies. See SPEC16.

Draft0.9 adds explicit AssemblyDocument composition and ordered local-node pose
layers. Folder and explicit selected-byte transports share validation. Workshop
is wholly original geometric content with model/clip/action/weapon/actor/handler
references; it does not select a numeric original unit or import old art.

Draft0.8 adds common `ActorDocument` form inputs and named weapon linkage. The
original actor-training pack is model/action/table independent; it does not
select a render/damage/AI/form-transition handler or spawn an entity. See SPEC14.

Draft0.7 adds `WeaponDocument` common resource/contact inputs and hashed weapon-
only packs. The original `examples/weapon-training` uses explicit units/time;
it does not guess a delivery/action/HP handler or install an actor. See SPEC13.

A new encoding does not change rights in the encoded content. The pack license
field records a declaration; neither it nor a matching hash proves permission.
Consumers and exporters must retain applicable third-party notices and review
their authority to redistribute each input/output. A converter belongs outside
the runtime and must report unsupported/lossy semantics rather than hide them.

This module currently lives inside a private development repository. Neither
this README nor a successful standalone build certifies a public release,
complete source-provenance audit or permission for any other repository files.
No public project license has been selected by this increment. The original
probe is currently private example content (`LicenseRef-Private-Original-Example`).

## Explicit interval pose profile

Animation v2adds held inclusive intervals and raw binary32SQT tracks, while old
v1constructors/encoding remain supported. The existing ordinary/layered pose
entry points consume both with one owner per node. The raw profile preserves
near-unit quaternion coefficients; it does not normalize or invent a rig, rest
pose, source clock, model hierarchy or world-unit conversion. See SPEC.md for
exact numeric/validation rules. The optional private source adapter is outside
this library; no source decoder/game classes/assets are required to author or
consume these documents. A standalone curve document still needs the model/rig
contract required by its consumer; it is not a complete playable actor by itself.

## Stored animation rig metadata

AnimationRigDocument stores local/model reference matrices, independent base SQT
and transition-only curves for affine active poses. It never decomposes matrices,
normalizes reference quaternions or guesses parents. A rig-only pack closes its
animation references but supplies no geometry/presentation. Source aliases and
source-layout equality proofs belong to optional adapters outside this library.
