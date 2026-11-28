package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Physical special input with its initial facing deliberately offset from the target. */
public final class ArenaSpecialMeleeApproachClientTest {
    public static final String SCENARIO = "runtime_input_special_melee_approach";
    private static String unitId;
    private static int phase, age, generation, samples;
    private static float initialYaw, maxApproachTurn;
    private static boolean tracked, captured;
    private static Vec3 start;

    private ArenaSpecialMeleeApproachClientTest() {}

    public static void resetForBatch() {
        phase = age = generation = samples = 0;
        initialYaw = maxApproachTurn = 0;
        tracked = captured = false;
        start = null;
        unitId = System.getProperty("capsulearena.tests.specialMeleeApproachUnit");
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return null;
        if (++age > 160) return fail("timed out in phase " + phase);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity candidate
                && candidate.getTestFixtureGeneration() == generation ? candidate : null;
        switch (phase) {
            case 0 -> {
                if (unitId == null) return fail("missing fixture unit declaration");
                var request = new BareMetalCombatFixturePayload(unitId, "special_melee");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.onGround() || unit.getSourceSp() != 30_000 || age < 12) return null;
                mc.player.setYRot(-55);
                mc.player.yRotO = -55;
                mc.player.setXRot(0);
                mc.player.xRotO = 0;
                unit.setYRot(-55);
                unit.yRotO = -55;
                ArenaKeyboardFixture.tapSlot(3);
                advance();
            }
            case 2 -> {
                if (unit == null || unit.getWeaponSlot() != 3 || age < 8) return null;
                var view = ArenaCameraController.lastViewObservation();
                if (view == null || !unit.getStringUUID().equals(view.ownerUuid())) return null;
                initialYaw = unit.getYRot();
                if (Math.abs(Mth.wrapDegrees(initialYaw + 55)) > 3) return fail("initial facing fixture drifted: " + initialYaw);
                start = unit.position();
                ArenaEvidenceCapture.still("special-approach-before-input");
                ArenaRuntimeTests.pressPrimaryAttack(2);
                advance();
            }
            case 3 -> {
                if (unit == null) return fail("special approach lost the pilot");
                var attack = unit.getSyncedAttackFsmState();
                var special = unit.getSpecialAttackPhase();
                boolean tracking = attack == AttackState.LOCK_ON || attack == AttackState.MELEE_TRACKING;
                if (tracking || special == SpecialAttackPhase.APPROACH) {
                    tracked |= tracking;
                    samples++;
                    float turn = Math.abs(Mth.wrapDegrees(unit.getYRot() - initialYaw));
                    maxApproachTurn = Math.max(maxApproachTurn, turn);
                    var view = ArenaCameraController.lastViewObservation();
                    CapsuleArena.LOGGER.info("[Arena special melee approach] sample={} attack={} special={} bodyYaw={} cameraYaw={} distance={} trackingTarget={} specialTarget={}",
                            samples, attack, special, unit.getYRot(),
                            view == null ? null : Math.toDegrees(view.sourceYaw()),
                            unit.position().distanceTo(start), unit.getMeleeTargetId(),
                            unit.getSpecialPrimaryTargetId());
                    ArenaEvidenceCapture.frame("special-melee-approach");
                    if (!captured && unit.position().distanceTo(start) > .75) {
                        captured = true;
                        ArenaEvidenceCapture.still("special-approach-during");
                    }
                }
                if (special != SpecialAttackPhase.CINEMATIC) return null;
                ArenaEvidenceCapture.still("special-approach-at-impact");
                if (samples < 3 || !captured) return fail("pre-impact motion was not sampled");
                if (maxApproachTurn < 15) return fail("body stayed on the entry heading until impact: turn=" + maxApproachTurn);
                if (!tracked) return fail("tracked special bypassed the shared approach state");
                return 0;
            }
            default -> throw new IllegalStateException("Unknown special melee approach fixture phase");
        }
        return null;
    }

    private static void advance() {
        phase++;
        age = 0;
    }

    private static int fail(String reason) {
        ArenaRuntimeTests.releasePrimaryAttack();
        CapsuleArena.LOGGER.error("[Arena special melee approach] {}", reason);
        return 1;
    }
}
