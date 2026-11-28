package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementFsmRuntimeBridgeTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test void completedMoveHookIsInsideTheSourceLoopAfterItsOwnUpdate() throws IOException {
        String source=movementFsmSource();
        assertTrue(source.contains("for (int frame = 0; frame < 3; frame++) advanceSourceStep(frame);"));
        int wrapper=source.indexOf("public void advanceSourceStep(int sourceStep)");
        int dispatch=source.indexOf("advanceSourceStep(sourceStep, sourceStep == 0 ? firstSourceInput : heldSourceInput);",wrapper);
        int step=source.indexOf("public void advanceSourceStep(int sourceStep, InputState input)",dispatch);
        int update=source.indexOf("tickSourceFrame(Objects.requireNonNull(input,",step);
        assertTrue(wrapper>=0 && dispatch>wrapper && step>dispatch);
        int hook=source.indexOf("runtimeBridge.afterSourceUpdate(sourceStep + 1, currentState);",update);
        int end=source.indexOf("public void endMinecraftTick()",hook);
        assertTrue(step>=0&&update>step&&hook>update&&end>hook);
        // Real state/transition receipts are exercised in the GameTest/client
        // lanes; MovementFSM depends on Minecraft Vec3, absent from pure JVM.
    }

    @Test void regenerationRunsAtTheTailOfExactlyTheSixCallingUpdates() throws IOException {
        String source=movementFsmSource();
        int frame=source.indexOf("private void tickSourceFrame(InputState input)");
        int executed=source.indexOf("MovementState executed = currentState;",frame);
        int reactionTail=source.indexOf("finishSourceRegeneration(executed);",executed);
        int reactionReturn=source.indexOf("return;",reactionTail);
        int dispatchTail=source.indexOf("finishSourceRegeneration(executed);",reactionReturn);
        int helper=source.indexOf("private void finishSourceRegeneration(MovementState executed)",dispatchTail);
        assertTrue(frame>=0&&executed>frame&&reactionTail>executed&&reactionReturn>reactionTail
                &&dispatchTail>reactionReturn&&helper>dispatchTail,
                "both the reaction path and the ordinary dispatch reach the 0x6D9090 tail");
        String body=source.substring(helper,source.indexOf("default -> SourceRegeneration.UNRESOLVED;",helper));
        assertTrue(body.contains("case WAIT, RUN, TRANSFORM_RECOVERY, HURT, KNOCKDOWN, KNOCK_UP, KNOCKDOWN_RECOVERY ->"));
        assertTrue(body.contains("TRANSFORM, SUPER_BOOST, DEATH, TAG_WAIT, APPEAR, BURROW, HIDE ->"));
        int step=source.indexOf("public void advanceSourceStep(int sourceStep, InputState input)");
        int reset=source.indexOf("sourceRegeneration=SourceRegeneration.UNRESOLVED;",step);
        int update=source.indexOf("tickSourceFrame(Objects.requireNonNull(input,",step);
        assertTrue(step>=0&&reset>step&&update>reset,"each source update starts unresolved");
    }

    @Test
    void movementFsmDeclaresRuntimeBridgeAndNoRuntimeTodos() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("public interface RuntimeBridge"));
        assertTrue(source.contains("setRuntimeBridge(RuntimeBridge bridge)"));
        assertFalse(source.contains("TODO:"));
        assertFalse(source.contains("placeholder states"));
    }

    @Test
    void movementFsmDispatchesAnimationVfxAndEnergyEvents() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("SourceMovementAnimationWriter.waitInit(gate)"));
        assertTrue(source.contains("SourceMovementAnimationWriter.runUpdate(gate,input.dashDirection,velocity.horizontalDistance())"));
        assertFalse(source.contains("playMovementAnimation(isOnGround ?"));
        assertFalse(source.contains("playMovementAnimation(currentRunAnimation, true)"));
        assertTrue(source.contains("runtimeBridge.attachBoostTrail(direction)"));
        assertTrue(source.contains("runtimeBridge.sideThrustEntryGauge(sourceTickOpen?nextSourceStep:0)"));
        assertFalse(source.contains("runtimeBridge.consumeBoostEnergy(BOOST_ENTRY_COST)"));
        assertFalse(source.contains("runtimeBridge.consumeBoostEnergy(DASH_ENTRY_COST)"));
        assertTrue(source.contains("runtimeBridge.detachBoostTrail(boostTrailDirection)"));
        assertTrue(source.contains("beginReaction(knockdownFromBehind ? \"knockdown_back\" : \"knockdown\", true)"));
        assertTrue(source.contains("runtimeBridge.playMovementAnimation(getAnimationName(), false)"));
        assertTrue(source.contains("runtimeBridge.publishReactionSample(reactionClock.sample())"));
        int phase=source.indexOf("public void advanceSourceStep(int sourceStep)");
        int model=source.indexOf("reactionClock.advanceModelPhase()",phase);
        int consume=source.indexOf("consumePendingReaction()",model);
        int update=source.indexOf("tickSourceFrame(",consume);
        int status=source.indexOf("reactionStatusClock.afterMove(",update);
        int publish=source.indexOf("runtimeBridge.publishReactionSample(reactionClock.sample())",status);
        assertTrue(phase>=0&&model>phase&&consume>model&&update>consume&&status>update&&publish>status);
        String boostInit = source.substring(source.indexOf("public void boostInit("),
                source.indexOf("public void boostStartUpdate("));
        assertFalse(boostInit.contains("consumeBoostEnergy("),
                "006DA9A0 does not turn the >=10 admission predicate into a fixed debit");
    }

    @Test
    void movementFsmTicksAllSourceTailStates() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("case TAG_WAIT           -> tagWaitUpdate()"));
        assertTrue(source.contains("case APPEAR             -> appearUpdate()"));
        assertTrue(source.contains("case BURROW             -> burrowUpdate()"));
        assertTrue(source.contains("case HIDE               -> hideUpdate()"));
        assertTrue(source.contains("public void tagWaitInit()"));
        assertTrue(source.contains("public void appearInit()"));
        assertTrue(source.contains("public void burrowInit()"));
        assertTrue(source.contains("public void hideInit()"));
    }

    @Test
    void movementFsmTracksDirectionalRunAnimation() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("currentRunAnimation = runAnimationName(input)"));
        assertTrue(source.contains("private static String runAnimationName(InputState input)"));
        assertTrue(source.contains("return strafe > 0.0f ? \"run_left\" : \"run_right\""));
        assertTrue(source.contains("return forward < -0.05f ? \"run_backward\" : \"run_forward\""));
    }

    @Test
    void activeBoostSteeringDoesNotReuseTheEntryWorldDirection() throws IOException {
        String source = movementFsmSource();
        String start = source.substring(source.indexOf("public void boostStartUpdate("),
                source.indexOf("public void boostDashUpdate("));
        String dash = source.substring(source.indexOf("public void boostDashUpdate("),
                source.indexOf("private void integrateActiveBoostHeading("));
        assertFalse(start.contains("integrateActiveBoostHeading();"),"native6D98B0 retains momentum without accelerating");
        assertTrue(start.contains("queueSourceState(MovementState.BOOST_DASH,false)"));
        assertTrue(dash.contains("integrateActiveBoostHeading();"));
        assertTrue(source.contains("Vec3 activeDirection = computeBoostDirection(boostDirection)"));
        assertFalse(start.contains("+ desiredDirection.x"));
        assertFalse(dash.contains("+ desiredDirection.x"));
        // This is static wiring only. The GameTest and actual ridden-client
        // trace execute the numerical recurrence and Minecraft travel.
    }

    @Test
    void transformCommitUsesSourceDirectionAndAnimationWindow() throws IOException {
        String source = movementFsmSource();
        assertTrue(source.contains("int sourceAnimationTicks"));
        assertTrue(source.contains("boolean commitBeforeAnimation"));
        assertTrue(source.contains("currentTransformDurationTicks = Math.max(1, sourceAnimationTicks)"));
        assertTrue(source.contains("if (commitBeforeAnimation)"));
        assertTrue(source.contains("if (!transformCommitted)"));
        assertTrue(source.contains("profile.durationTicks20(transformAnimationClock.initialRate())"));
        assertTrue(source.contains("transformAnimationClock.advanceSourceUpdate()"));
        assertTrue(source.contains("runtimeBridge.finishTransformVisual()"));
        assertTrue(source.contains("target-form-commit-not-rollback")
                || source.contains("commit-on-release invariant"));
        assertFalse(source.contains("stateTimer >= timingProfile.transformRecoveryTicks()"));
    }

    @Test
    void movementFsmDocumentsDiagonalPrimaryAxisAnimationGroups() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("Diagonal directions map to the original's primary-axis animation groups."));
        assertTrue(source.contains("groups unknown/neutral directions with forward."));
        assertFalse(source.contains("Diagonal directions fall back"));
    }

    private static String movementFsmSource() throws IOException {
        return Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
    }
}
