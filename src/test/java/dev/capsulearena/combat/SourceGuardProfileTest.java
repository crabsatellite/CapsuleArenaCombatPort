package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class SourceGuardProfileTest {

    @Test
    void missingSourceProvenanceFailsClosedInsteadOfInstallingDefaults() {
        assertThrows(IllegalArgumentException.class, () -> new SourceGuardProfile(
                1000, 40.0f, 0, 50, List.of(0, 1, 1, 1, 1, 1), "SLD",
                null, "source-client-raw-classifier-consumed",
                "source-runtime-no-capacity-gate",
                "none-observed-client-packet-authoritative",
                "source-capacity-routing-consumed-differential-open"));
    }

    private static SourceGuardProfile unit10001Profile() {
        return new SourceGuardProfile(
                1000,
                40.0f,
                0,
                50,
                List.of(0, 1, 1, 1, 1, 1),
                "SLD",
                "versioned-server-percent-split-consumed-no-client-break-reaction",
                "source-client-raw-classifier-consumed",
                "source-runtime-no-capacity-gate",
                "none-observed-client-packet-authoritative",
                "source-capacity-routing-consumed-differential-open"
        );
    }

    @Test
    void sourceCapacityInitializesCurrentAndMaximumShield() {
        GuardSystem guard = new GuardSystem(unit10001Profile());

        assertEquals(40.0f, guard.getGuardHp());
        assertEquals(40.0f, guard.getMaxGuardHp());
        assertEquals(1000, guard.getSourceProfile().capacityRaw());
        assertEquals(50, guard.getSourceProfile().shieldRateRaw());
        assertEquals(List.of(0, 1, 1, 1, 1, 1),
                guard.getSourceProfile().shieldDirectionModesRaw());
        assertTrue(guard.canGuard(0));
    }

    @Test
    void zeroSourceShieldDoesNotDisableTheSeparateGuardStance() {
        SourceGuardProfile profile = new SourceGuardProfile(
                0, 0.0f, 0, 0, List.of(0, 0, 0, 0, 0, 0), "",
                "versioned-server-percent-split-consumed-no-client-break-reaction",
                "source-client-raw-classifier-consumed",
                "source-runtime-no-capacity-gate",
                "none-observed-client-packet-authoritative",
                "source-capacity-routing-consumed-differential-open");

        GuardSystem guard = new GuardSystem(profile);

        assertTrue(guard.canGuard(0));
        guard.startGuard(0);
        guard.activateGuard();
        guard.tickGuard(1, 0.0f);
        assertTrue(guard.isGuarding());
        assertFalse(guard.hasShieldPool());
        assertFalse(guard.isGuardBroken());
    }

    @Test
    void shieldDoesNotInventPassiveRegeneration() throws Exception {
        GuardSystem guard = new GuardSystem(unit10001Profile());
        guard.startGuard(0);
        guard.activateGuard();

        SourceShieldDamageRouter.Result result = guard.routeSourceDamage(10.0f);
        guard.endGuard();
        assertEquals(5.0f, result.absorbedShieldDamage());
        assertEquals(5.0f, result.healthDamage());
        assertEquals(35.0f, guard.getGuardHp());
        assertFalse(java.util.Arrays.stream(GuardSystem.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("regenerateGuardHp")));
    }

    @Test
    void depletedShieldDoesNotEndIndependentGuardStance() {
        GuardSystem guard = new GuardSystem(unit10001Profile());
        guard.startGuard(0);
        guard.activateGuard();

        SourceShieldDamageRouter.Result result = guard.routeSourceDamage(100.0f);

        assertTrue(result.shieldDepleted());
        assertEquals(0.0f, guard.getGuardHp());
        assertTrue(guard.isGuarding());
    }
}
