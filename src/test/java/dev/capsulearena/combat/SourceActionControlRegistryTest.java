package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceActionControlRegistryTest {
    @Test
    void cinematicCarrierProvesLiteralEmptyActionsWithoutBroadeningOrdinaryBinding() {
        assertNull(SourceActionControlRegistry.get(
                "0209", "atk0_stay03", "36940"));

        SourceActionTiming.Profile empty =
                SourceActionControlRegistry.getCinematic(
                        "0209", "atk0_stay03", "36940");
        assertNotNull(empty);
        assertTrue(empty.controls().isEmpty());
        assertNull(SourceActionControlRegistry.getCinematic(
                "0209", "atk0_stay03", "different"));
    }

    @Test
    void cinematicCarrierRetainsTheLaterLiteralMessageFive() {
        SourceActionTiming.Profile terminal =
                SourceActionControlRegistry.getCinematic(
                        "0209", "atk0_stay07", "36944");

        assertNotNull(terminal);
        assertTrue(terminal.controls().stream().anyMatch(control ->
                control.type() == 12
                        && Math.round(control.value()) == 5));
    }
}
