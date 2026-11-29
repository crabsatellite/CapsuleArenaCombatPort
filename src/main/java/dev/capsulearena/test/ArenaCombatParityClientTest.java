package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.hud.ArenaHitWordRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Real-client regression checks for depleted passive shield hit words, direct volume pierce beams, and boost+space recovery. */
public final class ArenaCombatParityClientTest {
    public static final String SHIELD_WORDS = "runtime_input_depleted_shield_words";
    public static final String PIERCE_BEAM = "runtime_input_direct_pierce_beam";
    public static final String BOOST_SPACE = "runtime_input_boost_space_recovery";

    private static String scenario = "";
    private static int phase, ticks, generation;
    private static boolean forward, jump, primaryHeld;
    private static long wordsBefore;
    private static float targetHpAfterBreak, gaugeAtLand;
    private static final List<Integer> postBreakWordIds = new ArrayList<>();
    private static CompletableFuture<String> serverFuture;

    private ArenaCombatParityClientTest() {}

    public static boolean handles(String id) {
        return SHIELD_WORDS.equals(id) || PIERCE_BEAM.equals(id) || BOOST_SPACE.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = ticks = generation = 0;
        wordsBefore = 0;
        targetHpAfterBreak = gaugeAtLand = 0.0f;
        postBreakWordIds.clear();
        serverFuture = null;
    }

