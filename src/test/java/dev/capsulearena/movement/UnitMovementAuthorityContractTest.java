package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitMovementAuthorityContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void machineEntityAppliesMovementFsmVelocity() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertFalse(source.contains("does not drive physics yet"));
        assertTrue(source.contains("tickMovementFsm(clientFirstSourceMovementInput, input, true)"));
        assertTrue(source.contains("tickSourceControllers(serverFirstSourceMovementInput,serverInput,practiceBot,"));
        assertTrue(source.contains("if(applyVelocity||getRiderPlayer()==null&&reactionTravel[0])applyMovementFsmVelocity()"));
        assertTrue(source.contains("admitted.advanceSourceStep(tickCount,step,index->"));
        assertTrue(source.contains("replacement.advanceReplacementAfterMove(tickCount,step)"));
        assertTrue(source.contains("if (isSourceReactionMovementLocked())"));
        assertTrue(source.contains("movementFSM.tick(first, input, getBoostGauge())"));
        assertTrue(source.contains("applyMovementFsmVelocity"));
        // Jump state 7 (0x6D4980) owns only a SuperBoost drag's vertical step.
        assertTrue(source.contains("this.setDeltaMovement(fsmVelocity.x, drag ? fsmVelocity.y : current.y, fsmVelocity.z)"));
        assertTrue(source.contains("super.travel(isVehicle() || practiceBotController != null ? Vec3.ZERO : movementInput)"));
        assertTrue(source.contains("movementFSM.getTickDisplacement()"));
        assertTrue(source.contains("clientQuickDashDirection = 4"));
        assertTrue(source.contains("clientQuickDashDirection = 3"));
        assertFalse(source.contains("movementFSM.setVelocity(this.getDeltaMovement())"));
        assertFalse(source.contains("double leftAngleRad"));
        assertFalse(source.contains("double rightAngleRad"));
        assertFalse(source.contains("super.travel(movementInput);"));
        String ridden = source.substring(source.indexOf("protected void tickRidden("),
                source.indexOf("public boolean sourceMeleeOwnsFacing()"));
        assertFalse(ridden.contains("this.yRotO = this.getYRot()"),
                "ridden ticks must retain heading history for render interpolation");
    }

    @Test
    void serverMovementStateDoesNotUseSprintFallbackOrMirroredClientComment() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertFalse(source.contains("rider.isSprinting()"));
        assertFalse(source.contains("This mirrors the client-side state machine"));
        assertFalse(source.contains("server sync gap"));
        assertFalse(source.contains("Server-side fallback"));
        assertFalse(source.contains("Fallback for unridden"));
        assertFalse(source.contains("sprint-key fallback"));
        assertTrue(source.contains("isSustainedBoostState"));
        assertTrue(source.contains("MovementFSM owns original movement phases"));
        assertTrue(source.contains("deriveMovementState("));
    }

    @Test
    void clientCombatPredictionQueuesOneTravelAndUsesSourceContactSweep() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String tracking = source.substring(source.indexOf("private void clientTickMeleeTracking()"),
                source.indexOf("private void clientTickSpecialApproach()"));
        assertFalse(tracking.contains("move(MoverType.SELF"));
        assertTrue(tracking.contains("sweepMeleeTrackingContact(target, displacement)"));
        assertTrue(tracking.contains("queueClientCombatTravel(displacement)"));
        assertTrue(tracking.contains("verticalStepBlocks"));
        assertTrue(source.contains("if (!sourceMeleeOwnsFacing()) this.setYRot(player.getYRot())"));
        String special = source.substring(source.indexOf("private void moveClientTowardCombatTarget(int targetId, double"),
                source.indexOf("private boolean clientCombatTravelQueued"));
        assertFalse(special.contains("move(MoverType.SELF"));
        assertTrue(special.contains("queueClientCombatTravel(Vec3.ZERO)"));
        assertTrue(source.contains("setDeltaMovement(displacement)"));
        assertTrue(source.contains("setDeltaMovement(Vec3.ZERO)"));
    }

    @Test
    void movementRuntimeUsesStableInputSnapshots() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(source.contains("private InputState clientMovementInput = InputState.NEUTRAL"));
        assertTrue(source.contains("private InputState serverMovementInput = InputState.NEUTRAL"));
        assertTrue(source.contains("public InputState getMovementInputSnapshot()"));
        assertTrue(source.contains("public int getMovementDirection()"));
        assertTrue(source.contains("clientMovementInput = input"));
        assertTrue(source.contains("serverMovementInput = serverInput"));
        assertTrue(source.contains("clientDirectionalInput.frameSnapshot().first().direction()"));
        assertTrue(source.contains("networkMovementFrames.pollFirst()"));
        assertTrue(source.contains("networkFirstMovementDirection = networkMovementDirection"));
        assertTrue(source.contains("setMovementDirection(serverInput.dashDirection)"));
        assertTrue(source.contains("return serverMovementInput.isMoving()"));
        assertTrue(source.contains("stable server-side input snapshot"));
        assertTrue(source.contains("UNIT_ID.equals(key) && this.level().isClientSide"));
        assertTrue(source.contains("applyUnitStats(false)"));
        assertTrue(source.contains("appliedUnitDefinitionId"));
        assertTrue(source.contains("UnitRegistry.getUnit(getUnitId()) != null"));
    }

    @Test
    void boostSystemUsesDashIntervalTerminology() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/BoostSystem.java"));

        assertTrue(source.contains("Minimum interval between consecutive dashes"));
        assertTrue(source.contains("minimum interval between consecutive dashes"));
        assertFalse(source.contains("Minimum gap between consecutive dashes"));
        assertFalse(source.contains("minimum gap between consecutive dashes"));
    }

    @Test
    void rendererUsesStableDirectionInsteadOfPassengerAxes() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("entity.getMovementDirection()"));
        assertFalse(renderer.contains("player.zza"));
        assertFalse(renderer.contains("player.xxa"));
    }

    @Test
    void knockbackCalculatorDoesNotInventWorldSpaceFallbackDirection() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/movement/KnockbackCalculator.java"));
        assertTrue(source.contains("return Vec3.ZERO;"));
        assertFalse(source.contains("Fallback: use +Z"));
        assertFalse(source.contains("new Vec3(0, 0, 1)"));
    }
}
