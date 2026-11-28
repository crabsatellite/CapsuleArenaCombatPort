package dev.capsulearena.combat;

import java.util.List;
import java.util.Objects;

/** Source-frame action schedule compiled into server and client consumers. */
public record CombatActionTimeline(
        String id,
        int sourceFrameCount,
        List<Event> events,
        String sourceEvidence,
        CombatEvidenceStatus status) {

    public enum EventKind {
        ACQUIRE_TARGET,
        LOCK_MOVEMENT,
        CONSUME_AMMO,
        SPAWN_PROJECTILE,
        ENABLE_MELEE_HITBOX,
        DISABLE_MELEE_HITBOX,
        PLAY_SOUND,
        ATTACH_EFFECT,
        DETACH_EFFECT,
        ENTER_RECOVERY
    }

    public record Event(int sourceFrame, EventKind kind, String payload) {
        public Event {
            if (sourceFrame < 0) throw new IllegalArgumentException("sourceFrame must be non-negative");
            kind = Objects.requireNonNull(kind, "kind");
            payload = Objects.requireNonNullElse(payload, "");
        }
    }

    public CombatActionTimeline {
        id = Objects.requireNonNull(id, "id");
        events = List.copyOf(events);
        sourceEvidence = Objects.requireNonNullElse(sourceEvidence, "");
        status = Objects.requireNonNull(status, "status");
        if (sourceFrameCount <= 0) throw new IllegalArgumentException("sourceFrameCount must be positive");
        int previous = -1;
        for (Event event : events) {
            if (event.sourceFrame() < previous || event.sourceFrame() >= sourceFrameCount) {
                throw new IllegalArgumentException("timeline events must be ordered and inside the source frame interval");
            }
            previous = event.sourceFrame();
        }
    }

    public boolean mayShipAsParity() {
        return status.mayShipAsParity()
                && !sourceEvidence.isBlank()
                && events.stream().anyMatch(event -> event.kind() == EventKind.SPAWN_PROJECTILE
                        || event.kind() == EventKind.ENABLE_MELEE_HITBOX);
    }
}
