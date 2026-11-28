# Standard actor execution contract — draft0.4

The host explicitly supplies a validated ActorAssembly/capability registry and
one Input per declared step. Only0.05seconds/step and up to9named weapon roles
are supported by this standard controller. A common parameter is not a guessed
handler or final motion; assembly response/substeps/collider/jump parameters are
mandatory. Body attack/defense are not inferred into the explicit flat-damage
handler; alternate formulas require registered implementations.

Per step: update each magazine recovery/cooldown; release a completed action;
admit selection only while no action is active; resolve locomotion/gauge and
explicit momentum subupdates; admit an action only on available pool/cooldown;
advance the SAME sampled kernel once; consume/return each named delivery signal
once by action epoch/ordinal. Already-admitted bursts may continue at clamped
zero ammo; no extra request-time burst or duplicate model marker dispatch.

Locomotion age and attack are separate declared pose channels, not competing
writers. Final local transforms are layered in order and hierarchy/sockets are
resolved ONCE. Projectile emission samples the same completed owner pose, then
the host applies its collision-resolved world root. Render partial steps use
SampledActionClock.project and never dispatch, spend, resume or advance an owner.

Stop cancels action/input eligibility and motion. Restore validates configuration
domains and kernel state, never replays consumed signals. Content generation,
HP/death/armor/invulnerability, collision, targets, networking, audio/VFX, advanced
skills/statuses/form lifetimes and native scripts remain explicit host policies.
The standard host's flat rule makes one attributable vanilla hurt call; receiver
admission may reject it. This is not an implicit native damage formula.

An optional explicit ActorProgram resolves a directed form set using the SAME
assemblies, sampled clocks, recharge and momentum operations. ActorExecution is
still the sole state owner. Forms contains current logical form, edge epoch,
latched edge/clock and immutable projections of all persistent resource banks.
Single-assembly views omit this optional field and retain their old API values.

ENTRYcommits target form before the animation; RELEASEcommits on completion or
interruption. Visual assembly remains separately latched as authored. Host vitals
preserve absolute HP with target-max clamp; shared gauge is clamped, never refilled.
All form banks advance, while transformation holds gauge and locks active inputs.
The form edge declares1..16ordered sampled clock advances per host step, with
exact binary32 time-quantum validation. Mid-step rate writes affect subsequent
advances. Projection scales its partial-host interval by that count without
dispatching controls or changing the owner. Resource banks still tick once per
host step, not per clock advance; motion coasting precedes the clock group.
This is not a configurable native motion/clock interleaving scheduler.
Reload/stop/restore never invent a reverse edge or replay a transition/delivery.
Explicit admission conditions are read BEFORE any form/clock/epoch/pool mutation.
Named magazines come from this same execution owner's declared form banks;
vitals are an explicit host-owned input, never a client packet field. Missing
vitals cannot satisfy a health gate. The legacy requestForm(trigger) overload
supplies no vitals and retains unrestricted/resource-only behavior. See protocol
section16for predicate arithmetic and binding; no condition implicitly spends
resources, owns HP or bypasses the existing stopped/attack/transition locks.
Full snapshot restore validates graph identity, active pool projection and every
parked pool before mutating the owner. See protocolsection16for exact policies.

The host sends transform triggers, not client-selected target forms. Normal weapon
selection is an input EDGE so a stale pre-transform held slot cannot override the
new form default; commit synchronizes the selected hotbar slot. Projectiles retain
their birth assembly, including after the owner transforms back. Original status/
skills/transform admission and full model conversion remain outside this contract.

## Durable definition catalogue (draft0.5)

ContentCatalog owns definitions/active aliases only, NEVER execution state.
Installation compiles the complete validated pack before index publication.
`replace=false` fills missing aliases; `replace=true` is an explicit current-
selection update. Both retain old manifests/raw objects. Exact lookup is by
program ID AND digest; current lookup is only for new/default selection. There
is no implicit first-program default. Index listing does not resolve all models.

The parsed-generation cache has an explicit1..1024entry budget (default4), not
the old64total-program restriction. Returned immutable programs may be retained
by live actors after eviction; no controller is reset/replayed/replenished.
Bootstrap/persistence does not claim complete native mechanics, input conversion,
all-unit import, client/server distribution, permissions or source/native parity.

## Reaction data bridge (experimental 0.7)

ReactionDocuments verifies reaction/action identity and compiles the same sampled
clock with an explicit pause flag on matching Signal IDs. A caller can retain an
immutable adapter payload; original opcodes and matching rules stay in that
adapter. ReactionTimeline then owns all phase/cursor/status progression. There
is no second clock in the bridge and no renderer mutation.

In the P04k baseline only the source compatibility owner consumed this bridge.
The standard controller integration is specified below; the isolated clock
fixture alone remains insufficient evidence of complete combat behavior.

## Executable actor reactions (experimental 0.8)

ActorExecution remains one mutable owner. Optional CombatState is null/omitted
for legacy programs, preserving their old views/JSON. Reactive state contains
victim pressure, reaction epoch and the latched assembly/role/full kernel state.
Invalid restoration is rejected before mutation; competing transform/reaction
or locked attack owners cannot be restored together. Stable checkpoints require
an owner commit fence, not a partially committed world callback.

