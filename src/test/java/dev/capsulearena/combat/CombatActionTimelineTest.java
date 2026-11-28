package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CombatActionTimelineTest {
    @Test
    void derivedTimelineCannotShipAsParity() {
        CombatActionTimeline timeline = new CombatActionTimeline(
                "unit10001-beam",
                30,
                List.of(new CombatActionTimeline.Event(
                        10, CombatActionTimeline.EventKind.SPAWN_PROJECTILE, "41002")),
                "0012.gdt + animation candidate",
                CombatEvidenceStatus.SEMANTIC_DERIVED);
        assertFalse(timeline.mayShipAsParity());
    }

    @Test
    void rejectsOutOfOrderEvents() {
        assertThrows(IllegalArgumentException.class, () -> new CombatActionTimeline(
                "bad",
                20,
                List.of(
                        new CombatActionTimeline.Event(10, CombatActionTimeline.EventKind.CONSUME_AMMO, "41002"),
                        new CombatActionTimeline.Event(5, CombatActionTimeline.EventKind.SPAWN_PROJECTILE, "41002")),
                "test",
                CombatEvidenceStatus.ADAPTATION_REQUIRED));
    }
}