    public static void cleanup() {
        if (forward) holdForward(false);
        if (jump) holdJump(false);
        if (primaryHeld) {
            ArenaRuntimeTests.releasePrimaryAttack();
            primaryHeld = false;
        }
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null
                || mc.getOverlay() != null) return null;
        if (++ticks > 320) return finish("timed out in " + scenario + " phase " + phase);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case SHIELD_WORDS -> tickDepletedShieldWords(mc, server, unit);
            case PIERCE_BEAM -> tickDirectPierceBeam(mc, server, unit);
            case BOOST_SPACE -> tickBoostSpaceRecovery(mc, server, unit);
            default -> finish("unknown scenario " + scenario);
        };
    }

    private static Integer tickDepletedShieldWords(Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        owner.setSourceAttackRandomSeedForTest(1);
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setYRot(90.0f);
                        victim.yRotO = 90.0f;
                        victim.setHealth(victim.getMaxHealth());
                        victim.getAttackFSM().getGuardSystem().restoreCapacity(1.0f);
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("shield fixture missing"));
                    }
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1 || unit.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                if (ticks < 8) return null;
                aimAt(mc, unit, findTargets(unit).getFirst());
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                var victim = findTargets(unit).getFirst();
                aimAt(mc, unit, victim);
                if (ticks == 7) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (victim.getSyncedSourceShieldCurrent() <= 0.0f && unit.getSyncedAttackFsmState() == AttackState.IDLE
                        && ticks >= 10) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                    advance();
                }
            }
            case 4 -> {
                if (ArenaHitWordRenderer.activeCount() > 0 && ticks < 90) return null;
                var victim = findTargets(unit).getFirst();
                targetHpAfterBreak = victim.getHealth();
                wordsBefore = ArenaHitWordRenderer.birthCount();
                aimAt(mc, unit, victim);
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 5 -> {
                if (unit == null) return null;
                var victim = findTargets(unit).getFirst();
                aimAt(mc, unit, victim);
                for (var state : ArenaHitWordRenderer.stateSnapshot()) {
                    if (!postBreakWordIds.contains(state.gridId())) postBreakWordIds.add(state.gridId());
                }
                if (victim.getHealth() < targetHpAfterBreak && !postBreakWordIds.isEmpty() && ticks >= 4) {
                    ArenaEvidenceCapture.still("shield-post-break-word");
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                    boolean guardDrawn = postBreakWordIds.contains(110007) || postBreakWordIds.contains(110015);
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} postBreakWordIds={} guardWordDrawn={} hpBefore={} hpAfter={}",
                            scenario, postBreakWordIds, guardDrawn, targetHpAfterBreak, victim.getHealth());
                    if (guardDrawn) {
                        return finish("depleted passive shield still rendered guard word " + postBreakWordIds);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickDirectPierceBeam(Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("12018", "source_multi_pair");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 2) return null;
                int ownerId = unit.getId();
                int nearId = targets.get(0).getId();
                int farId = targets.get(1).getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(nearId) instanceof UnitEntity near
                            && level.getEntity(farId) instanceof UnitEntity far) {
                        double ownerOriginY = owner.getSourceCombatOrigin().y;
                        double nearOffset = near.getSourceCombatOrigin().y - near.getY();
                        double farOffset = far.getSourceCombatOrigin().y - far.getY();
                        near.setPos(near.getX(), ownerOriginY - nearOffset, near.getZ());
                        far.setPos(far.getX(), ownerOriginY - farOffset, far.getZ());
                        for (UnitEntity t : List.of(near, far)) {
                            t.setNoAi(true);
                            t.setNoGravity(true);
                            t.setYRot(180.0f);
                            t.yRotO = 180.0f;
                            t.setHealth(t.getMaxHealth());
                        }
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("pierce fixture missing"));
                    }
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 2 || unit.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                if (ticks < 10) return null;
                var targets = findTargets(unit);
                aimAt(mc, unit, targets.getFirst());
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                boolean sawBeam = !mc.level.getEntitiesOfClass(ArenaProjectileEntity.class, unit.getBoundingBox().inflate(120),
                        p -> p.getOwner() == unit && !p.isImpactOnly()).isEmpty();
                var targets = findTargets(unit);
                if ((sawBeam || targets.getFirst().getHealth() < targets.getFirst().getMaxHealth()) && ticks >= 15) {
                    ArenaEvidenceCapture.still("direct-pierce-beam");
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                    int ownerId = unit.getId();
                    int nearId = targets.get(0).getId();
                    int farId = targets.get(1).getId();
                    serverFuture = new CompletableFuture<>();
                    server.execute(() -> {
                        var level = server.overworld();
                        if (level.getEntity(ownerId) instanceof UnitEntity owner
                                && level.getEntity(nearId) instanceof UnitEntity near
                                && level.getEntity(farId) instanceof UnitEntity far) {
                            float nearLost = near.getMaxHealth() - near.getHealth();
                            float farLost = far.getMaxHealth() - far.getHealth();
                            serverFuture.complete(owner.getSourceMultiLastTargets().toString()
                                    + "|" + nearLost + "|" + farLost);
                        } else {
                            serverFuture.completeExceptionally(new IllegalStateException("pierce result missing"));
                        }
                    });
                    advance();
                }
            }
            case 4 -> {
                if (!serverFuture.isDone()) return null;
                String[] parts = serverFuture.join().split("\\|");
                float nearLost = Float.parseFloat(parts[1]);
                float farLost = Float.parseFloat(parts[2]);
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} victims={} nearLost={} farLost={}",
                        scenario, parts[0], nearLost, farLost);
                if (nearLost <= 0.0f || farLost <= 0.0f) {
                    return finish("piercing beam stopped before second target nearLost=" + nearLost + " farLost=" + farLost);
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickBoostSpaceRecovery(Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.onGround() || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                holdForward(true);
                advance();
            }
            case 2 -> {
                if (ticks < 2) return null;
                holdForward(false);
                advance();
            }
            case 3 -> {
                if (ticks < 2) return null;
                holdForward(true);
                advance();
            }
            case 4 -> {
                if (unit == null || unit.getMovementFSM().getCurrentState() != MovementState.BOOST_DASH
                        || unit.getServerSyncedMovementFsmState() != MovementState.BOOST_DASH) return null;
                holdJump(true);
                advance();
            }
            case 5 -> {
                if (unit == null || unit.onGround() || ticks < 14) return null;
                holdJump(false);
                holdForward(false);
                advance();
            }
            case 6 -> {
                if (unit == null || !unit.onGround()
                        || unit.getServerSyncedMovementFsmState() != MovementState.WAIT) return null;
                gaugeAtLand = unit.getBoostGauge();
                ArenaEvidenceCapture.still("boost-space-landed");
                advance();
            }
            case 7 -> {
                if (unit == null || ticks < 25) return null;
                float gaugeAfter = unit.getBoostGauge();
                ArenaEvidenceCapture.still("boost-space-recovered");
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} gaugeAtLand={} gaugeAfter={} moveState={}",
                        scenario, gaugeAtLand, gaugeAfter, unit.getServerSyncedMovementFsmState());
                if (gaugeAfter <= gaugeAtLand + 0.5f) {
                    return finish("boost gauge failed to regenerate after boost+space gaugeAtLand="
                            + gaugeAtLand + " gaugeAfter=" + gaugeAfter);
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static List<UnitEntity> findTargets(UnitEntity owner) {
        return owner.level().getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(80.0),
                v -> v != owner && v.isAlive()).stream()
                .sorted(Comparator.comparingDouble(v -> v.distanceToSqr(owner)))
                .toList();
    }

    private static void aimAt(Minecraft mc, UnitEntity owner, UnitEntity target) {
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 aim = target.getSourceCombatOrigin();
        Vec3 delta = aim.subtract(cam);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(delta.y, horiz));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        owner.setYRot(yaw);
    }

    private static void holdForward(boolean held) {
        forward = held;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),
                held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static void holdJump(boolean held) {
        jump = held;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyJump.getKey().getValue(),
                held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena combat parity] {}", failure);
        return 1;
    }
}
