# Combat kernel contract — experimental 0.6

The API is programmatic. It defines no implicit game rate, world units, original
instruction set, JSON/member kind, marker callback or networking protocol.

Definitions contain a nonnegative inclusive terminal frame and explicit timing:
finite positive binary32 seconds/step, finite positive binary64 clip frames/second
and integer counter period>=2. The product of seconds/step and clip frames/second
must itself be finite, positive and representable. Step/writer counter exhaustion
fails before mutating state. Ordered `(frame, ordinal)` instruction identities
must be nonnegative and unique within each frame. Payload is opaque nonnull caller
metadata; callers must provide immutable values. Lists/operations are immutable.
Instructions beyond the terminal are legitimate unreached declarations, not errors.

An advance performs the following in order:

1. Increment the completed step and compute the full next frame, clamped at the
   terminal. Exact arithmetic grouping is `binary32((binary64(secondsPerStep) *
   framesPerSecond * oldRate) + oldFrame)`, with no fractional-crossing rate split.
2. Increment an armed gate counter modulo its explicit period. On expiry, clear
   gate target/counter and restore the admission/latest external resume rate.
   Expiry does not change the frame advance already completed.
3. Consume ordered instructions through the completed integer frame, excluding
   previously crossed keys. Rate changes apply to FOLLOWING advances. A resume
   gate resets its counter; optional suspension writes zero rate. Zero steps
   cancels the gate without writing a rate and therefore cannot suspend.
4. Publish an immutable outcome and the current terminal flag. No damage, motion,
   script, sound, renderer or other payload consumer is executed by the clock.

Rate instructions do not rewrite the cached resume rate. An explicit external
rate write updates both live/resume rates and writer revision. Snapshot restore
repositions the consumed-instruction cursor without replaying history; step0
retains first-update eligibility. Reconciliation adopts a newer/equal completed
state, or only a newer external writer when local time is ahead. Explicit state
replacement reactivates a cancelled clock; cancellation otherwise prevents advance.

Reaching terminal reports completion but does not silently destroy the owner.
Further explicit advances remain clamped and do not replay crossed instructions.
There is no wrap or repeated key-zero query policy in this primitive. An already
retained model clock must supply its existing receipts rather than allocate this
action-local clock as a second owner.

Read-only projection uses the SAME transition on a private snapshot copy. Whole
updates precede interpolation between completed frames; fractional projection
does not deliver instructions, mutate its owner, or expose the next interval's
rate early. Projection is finite/nonnegative and capped at1,000,000steps as a CPU
budget. Independent action identity/epoch and authoritative state admission remain
the host's responsibility; a matching frame/filename is not an action identity.

This experimental API does not certify original arithmetic environments, gameplay
parity, assets/conversion rights, multiplayer or a clean distributable host.

## Magazine recovery (draft0.2)

MagazineRecharge is stateless: caller-owned ammo/capacity/accumulator, explicit
policy and increment yield immutable state, with no game tick or magazine owner.
Policy declares NONE/PER_ROUND/EMPTY_MAGAZINE, finite nonnegative binary32
threshold,1..1024ordered updates/advance, DISCARD/CARRY and KEEP/CLEAR on full.
State must be finite/nonnegative and ammo within capacity. NONE does nothing.
DISCARD recovers at most once per subupdate and zeros progress. EMPTY_MAGAZINE
does not advance a partly spent pool. CARRY repeatedly subtracts positive threshold
and requires PER_ROUND/CLEAR. CLEAR zeros progress at capacity; KEEP retains it.
Zero DISCARD threshold may recover at zero increment. Admission, consumption,
infinite-pool interpretation, inhibition, cadence and persistence/HUD units remain
caller responsibilities. Source IDs/ABI and implicit rates are not in this API.

## Momentum arithmetic (draft0.3)

Momentum.scaleAndAdd returns each binary64 oldComponent*retention+inputComponent.
scaleAndAddHorizontal adds X/Z inputs only; Y is scaled without a subsequent
addition, preserving distinct signed-zero behavior. No implicit units/cadence/
normalization/clamp/gravity/field or resource owner is introduced. Callers supply
the exact multiplication inputs/grouping and enforce their own finite domains.
Compatibility RUN/active boost and the standard actor use these SAME operations.

## Angular steering (draft0.4)

AngularSteering consumes explicit finite nonnegative binary64 increment/maximum/
release-below/deadband angles and explicit geometry cutoffs. No clock, target
acquisition, source defaults/IDs, random stream, movement/collision or owner is
implicit. Current direction normalizes or falls back to canonical+Z. Geometry
declares meaningful squared length, normalization floor and reference switch
cosine; normalization divides components by sqrt(x*x+y*y+z*z), not reciprocal-
multiplication. Below the floor yields zero. Coordinates are+Yup/+Zforward.

