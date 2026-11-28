package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementTimingProfileContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void defaultProfileOwnsMovementPhaseWindows() {
        MovementTimingProfile profile = MovementTimingProfile.DEFAULT;

        assertEquals(5, profile.boostStartTicks());
        assertEquals(10, profile.boostEndTicks());
        assertEquals(5, profile.thrustStartTicks());
        assertEquals(10, profile.thrustDashTicks());
        assertEquals(5, profile.thrustEndTicks());
        assertEquals(20, profile.transformTicks());
        assertEquals(10, profile.transformRecoveryTicks());
        assertEquals(8, profile.dashTicks());
        assertEquals(20, profile.hurtRecoveryTicks());
        assertEquals(KnockbackCalculator.KNOCKDOWN_DURATION_TICKS, profile.knockdownRecoveryTicks());
        assertEquals(15, profile.knockdownGetupTicks());
        assertEquals(5, profile.knockUpLandingGraceTicks());
        assertEquals(10, profile.appearTicks());
    }

    @Test
    void profileRejectsZeroOrNegativeTimingWindows() {
        assertThrows(IllegalArgumentException.class, () -> new MovementTimingProfile(
                0, 10, 5, 10, 5, 20, 10, 8, 20,
                KnockbackCalculator.KNOCKDOWN_DURATION_TICKS, 15, 5, 10));
        assertThrows(IllegalArgumentException.class, () -> new MovementTimingProfile(
                5, 10, 5, 10, 5, 20, 10, 8, 20,
                KnockbackCalculator.KNOCKDOWN_DURATION_TICKS, 15, 5, -1));
    }

    @Test
    void movementFsmAcceptsInjectedTimingProfileInSource() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/MovementFSM.java"));

        assertTrue(source.contains("this(MovementTimingProfile.DEFAULT)"));
        assertTrue(source.contains("MovementFSM(MovementTimingProfile timingProfile)"));
        assertTrue(source.contains("Objects.requireNonNull(timingProfile"));
        assertTrue(source.contains("this.hurtRecoveryTicks = timingProfile.hurtRecoveryTicks()"));
        assertTrue(source.contains("this.knockdownRecoveryTicks = timingProfile.knockdownRecoveryTicks()"));
        assertTrue(source.contains("public MovementTimingProfile getTimingProfile()"));
    }

    @Test
    void movementFsmDoesNotCarryScatteredPhaseTimerLiterals() throws IOException {
        String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/MovementFSM.java"));

        assertTrue(source.contains("private final MovementTimingProfile timingProfile"));
        assertTrue(source.contains("timingProfile.boostStartTicks()"));
        assertTrue(source.contains("timingProfile.thrustStartTicks()"));
        assertTrue(source.contains("timingProfile.dashTicks()"));
        assertTrue(source.contains("timingProfile.knockdownGetupTicks()"));
        assertFalse(source.contains("approximated as"));
        assertFalse(source.contains("stateTimer >= 5"));
        assertFalse(source.contains("stateTimer >= 8"));
        assertFalse(source.contains("stateTimer >= 10"));
    }
}
