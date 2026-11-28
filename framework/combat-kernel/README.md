# Combat Kernel — experimental 0.10

A small independently usable Java21 execution library. Runtime dependencies: NONE.
No game loader, rendering, file/JSON reader, original format, assets, native event
codes, network access or physics/damage implementation is required by this module.

`ModelPoseHistory` retains one model instance's independent world/SQT history;
load references do not imply an occupied animation slot. `OrderedModelTransforms`
supplies binary32 row-vector multiplication and declared-order composition,
using earlier parents' current values and later parents' preceding values. These
primitives own no clock, resource loading, skeleton format or renderer. They do
not silently normalize raw stored words or reconstruct a loaded rest hierarchy.
Explicit paired checkpoint restore validates origin/revision and complete state;
it does not fabricate an occupied playback slot or evaluate an animation.

The action primitive `SampledActionClock<P>` is one explicitly stepped non-wrapping
action with caller-defined immutable metadata. Its definition supplies terminal
frame, timing, counter period and ordered instructions. A completed outcome is
data, not permission to execute damage/sound/movement twice. The host owns action
identity/epoch, phase ordering, collision, event dispatch, admission and lifetime.

See `SPEC.md`. Build this directory independently with JDK21 and Gradle9.2.1:
`gradle test jar`. Test dependencies JUnit/Gson are not runtime dependencies or
library payload. Host-only build/test integrity constraints live in the host.
The enclosing private development project consumes the SAME library.

`examples/training-action.json` is wholly authored example DATA consumed by the
test-side example adapter. It is NOT an accepted `combat-pack` member kind, stable
interchange/wire protocol, player-facing importer or fully playable actor.

Draft0.2 also adds stateless MagazineRecharge. Existing slots keep their only
ammo/accumulator owner; source discard/empty-magazine and fixture carry policies
use the same operation, with explicit units/cadence and no original table IDs.

These are shared execution primitives, NOT a complete combat engine.

Draft0.3 adds stateless explicit Momentum vector operations. No game dependency,
hidden0.6response or internal step count is introduced; callers declare those
policies. Horizontal-only Y writes preserve their own signed-zero behavior.
Retained model/multi-slot ownership, gameplay/action/form/status profiles, physics,
effects/audio/HUD and clean original-content gameplay remain separate milestones.
No license/public release or legal clearance is established by this private step.

Private compatibility provenance is retained outside this module. A neutral
vocabulary and encoding do not establish independent rights in converted inputs.
