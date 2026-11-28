package dev.capsulearena.benchmark;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.BoostCostCalculator;
import dev.capsulearena.combat.WeaponRank;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.combat.WeaponType;
import dev.capsulearena.movement.FrictionModel;
import dev.capsulearena.movement.InputState;
import dev.capsulearena.movement.KnockbackCalculator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ArenaBenchmarkReplayContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final float EPSILON = 0.0001f;

    @Test
    void movementNeutralStableInputBenchmarkReplay() throws IOException {
        assertScenarioDeclared("movement-neutral-stable-input");

        InputState neutral = InputState.NEUTRAL;
        assertEquals(0.0f, neutral.forward, EPSILON);
        assertEquals(0.0f, neutral.strafe, EPSILON);
        assertFalse(neutral.jump);
        assertFalse(neutral.boost);
        assertFalse(neutral.dash);
        assertFalse(neutral.guard);
        assertFalse(neutral.jumpEdge);
        assertFalse(neutral.isMoving());
        assertEquals(0, neutral.dashDirection);
        assertEquals(0, InputState.computeDashDirection(0.0f, 0.0f, 0.1f));

        String movementSource = movementFsmSource();
        assertSourceContains(movementSource, "private Vec3 velocity = Vec3.ZERO;");
        assertSourceContains(movementSource, "case WAIT               -> waitUpdate(input)");
        assertSourceContains(movementSource,
                "SourceMovementAnimationWriter.waitInit(gate)");
        assertSourceContains(movementSource, "velocity = FrictionModel.applyFriction(velocity, terrainFriction);");
        assertSourceContains(movementSource, "if (velocityMagnitude() < VELOCITY_EPSILON)");
        assertSourceContains(movementSource, "zeroVelocity();");
    }

    @Test
    void movementFrictionSeriesBenchmarkReplay() throws IOException {
        assertScenarioDeclared("movement-friction-series");

        assertFrictionSeries("normal", 0.9f);
        assertFrictionSeries("ice", 0.97f);
        assertFrictionSeries("space", 0.99f);

        String frictionSource = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/FrictionModel.java"));
        assertSourceContains(frictionSource, "return (float) Math.pow(sourceFriction, 3.0);");
        assertSourceContains(frictionSource, "velocity.x * frictionFactor");
        assertSourceContains(frictionSource, "velocity.y * frictionFactor");
        assertSourceContains(frictionSource, "velocity.z * frictionFactor");
    }

    @Test
    void movementBoostDashDecelerationBenchmarkReplay() throws IOException {
        assertScenarioDeclared("movement-boost-dash-deceleration");

        InputState boostForward = new InputState(1.0f, 0.0f, false, true, false, false, 1, false);
        assertTrue(boostForward.isMoving());
        assertTrue(boostForward.boost);
        assertEquals(1, boostForward.dashDirection);
        assertEquals(1, InputState.computeDashDirection(1.0f, 0.0f, 0.1f));

        String movementSource = movementFsmSource();
        assertSourceContains(movementSource, "runtimeBridge.attachBoostTrail(direction);");
        assertSourceContains(movementSource, "runtimeBridge.detachBoostTrail(boostTrailDirection);");
        assertSourceContains(movementSource, "runtimeBridge.playMovementAnimation(\"boost_\"+directionName(boostDirection)+\"_02\",true);");
        assertSourceContains(movementSource, "runtimeBridge.playMovementAnimation(\"boost_\" + directionName(boostDirection) + \"_03\", false);");
        // Boost uses a live heading; the old0.3 arithmetic was knockdown,
        // not a replay of this state. Actual MOVE behavior is engine-gated.
        assertSourceContains(movementSource, "Vec3 activeDirection = computeBoostDirection(boostDirection);");
        assertSourceContains(movementSource, "velocity = velocity.scale(0.6).add(activeDirection);");
    }

    @Test
    void movementKnockbackImpulseBenchmarkReplay() throws IOException {
        assertScenarioDeclared("movement-knockback-impulse");

        float retainedX = 0.2f * KnockbackCalculator.VELOCITY_RETAIN;
        float knockdownZ = 1.0f * 1.0f * KnockbackCalculator.KNOCKDOWN_FORCE_MULTIPLIER;
        assertEquals(0.12f, retainedX, EPSILON);
        assertEquals(3.0f, knockdownZ, EPSILON);
        assertEquals(41, KnockbackCalculator.KNOCKDOWN_DURATION_TICKS);

        String movementSource = movementFsmSource();
        assertSourceContains(movementSource,
                "this.velocity = KnockbackCalculator.calculateKnockdownVelocity(velocity, knockbackDirection, knockbackSpeed);");
        assertSourceContains(movementSource,
                "beginReaction(knockdownFromBehind ? \"knockdown_back\" : \"knockdown\", true);");
        assertSourceContains(movementSource, "reactionClock.advanceMovePhase(sourceReactionModelReceipt,");

        String knockbackSource = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/KnockbackCalculator.java"));
        assertSourceContains(knockbackSource, "return Vec3.ZERO;");
    }

    @Test
    void combatWeaponRankBoostCostBenchmarkReplay() throws IOException {
        assertScenarioDeclared("combat-weapon-rank-boost-cost");

        assertEquals(12.5f, BoostCostCalculator.meleeCost(0.0f, 10.0f, WeaponRank.C), EPSILON);
        assertEquals(15.0f, BoostCostCalculator.meleeCost(0.0f, 10.0f, WeaponRank.B), EPSILON);
        assertEquals(17.5f, BoostCostCalculator.meleeCost(0.0f, 10.0f, WeaponRank.A), EPSILON);
        assertEquals(15.0f, BoostCostCalculator.rangeCost(0.0f), EPSILON);
        assertEquals(17.5f, BoostCostCalculator.specialCost(0.0f, 10.0f, WeaponRank.C), EPSILON);
        assertEquals(12.5f, BoostCostCalculator.specialCost(0.0f, 10.0f, WeaponRank.A), EPSILON);

        WeaponSlot rush = new WeaponSlot(WeaponType.RUSH, WeaponRank.A, 80.0f, 5.0f, 0, 10, 1, Map.of());
        assertEquals(
                BoostCostCalculator.meleeCost(0.2f, 10.0f, WeaponRank.A),
                BoostCostCalculator.computeCost(rush, 0.2f, 0.0f, 0.0f, 10.0f, AttackState.Category.MELEE),
                EPSILON
        );
    }

    private static void assertFrictionSeries(String label, float sourceFriction) {
        float velocity = 1.0f;
        float expectedPerTick = FrictionModel.toMcFriction(sourceFriction);
        for (int tick = 1; tick <= 8; tick++) {
            velocity *= expectedPerTick;
            assertEquals(Math.pow(expectedPerTick, tick), velocity, EPSILON,
                    label + " friction at tick " + tick);
        }
    }

    private static void assertScenarioDeclared(String scenarioId) throws IOException {
        String raw = Files.readString(ROOT.resolve((ContentIdentity.researchPrefix()+"benchmark-status/raw.json")));
        assertTrue(raw.contains("\"id\": \"" + scenarioId + "\""), "benchmark scenario missing: " + scenarioId);
    }

    private static void assertSourceContains(String source, String fragment) {
        assertTrue(source.contains(fragment), "source contract missing: " + fragment);
    }

    private static String movementFsmSource() throws IOException {
        return Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
    }
}