applyImpact checks current immunity and target-role support, previews pressure,
then invokes one damage gate. Rejection leaves pressure/action/form/reaction
untouched. Terminal damage stops the owner. Accepted reactions first perform the
existing commit-on-release form policy, then bind the resulting assembly. A
declared attack lock cancels active releases; normal/no-role damage need not.
The standard cancel policy removes the old reaction when an admitted form or
replacement starts. It does not guess retained-status producers.

Reactive motion interleaves one reaction opportunity, declared intent locks,
momentum/gravity and immediate world collision per substep. World callbacks may
admit a hit or stop the owner. The next opportunity reads that current owner;
every release/cost rechecks its action identity. Intra-frame later signals are
not charged/emitted after interruption. Legacy programs keep their previous
arithmetic and collision callback grouping. The collected-result overload uses
the same implementation for offline callers; world hosts use ordered callbacks.

Pose layering resolves locomotion, weapon and declared reaction node channels
before one hierarchy/socket evaluation. Muzzles sample that same authoritative
pose. Rendering projects a private kernel snapshot and never spends, resumes or
advances the live owner. The Minecraft adapter routes melee/projectile contacts
through one ContentDamage path. Ordinary living entities and actors without a
target profile retain damage-only behavior. Content actors apply declared
phase admission, then vanilla HP damage, with explicitly selected cooldown.

This establishes authored flat-damage/reaction behavior. It does not substitute
for native resistance/guard/skills, impulse, full combos or feedback rules.

## Independent status ownership (experimental 0.9)

CombatState optionally carries RetainedStatus: originating assembly/role, epoch,
signed32 start, phase and immutable status-clock projection. Null is omitted
from old JSON. A private StatusOwner owns the mutable clock independently of
ActiveReaction. A reaction bound to that clock holds the same instance; restore
rejects a mismatched duplicate projection before changing the actor. Form
replacement retires its model without replacing the status's origin or start.

Status progression continues during a transformation at the declared coherent
motion cadence. The shared kernel's same model/queued movement driver remains
the only reaction clock implementation. Expiry runs once at the next host step
before action admission. Signed32 elapsed time must be strictly greater than
the declared limit; equality retains protection. A host supplies epoch seconds
through Clocks, outside this library. Missing clock refuses the affected hit
before its damage gate and refuses a required step before mutation. Explicit
lifetimes require clearRetainedStatus(), not a synthesized positive timeout.

Normal acknowledgement removes the retained protection. An active HURT/FALLING/
HELD/GETUP movement owner can finish normally; a current form continues on its
existing clock. Terminal damage clears both owners. No new renderer advancement,
phase opacity waveform, modifier stack or general skill consumer is implied.

## Timed model feedback (experimental 0.10)

ModelEffect resolves a declared effect, presentation/action and clip from one
immutable FolderPack. It projects pose at explicit finite age; negative age and
age at/after duration have no visible sample. Clip time clamps to its declared
terminal. Local affine/hidden-mesh data remain immutable. Repeated sampling is
an observation, never a second action/particle/gameplay clock.

ActorAssembly validates feedback references and exact host timebase before an
actor can execute. Feedback does not change ActorExecution state, costs, damage,
reaction admission, movement or sockets. The Minecraft adapter supplies server
event identity, frozen origin generation, real muzzle/contact point and start.
It applies one release per marker and admitted-hit feedback only after successful
damage. The client deduplicates each emission, rejects late replay, retains that
generation while visible and draws through the existing model renderer. Current
forms and frame count do not retarget or restart an existing world snapshot.

This is an authored model-effect family. Full native emitters/material families,
live sockets, trails, audio, screen effects, cold late-join/distribution and
source-native presentation timing require additional definitions/consumers.

## Composite audio feedback and host admission (experimental 0.11)

FeedbackProgram resolves a direct model effect or a composite cue from the same
immutable generation. It validates model/audio dependencies and standard host
bus/range/timebase before actor installation. Admission lifetime and model
duration are explicit; a host may retain the cue while real audio remains live.
Model and audio share event identity/pose/birth, not a second combat clock.

HostPlaybackAdmission owns only the current host-call stack. Every nested call,
including an unowned one, pushes a frame. Rejection on exception/no channel and
exceptional buffer completion targets that frame's immutable voice. Completing
a future later cannot retire a successor. observeBuffer returns the exact
original cached future, never its whenComplete dependent. Scope cleanup is in
finally; no implicit watchdog, retry or source policy is added.

Minecraft supplies a single admission interceptor to source-compatible and
external voices. Selected PCM uses its real static-buffer cache and physical
channel pool. Source adapters preserve their native preparation/fences/slots.
Public voices retire from actual channel stop/end/destroy callbacks, not PCM
length guesses. Listener/source gain and source/native waveform semantics are
distinct; silent device tests can run real channels. No hardware-output/Miles
DSP or multiplayer availability parity follows from matching uploaded PCM.
