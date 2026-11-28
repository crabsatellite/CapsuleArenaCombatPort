package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Maps literal OBS {@code ThisEvent(12, 5)} crossings from the action clock
 * already selected by a {@link SourceCinematicTimeline}.
 *
 * <p>This compiler is supported only relative to that existing Minecraft
 * timeline and each executed action's explicit frame/rate/control carrier. It
 * does not prove that the timeline itself recovers every original native slot
 * clock. Missing carriers and unsupported clocks remain explicit instead of
 * falling back to a nominal duration or to {@code rate=1}.
 */
public final class SourceCinematicTerminalMessage {
    public enum Reason {
        MISSING_TIMELINE,
        MISSING_SLOT,
        UNDECLARED_ACTION,
        ACTION_IDENTITY_MISMATCH,
        MISSING_FRAME_COUNT,
        MISSING_PLAYBACK_RATE,
        MISSING_CONTROL_PROFILE,
        PROFILE_IDENTITY_MISMATCH,
        UNSUPPORTED_STOP_DELAY_CLOCK,
        TIMING_RESOLUTION_FAILED
    }

    /** One literal message-5 crossing, retaining both script occurrence and
     * OBS action-control identity. Occurrence ordinals are zero based. */
    public record Event(int sourceUpdate, int occurrenceOrdinal,
                        int actionIndex, int callPc, String token,
                        String action, String animation,
                        int localSourceUpdate, int frame, int ordinal) {
        public Event {
            if (sourceUpdate < 0 || occurrenceOrdinal < 0 || actionIndex < 0
                    || callPc < 0 || localSourceUpdate < 0
                    || frame < 0 || ordinal < 0) {
                throw new IllegalArgumentException(
                        "invalid cinematic terminal-message identity");
            }
            token = Objects.requireNonNull(token, "token");
            action = Objects.requireNonNull(action, "action");
            animation = Objects.requireNonNull(animation, "animation");
        }
    }

    /** The first carrier or clock boundary that prevents an exact result. */
    public record Unsupported(Reason reason, int occurrenceOrdinal,
                              int actionIndex, int callPc, String token,
                              String detail) {
        public Unsupported {
            reason = Objects.requireNonNull(reason, "reason");
            token = token == null ? "" : token;
            detail = detail == null ? "" : detail;
        }
    }

    /**
     * A supported empty event list proves only that the executed action
     * occurrences contain no reachable literal message 5 on their admitted
     * clocks. Unsupported resolutions never expose a partial event list.
     */
    public record Resolution(List<Event> events, Unsupported unsupported) {
        public Resolution {
            events = List.copyOf(events);
            if (unsupported != null && !events.isEmpty()) {
                throw new IllegalArgumentException(
                        "unsupported cinematic message resolution cannot be partial");
            }
        }

        public boolean supported() {
            return unsupported == null;
        }
    }

    private SourceCinematicTerminalMessage() {
    }

    public static Resolution resolve(SourceCinematicTimeline timeline,
                                     WeaponSlot slot) {
        return resolve(timeline,slot,null);
    }

    /** Explicit Minecraft single-selected-action adapter. Uses literal MOD
     * entries for compact omissions and the recovered selected-cache STOPDELAY
     * law. Does NOT establish native multi-slot/cache/scene-clock ownership;
     * strict resolve() continues to expose that original-parity boundary. */
    public static Resolution minecraftSingleActionAdapter(SourceCinematicTimeline timeline,
            WeaponSlot slot,String model){
        if(model==null||model.isBlank())throw new IllegalArgumentException("explicit model identity required");
        return resolve(timeline,slot,model);
    }

