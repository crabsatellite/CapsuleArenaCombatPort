# Combat Content Runtime — experimental0.14

Independent Java21 composition/execution library. Depends on the same content
protocol and zero-runtime-dependency combat kernel, not Minecraft, source-game
tables/models/scripts, internal testing infrastructure or network/file discovery.
The existing pure ActorDocuments/WeaponDocuments/ActionClockDocuments bridges
live HERE; compatibility and authored actors use the same classes, not copies.

When a host supplies an `epoch_seconds32` status clock, it must provide an
authoritative simulation clock. The Minecraft adapter derives seconds from the
world's non-negative `gameTime` ticks (20 ticks per host second); it never reads
wall-clock time for combat, status expiry or replay-sensitive behavior.

`HudLayout` composes immutable atlas/glyph quads from a `HudDocument`, physical
viewport and explicitly typed scoped inputs. Shared snapped parent containers
keep gauge/frame/text alignment coherent; repeated weapon rows are positioned
as one group. `ActorHudInputs` supplies registered read-only HP/boost/ammo/
recovery/cooldown/selection/form/key facts. Host key labels are caller inputs;
no artwork, host font, script, resource writer or UI/gameplay timer is owned by
this library. Additional source binding programs and complete UI behaviors
remain explicit capabilities rather than implicit approximations.

ActorAssembly resolves explicit actor/appearance/actions/named weapons and
registered delivery/damage IDs before installation. ActorExecution owns one
standard actor's action/momentum/resource state, returns delivery receipts and
immutable views; hosts own HP, collision, content availability and hit admission.
Rendering uses read-only kernel projection plus explicit layered local tracks
and one final hierarchy/socket pose. There is no renderer-owned gameplay clock.
Directed forms declare ordered clock advances per host step; installation binds
the clock's binary32 time quantum to that cadence. Projection uses the same
sampled transitions without dispatching controls or mutating the owner. Motion
coasting still precedes the clock group: arbitrary source-native motion/clock
interleavings and native admission/status policies are not certified here.

Current standard capabilities are intentionally bounded: ground movement/jump/
boost, single-action weapons, straight projectiles/melee contact and explicitly
flat damage admission. Unknown handlers/marker consumers/chains fail, not guess.
This does not certify complete migrated mechanics or source/native parity.

FormAdmissions is the one read-only admission consumer used by authored execution
and the private compatibility adapter. Explicit authoritative host vitals and
named persistent magazines supply facts; absent facts refuse gated requests.
Refusal performs no execution mutation. Native status/notification/readiness/
skill admission remains outside these predicates, not approximated by them.

The original workshop pack is in the sibling protocol examples. No public
license, rights clearance or release is selected by this private increment.

ContentCatalog is a separate durable DEFINITION owner, not an actor controller.
Hash-addressed raw member objects and generation manifests precede atomic active/
default publication. Old generations remain explicitly addressable after JVM
exit; only resolved generations enter a bounded cache. Catalogue listing does
not eagerly parse all models or impose the old64program restriction. A separate
runtime root owns its own writer lock. There is no automatic distribution, old-
format decoder, version deletion or world/save discovery; unsupported inputs
refuse without substituting current definitions.

Independent retained status owns its originating binding, timestamp and status
clock across model/form replacement. Epoch-second clocks are authoritative host
facts, never a shared System time read or client claim. Strict expiry/explicit
normal acknowledgement clears protection without cancelling the current form
or active movement owner. Restore checks the duplicated immutable clock
projection before rebinding a single owner. Existing programs omit null status
and keep their old views. See SPEC's independent-status section for exact scope.

ModelEffect is an immutable, explicit-age projection through the existing pose
sampler. It owns no live combat, particle, collision or wall-clock state. Its
host submits declared world-snapshot feedback at real release/admitted-contact
events; unknown references/timebases refuse installation. Original model effects
are executable presentation, not proof of native particle/audio conversion.

FeedbackProgram composes optional model/audio data under one event/timebase,
while retaining direct model-effect compatibility. HostPlaybackAdmission is one
scope for actual host-play calls: nested unowned calls mask outer voices, failed
loads notify the captured owner, and observation returns the original future.
It creates no sound engine, queue, retry or duration timer. Compatibility and
original content use the same implementation; native resource/slot rules remain
adapter policy. See protocol SPEC23 and the runtime audiovisual section.
# Declared model poses

`DeclaredModelPose` executes an explicitly supplied ordered `ModelRigDocument`
through the shared kernel history/composition. Its finite affine profile retains
independent load references and earlier/current versus later/preceding parent
selection. Callers supply complete local matrices/SQT and the expected revision
to `advance`; `pose(model)` supplies the committed mesh/socket matrices without
advancing a clock or applying hierarchy twice. Stale/invalid candidates refuse
before publication. Protocol storage can retain opaque values that this backend
does not execute. ActorAssembly can now explicitly bind a `model_rig` through
assembly v6. ActorExecution retains one history per declared form; authority
commits at the content-declared cadence and releases from that same pose. Views
include immutable rig/revision/word checkpoints, restored with complete domain /
generation binding before publication. Pure predictions do not mutate history.
This does not implement complete source meshes/materials, weighted deformation,
native subframe event ordering or every source retarget/transition policy.
