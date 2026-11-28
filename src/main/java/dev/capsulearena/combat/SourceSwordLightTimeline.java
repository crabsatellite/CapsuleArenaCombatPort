package dev.capsulearena.combat;

import java.util.List;
import java.util.Locale;

/**
 * Literal SCP {@code PlaySwordLight}/{@code StopSwordLight} execution timeline.
 *
 * <p>Action-entry events share one uninterrupted Lua 5.0 execution burst with
 * a {@code ChangeAnim} call. Post-sequence events execute in the script's
 * custom-state tail, using the native unsigned millisecond deadline at
 * {@code CUnitAttackFSM+0xD4C}. The generated adapter converts those literal
 * milliseconds to inclusive Minecraft 20 TPS ticks.</p>
 */
public final class SourceSwordLightTimeline {
    public static final SourceSwordLightTimeline NONE =
            new SourceSwordLightTimeline(List.of(), 0, 0,
                    "not-declared");

    public enum Timing {
        ACTION_ENTRY,
        POST_SEQUENCE;

        public static Timing fromSource(String value) {
            if (value == null) throw new IllegalArgumentException(
                    "missing source sword-light timing");
            return switch (value.toLowerCase(Locale.ROOT)) {
                case "action-entry" -> ACTION_ENTRY;
                case "post-sequence" -> POST_SEQUENCE;
                default -> throw new IllegalArgumentException(
                        "unknown source sword-light timing: " + value);
            };
        }
    }

    public record Event(
            boolean playing,
            Timing timing,
            int actionIndex,
            int delayTicks20,
            int delayMs,
            int actionCallPc,
            int controlCallPc,
            String sourceAction) {
        public Event {
            if (timing == null) throw new IllegalArgumentException(
                    "source sword-light event timing is required");
            if (actionIndex < 0 || delayTicks20 < 0 || delayMs < 0
                    || actionCallPc < 0 || controlCallPc < 0) {
                throw new IllegalArgumentException(
                        "negative source sword-light event field");
            }
            sourceAction = sourceAction != null ? sourceAction : "";
            if (timing == Timing.ACTION_ENTRY
                    && (delayTicks20 != 0 || delayMs != 0)) {
                throw new IllegalArgumentException(
                        "action-entry sword-light event cannot be delayed");
            }
        }
    }

    private final List<Event> events;
    private final int postSequenceHoldTicks20;
    private final int postSequenceHoldMs;
    private final String claimStatus;

    public SourceSwordLightTimeline(
            List<Event> events,
            int postSequenceHoldTicks20,
            int postSequenceHoldMs,
            String claimStatus) {
        this.events = List.copyOf(events != null ? events : List.of());
        this.postSequenceHoldTicks20 = Math.max(0, postSequenceHoldTicks20);
        this.postSequenceHoldMs = Math.max(0, postSequenceHoldMs);
        this.claimStatus = claimStatus != null ? claimStatus : "";
        for (Event event : this.events) {
            if (event.timing() == Timing.POST_SEQUENCE
                    && event.delayTicks20() > this.postSequenceHoldTicks20) {
                throw new IllegalArgumentException(
                        "sword-light event exceeds post-sequence hold");
            }
        }
    }

    public boolean isDeclared() {
        return !events.isEmpty();
    }

    public List<Event> events() {
        return events;
    }

    public int postSequenceHoldTicks20() {
        return postSequenceHoldTicks20;
    }

    public int postSequenceHoldMs() {
        return postSequenceHoldMs;
    }

    public String claimStatus() {
        return claimStatus;
    }
}
