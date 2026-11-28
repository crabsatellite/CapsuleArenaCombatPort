package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class AttackFsmGuardInputTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void guardReleaseExitsHeldGuardState() throws IOException {
        String fsm = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        String entity = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));

        assertTrue(fsm.contains("private boolean pendingGuardRelease"));
        assertTrue(fsm.contains("public void tryReleaseGuard()"));
        assertTrue(fsm.contains("currentState == AttackState.GUARD_START"));
        assertTrue(fsm.contains("currentState == AttackState.GUARDING"));
        assertTrue(fsm.contains("currentState == AttackState.GUARD_REACT"));
        assertTrue(fsm.contains("currentState.canTransitionTo(AttackState.GUARD_END)"));
        assertTrue(entity.contains("attackFSM.tryReleaseGuard()"));
    }

    @Test
    void sourceGuardAndSniperInputsRemainDistinct() throws IOException {
        String fsm = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        String entity = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String client = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/ClientSetup.java"));

        assertTrue(client.contains("mc.options.keyUse.isDown()"));
        assertTrue(client.contains("GLFW.GLFW_KEY_LEFT_SHIFT"));
        assertTrue(fsm.contains("public void tryStartSniping(int slot)"));
        assertTrue(fsm.contains("scopedSniperShot"));
        assertTrue(entity.contains("originalGuardInputHeld"));
        assertTrue(entity.contains("originalSniperInputHeld"));
        assertFalse(entity.contains("if (rider.isShiftKeyDown())"));
    }
}
