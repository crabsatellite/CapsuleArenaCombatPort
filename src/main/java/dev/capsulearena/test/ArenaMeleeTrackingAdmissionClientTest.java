package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** Physical melee command with a grounded target in a content-declared restricted cell. */
public final class ArenaMeleeTrackingAdmissionClientTest {
    public static final String SCENARIO = "runtime_input_melee_tracking_admission";
    private static final ResourceLocation CELL = ResourceLocation.fromNamespaceAndPath(
            CapsuleArena.MODID, "tests/melee_tracking_admission");
    private static int stage, ticks, generation;
    private static boolean registered;

    private ArenaMeleeTrackingAdmissionClientTest() {}

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = 0;
    }

    public static void cleanup() {
        if (registered) {
            SourceTerrainFlags.unregisterSource(CELL);
            registered = false;
        }
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return null;
        if (++ticks > 160) return fail("timed out in stage " + stage);
        UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity candidate
                && candidate.getTestFixtureGeneration() == generation ? candidate : null;
        switch (stage) {
            case 0 -> {
                String id = System.getProperty("capsulearena.tests.meleeAdmissionUnit");
                if (id == null) return fail("missing melee tracking fixture");
                if (Boolean.getBoolean("capsulearena.tests.checkMeleeTrackingOptions")) {
                    var reduced = dev.capsulearena.movement.SourceCustomMovementSkillRegistry
                            .resolve(java.util.List.of(Integer.getInteger("capsulearena.tests.meleeReducedSkill")));
                    var extended = dev.capsulearena.movement.SourceCustomMovementSkillRegistry
                            .resolve(java.util.List.of(Integer.getInteger("capsulearena.tests.meleeExtendedSkill")));
                    CapsuleArena.LOGGER.info("[Arena melee tracking admission] resolved range multipliers {} and {}",
                            reduced.meleeTrackingRangeMultiplier(), extended.meleeTrackingRangeMultiplier());
                    if (Math.abs(reduced.meleeTrackingRangeMultiplier() - .93f) > .00001f
                            || Math.abs(extended.meleeTrackingRangeMultiplier() - 1.1f) > .00001f)
                        return fail("the content loadout did not supply its source tracking distance");
                }
                var fixture = new BareMetalCombatFixturePayload(id, "normal_melee_unit");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (owner == null || !owner.onGround() || ticks < 15) return null;
                var units = mc.level.getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(14),
                        unit -> unit != owner && unit.onGround() && unit.distanceTo(owner) > 6);
                if (units.size() != 1) return null;
                var target = units.getFirst();
                var cell = target.blockPosition();
                var dimension = mc.level.dimension();
                SourceTerrainFlags.registerSource(CELL, (level, position) -> level.dimension().equals(dimension)
                        && Math.abs(position.getX() - cell.getX()) <= 1
                        && Math.abs(position.getZ() - cell.getZ()) <= 1 ? 0x40000000 : 0);
                registered = true;
                mc.player.setYRot(0);
                mc.player.yRotO = 0;
                mc.player.setXRot(0);
                mc.player.xRotO = 0;
                owner.setYRot(0);
                owner.yRotO = 0;
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (owner == null || owner.getWeaponSlot() != 0 || ticks < 10) return null;
                ArenaEvidenceCapture.still("melee-restricted-cell-before-input");
                ArenaRuntimeTests.pressPrimaryAttack(2);
                advance();
            }
            case 3 -> {
                if (owner == null) return fail("tracked fixture lost the pilot");
                var state = owner.getSyncedAttackFsmState();
                if (state == AttackState.IDLE) return null;
                CapsuleArena.LOGGER.info("[Arena melee tracking admission] state={} target={} pos={}",
                        state, owner.getMeleeTargetId(), owner.position());
                ArenaEvidenceCapture.still("melee-restricted-cell-action");
                if (state == AttackState.LOCK_ON || state == AttackState.MELEE_TRACKING)
                    return fail("melee tracks a grounded target in the restricted cell");
                if (state != AttackState.MELEE_ATTACK || owner.getMeleeTargetId() >= 0)
                    return fail("wrong direct-strike state or retained tracking target");
                cleanup();
                return 0;
            }
            default -> throw new IllegalStateException("unknown melee tracking fixture stage");
        }
        return null;
    }

    private static void advance() {
        stage++;
        ticks = 0;
    }

    private static int fail(String reason) {
        ArenaRuntimeTests.releasePrimaryAttack();
        CapsuleArena.LOGGER.error("[Arena melee tracking admission] {}", reason);
        cleanup();
        return 1;
    }
}