Missing/near-zero target delta returns current direction/rate and no event.
Otherwise angle=acos(clamped dot). At/below deadband subtract increment WITHOUT
clamping and do not rotate or return a new plane. Above it, add increment then
clamp rate to[0,maximum]. Armed AND nonzerorelease-below AND angle strictly below
that threshold AND exact saturation returns release intent; side effects belong
to the caller. Do NOT cap rotation by the remaining angle or turn this into a
uniform interpolation weight. Negative retained rates are legitimate state.

Axis=current cross desired. Degenerate parallel vectors return current/no plane;
antiparallel vectors choose a deterministic perpendicular reference(+Yunless
near-vertical, then+X) under the explicit switch threshold. Return negative unit
axis as secondary plane even for a zero-clamped turn. Rodrigues rotation and
final normalization preserve declared binary64operation ordering. This geometry
fallback is a host policy, NOT proof of an original float-path singularity.
Current private and authored handlers consume the SAMEprimitive; source-specific
miss arming/range reset/RNG/model-basis consumers are not owned by this kernel.

## Reaction lifecycle

ReactionTimeline owns one reaction action and its lifecycle. Definition supplies
the existing sampled-action definition, a pause flag on each opaque event,
hold steps (1..1,000,000), tail steps (0..1,000,000), and positive finite resume
rate. No original instruction number, rate, duration, timebase or unit name is
implicit. The separately shareable StatusClock must declare the same tail length.

The host orders opportunities: model advance; status before-move; apply a prior
dispatcher request; current movement callback; status after-move; status finish.
The standalone driver uses exactly these methods. Requests from the current
movement callback take effect only at the next dispatcher opportunity.

HURT, FALLING, HELD and GETUP own movement. Only that installed action can supply
its ModelReceipt; foreign receipts do not provide completion or pause markers.
The action advances through the existing SampledActionClock, preserving rate
event ordering. A pause marker in the knockdown callback writes zero rate AFTER
the model advance. HELD counts that first callback as hold step one. Expiry or
recovery input requests RESUME. Entering GETUP writes the declared rate into the
SAME action, retaining its frame and consumed-event cursor. A completed HURT
requests COMPLETE unless explicit host context suppresses completion; GETUP
requests COMPLETE on its matching/latching terminal.

Releasing GETUP alone begins TAIL and unlocks movement. Releasing an earlier
movement stage enters DETACHED without inventing a protection timeout. Status
expiry/normal acknowledgement never cancels a still-active movement owner.
Status counters can outlive an action replacement; knockdown entry resets the
counter/tail without clearing a previously latched normal request. Rendering and
damage admission are separate contracts. No opacity waveform, invulnerability,
damage, root motion or automatic state dispatcher is invented by this clock.

SampledActionClock.suspend writes zero rate without a new gate/deadline. It keeps
the cached resume rate and existing explicit gate state; writeRate remains a
positive-rate operation. Projection remains a private-copy observation.

## Reaction snapshots and threshold accumulation

ReactionTimeline.State retains action state, stage, update/hold/resume counters,
queued request, terminal latch and independent StatusState. Restore validates
definition bounds before constructing a fresh owner; it never replays callbacks.
Status tail must fit the declared duration. A projection restores a private copy,
advances the same phased driver and interpolates the final interval. A queued
resume therefore cannot retroactively advance its preceding paused model frame.

ThresholdAccumulator takes explicit positive integer threshold and target-owned
previous/applied values. Negative inputs clamp to zero; a long sum prevents
integer overflow. Reaching the threshold clears to zero and returns `crossed`.
There is no implicit combo reset, source threshold, decay timer or reaction kind.

Elapsed32.exceeds is the explicit signed low32 subtraction/strict greater-than
primitive. It has no clock provider, state table, reset producer or source-game
mapping. The source adapter and neutral owner retain those separate policies.
Reaction Clock snapshot construction can bind a supplied shared StatusClock
only when its declared tail duration and immutable projection agree. The
extracted advanceMoveDriver executes the same queued request/current callback
as the standalone driver; separating status lifetime adds no second dispatcher.

DistanceGain.linear takes explicit distance/near/far and distinct near/far gains.
The near branch returns its supplied value exactly, including signed zero. The
far branch preserves binary64distance math, binary32factor conversion and final
binary32gain multiplication. It has no implicit units, distance defaults, input
sanitizer, source slot or host/Miles attenuation model. Callers own validation.