    private static Resolution resolve(SourceCinematicTimeline timeline,WeaponSlot slot,String adapterModel){
        if (timeline == null) {
            return unsupported(Reason.MISSING_TIMELINE, -1, null,
                    "missing executed cinematic timeline");
        }
        if (slot == null) {
            return unsupported(Reason.MISSING_SLOT, -1, null,
                    "missing cinematic weapon slot");
        }
        SourceScriptAnimationGate gate = timeline.gate();
        if (gate == null || !gate.declared() || timeline.actions().isEmpty()) {
            return unsupported(Reason.UNDECLARED_ACTION, -1, null,
                    "timeline has no declared executed action");
        }

        List<Event> events = new ArrayList<>();
        List<SourceCinematicTimeline.ActionStart> occurrences =
                timeline.actions();
        int previousIndex = -1;
        int previousUpdate = -1;
        for (int occurrenceOrdinal = 0;
             occurrenceOrdinal < occurrences.size();
             occurrenceOrdinal++) {
            SourceCinematicTimeline.ActionStart occurrence =
                    occurrences.get(occurrenceOrdinal);
            SourceScriptAnimationGate.Action action = declaredAction(
                    gate, occurrence.index());
            if (action == null) {
                return unsupported(Reason.UNDECLARED_ACTION,
                        occurrenceOrdinal, occurrence,
                        "executed action index is absent from the gate");
            }
            if (action.callPc() != occurrence.callPc()
                    || action.index() <= previousIndex
                    || occurrence.sourceUpdate() < previousUpdate) {
                return unsupported(Reason.ACTION_IDENTITY_MISMATCH,
                        occurrenceOrdinal, occurrence, action.token(),
                        "executed action order, index, PC, or update differs");
            }
            previousIndex = action.index();
            previousUpdate = occurrence.sourceUpdate();

            String token = action.token();
            String animation = slot.getAnimationId(token);
            if (animation == null || animation.isBlank()) {
                return unsupported(Reason.ACTION_IDENTITY_MISMATCH,
                        occurrenceOrdinal, occurrence, token,
                        "missing animation binding for token " + token);
            }

            Map<String, Integer> frames = slot.getSourceAnimationFrames();
            Integer frameCount = frames.get(token);
            if (frameCount == null || frameCount <= 0) {
                return unsupported(Reason.MISSING_FRAME_COUNT,
                        occurrenceOrdinal, occurrence, token,
                        "missing positive inclusive frame count for " + token);
            }

            Map<String, Float> rates =
                    slot.getSourceAnimationPlaybackRates();
            Float initialRate = rates.get(token);
            if (initialRate == null || !Float.isFinite(initialRate)
                    || initialRate <= 0.0f) {
                return unsupported(Reason.MISSING_PLAYBACK_RATE,
                        occurrenceOrdinal, occurrence, token,
                        "missing explicit positive playback rate for " + token);
            }

            SourceActionTiming.Profile profile =
                    slot.getSourceActionControl(token);
            if(profile==null&&adapterModel!=null)
                profile=SourceActionControlRegistry.cinematicLiteral(adapterModel,action.name(),animation);
            // A carrier-bridged script action's empty controls belong to its carrier: take the
            // profile the executed timeline resolved among the gate's bound carriers.
            if(profile==null&&adapterModel!=null)
                profile=slot.getSourceCinematicActionProfile(token);
            if (profile == null) {
                return unsupported(Reason.MISSING_CONTROL_PROFILE,
                        occurrenceOrdinal, occurrence, token,
                        "missing OBS action controls for " + token);
            }
            if (!action.name().equals(profile.action())
                    || !animation.equals(profile.animation())) {
                return unsupported(Reason.PROFILE_IDENTITY_MISMATCH,
                        occurrenceOrdinal, occurrence, token,
                        "gate action or animation differs from OBS profile");
            }
            if (profile.hasStopDelays()&&adapterModel==null) {
                return unsupported(Reason.UNSUPPORTED_STOP_DELAY_CLOCK,
                        occurrenceOrdinal, occurrence, token,
                        "cinematic STOPDELAY ownership is not recovered");
            }

            SourceActionTiming.Plan plan;
            try {
                plan = SourceActionTiming.resolve(
                        profile, frameCount, initialRate,adapterModel!=null);
            } catch (RuntimeException error) {
                return unsupported(Reason.TIMING_RESOLUTION_FAILED,
                        occurrenceOrdinal, occurrence, token,
                        error.getClass().getSimpleName() + ": "
                                + String.valueOf(error.getMessage()));
            }
            if (plan == null) {
                return unsupported(Reason.TIMING_RESOLUTION_FAILED,
                        occurrenceOrdinal, occurrence, token,
                        "explicit action clock did not resolve");
            }

            int nextActionUpdate = occurrenceOrdinal + 1 < occurrences.size()
                    ? occurrences.get(occurrenceOrdinal + 1).sourceUpdate()
                    : Integer.MAX_VALUE;
            if (nextActionUpdate < occurrence.sourceUpdate()) {
                return unsupported(Reason.ACTION_IDENTITY_MISMATCH,
                        occurrenceOrdinal, occurrence, token,
                        "next action begins before the current occurrence");
            }
            for (SourceActionTiming.Message message : plan.messages()) {
                if (message.value() != 5) {
                    continue;
                }
                int sourceUpdate;
                try {
                    sourceUpdate = Math.addExact(
                            occurrence.sourceUpdate(),
                            message.sourceUpdate());
                } catch (ArithmeticException error) {
                    return unsupported(Reason.TIMING_RESOLUTION_FAILED,
                            occurrenceOrdinal, occurrence, token,
                            "global source update overflow");
                }
                // A same-update or later ChangeAnim owns the handle before
                // this old action can emit. The 250 ms session tail is not an
                // action-control message and therefore adds no event here.
                if (sourceUpdate >= nextActionUpdate) {
                    continue;
                }
                events.add(new Event(sourceUpdate, occurrenceOrdinal,
                        action.index(), action.callPc(), token, action.name(),
                        animation, message.sourceUpdate(), message.frame(),
                        message.ordinal()));
            }
        }
        return new Resolution(events, null);
    }

    private static SourceScriptAnimationGate.Action declaredAction(
            SourceScriptAnimationGate gate, int index) {
        SourceScriptAnimationGate.Action found = null;
        for (SourceScriptAnimationGate.Action action : gate.actions()) {
            if (action.index() != index) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = action;
        }
        return found;
    }

    private static Resolution unsupported(
            Reason reason, int occurrenceOrdinal,
            SourceCinematicTimeline.ActionStart occurrence, String detail) {
        return unsupported(reason, occurrenceOrdinal, occurrence, "", detail);
    }

    private static Resolution unsupported(
            Reason reason, int occurrenceOrdinal,
            SourceCinematicTimeline.ActionStart occurrence, String token,
            String detail) {
        return new Resolution(List.of(), new Unsupported(reason,
                occurrenceOrdinal,
                occurrence == null ? -1 : occurrence.index(),
                occurrence == null ? -1 : occurrence.callPc(),
                token,
                detail));
    }
}
