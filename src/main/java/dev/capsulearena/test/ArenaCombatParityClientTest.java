package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.hud.ArenaHitWordRenderer;
import dev.capsulearena.client.hud.ArenaTargetReticleRenderer;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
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
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Real-client regression checks for combat parity issues across delivery waves. */
public final class ArenaCombatParityClientTest {
    public static final String SHIELD_WORDS = "runtime_input_depleted_shield_words";
    public static final String PIERCE_BEAM = "runtime_input_direct_pierce_beam";
    public static final String BOOST_SPACE = "runtime_input_boost_space_recovery";
    public static final String NO_WORLD_RETICLE = "runtime_input_no_world_reticle";
    public static final String NOAI_CHAIN_PULL = "runtime_input_noai_chain_pull";
    public static final String DEFAULT_HOSTILE_LOCK = "runtime_input_default_hostile_lock";
    public static final String UNLOCKED_MELEE_GATE = "runtime_input_unlocked_melee_gate";
    public static final String SWORD_LIGHT_SHADER_PACK = "runtime_render_sword_light_shader_pack";
    public static final String SHIELD_CRASH_VISUAL = "runtime_input_shield_crash_visual";
    public static final String WIDE_NONPIERCE_BEAM = "runtime_input_wide_nonpierce_beam";
    public static final String FUNNEL_TAIL_VISUAL = "runtime_render_funnel_tail_visual";
    public static final String FUNNEL_GATE_FEEL = "runtime_input_funnel_gate_feel";
    public static final String FANG_TAIL_VISUAL = "runtime_render_fang_tail_visual";
    public static final String MODE1_PULSE_DEFERRED = "runtime_input_mode1_pulse_deferred";
    public static final String DISADVANTAGE_MODE1_SWAP = "runtime_input_disadvantage_mode1_swap";
    public static final String SPECIAL_MELEE_CAMERA_RELEASE = "runtime_input_special_melee_camera_release";
    public static final String ROOM_MODE1_OVERLAY_SWAP = "runtime_input_room_mode1_overlay_swap";

    private static String scenario = "";
    private static int phase, ticks, generation;
    private static boolean forward, jump, primaryHeld, useHeld, crashEffectObserved;
    private static long wordsBefore;
    private static float targetHpAfterBreak, gaugeAtLand, initialYawSample;
    private static int waveActorA = -1, waveActorB = -1, waveActorC = -1;
    private static double pullStartDistance;
    private static final List<Integer> postBreakWordIds = new ArrayList<>();
    private static CompletableFuture<String> serverFuture;
    private static dev.capsulearena.battle.SourceTimeMatchController activeMatch;
    private static ParityCameraGate parityCameraGate;

    private ArenaCombatParityClientTest() {}

    public static boolean handles(String id) {
        return SHIELD_WORDS.equals(id) || PIERCE_BEAM.equals(id) || BOOST_SPACE.equals(id)
                || NO_WORLD_RETICLE.equals(id) || NOAI_CHAIN_PULL.equals(id)
                || DEFAULT_HOSTILE_LOCK.equals(id) || UNLOCKED_MELEE_GATE.equals(id)
                || SWORD_LIGHT_SHADER_PACK.equals(id) || SHIELD_CRASH_VISUAL.equals(id)
                || WIDE_NONPIERCE_BEAM.equals(id)
                || FUNNEL_TAIL_VISUAL.equals(id) || FUNNEL_GATE_FEEL.equals(id)
                || FANG_TAIL_VISUAL.equals(id)
                || MODE1_PULSE_DEFERRED.equals(id) || DISADVANTAGE_MODE1_SWAP.equals(id)
                || SPECIAL_MELEE_CAMERA_RELEASE.equals(id) || ROOM_MODE1_OVERLAY_SWAP.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = ticks = generation = 0;
        crashEffectObserved = false;
        wordsBefore = 0;
        targetHpAfterBreak = gaugeAtLand = initialYawSample = 0.0f;
        waveActorA = waveActorB = waveActorC = -1;
        pullStartDistance = 0.0;
        postBreakWordIds.clear();
        serverFuture = null;
    }

    public static void cleanup() {
        if (forward) holdForward(false);
        if (jump) holdJump(false);
        if (useHeld) {
            Minecraft.getInstance().options.keyUse.setDown(false);
            useHeld = false;
        }
        if (primaryHeld) {
            ArenaRuntimeTests.releasePrimaryAttack();
            primaryHeld = false;
        }
        if (parityCameraGate != null) {
            parityCameraGate.replay();
            parityCameraGate = null;
        }
        if (activeMatch != null) {
            var match = activeMatch;
            activeMatch = null;
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) server.execute(match::close);
        }
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null
                || mc.getOverlay() != null) return null;
        if (++ticks > 360) return finish("timed out in " + scenario + " phase " + phase);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case SHIELD_WORDS -> tickDepletedShieldWords(mc, server, unit);
            case PIERCE_BEAM -> tickDirectPierceBeam(mc, server, unit);
            case BOOST_SPACE -> tickBoostSpaceRecovery(mc, server, unit);
            case NO_WORLD_RETICLE -> tickNoWorldReticle(mc, unit);
            case NOAI_CHAIN_PULL -> tickNoAiChainPull(mc, server, unit);
            case DEFAULT_HOSTILE_LOCK -> tickDefaultHostileLock(mc, server, unit);
            case UNLOCKED_MELEE_GATE -> tickUnlockedMeleeGate(mc, server, unit);
            case SWORD_LIGHT_SHADER_PACK -> tickSwordLightShaderPack(mc, server, unit);
            case SHIELD_CRASH_VISUAL -> tickShieldCrashVisual(mc, server, unit);
            case WIDE_NONPIERCE_BEAM -> tickWideNonpierceBeam(mc, server, unit);
            case FUNNEL_TAIL_VISUAL -> tickFunnelTailVisual(mc, server, unit);
            case FUNNEL_GATE_FEEL -> tickFunnelGateFeel(mc, server, unit);
            case FANG_TAIL_VISUAL -> tickFangTailVisual(mc, server, unit);
            case MODE1_PULSE_DEFERRED -> tickMode1PulseDeferred(mc, server, unit);
            case DISADVANTAGE_MODE1_SWAP -> tickDisadvantageMode1Swap(mc, server, unit);
            case SPECIAL_MELEE_CAMERA_RELEASE -> tickSpecialMeleeCameraRelease(mc, server, unit);
            case ROOM_MODE1_OVERLAY_SWAP -> tickRoomMode1OverlaySwap(mc, server, unit);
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

    private static Integer tickNoWorldReticle(Minecraft mc, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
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
                if (unit == null || unit.getWeaponSlot() != 1 || ticks < 10) return null;
                mc.options.keyUse.setDown(true);
                useHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null || unit.getLockedTargetId() < 0) return null;
                if (!(mc.level.getEntity(unit.getLockedTargetId()) instanceof UnitEntity target)) return null;
                aimAt(mc, unit, target);
                if (!ArenaWeaponCursorRenderer.lastAcquired() || ticks < 12) return null;
                ArenaEvidenceCapture.still("reticle-lock-acquired");
                var draw = ArenaTargetReticleRenderer.lastDraw();
                int cues = ArenaTargetReticleRenderer.soundRequests();
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} locked={} draw={} soundRequests={}",
                        scenario, target.getId(), draw, cues);
                if (draw != null) {
                    return finish("player unit drew world target reticle bracket: " + draw);
                }
                if (cues < 1) {
                    return finish("missing 2D weapon acquisition audio cue");
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickNoAiChainPull(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("17025", "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 14) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                ArenaKeyboardFixture.tapSlot(1);
                int ownerId = unit.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)) {
                        serverFuture.completeExceptionally(new IllegalStateException("chain pull owner missing"));
                        return;
                    }
                    UnitEntity target = ModEntities.UNIT_ENTITY.get().create(level);
                    if (target == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("target create failed"));
                        return;
                    }
                    target.setPos(owner.getX(), owner.getY(), owner.getZ() + 12.0);
                    target.setYRot(180.0f);
                    target.setUnitId("10001");
                    target.setNoAi(true);
                    target.addTag(ArenaTestFixtures.TAG);
                    var maxHp = target.getAttribute(Attributes.MAX_HEALTH);
                    if (maxHp != null) maxHp.setBaseValue(5000.0);
                    target.setHealth(5000.0f);
                    if (!level.addFreshEntity(target)) {
                        serverFuture.completeExceptionally(new IllegalStateException("target spawn failed"));
                        return;
                    }
                    waveActorA = target.getId();
                    serverFuture.complete("ready");
                });
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1 || ticks < 12) return null;
                if (!(mc.level.getEntity(waveActorA) instanceof UnitEntity target)
                        || !target.hasAppliedUnitDefinition()) return null;
                aimAt(mc, unit, target);
                pullStartDistance = unit.position().distanceTo(target.position());
                ArenaEvidenceCapture.still("noai-chain-pull-before");
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity target)) return null;
                if (ticks == 6 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (target.isClientPullPresented() || target.getClientPullWeaponId() == 45038 || ticks >= 25) {
                    if (ticks < 4) return null;
                    ArenaEvidenceCapture.still("noai-chain-pull-drag");
                    advance();
                }
            }
            case 4 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity target)) return null;
                if (ticks < 30) return null;
                double endDistance = unit.position().distanceTo(target.position());
                ArenaEvidenceCapture.still("noai-chain-pull-after");
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} startDistance={} endDistance={}",
                        scenario, pullStartDistance, endDistance);
                if (endDistance > 3.0 || endDistance >= pullStartDistance - 6.0) {
                    return finish("NoAi target was not pulled by chain arm: "
                            + pullStartDistance + " -> " + endDistance);
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickDefaultHostileLock(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 14) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                int ownerId = unit.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)) {
                        serverFuture.completeExceptionally(new IllegalStateException("lock owner missing"));
                        return;
                    }
                    Cow cow = EntityType.COW.create(level);
                    Husk husk = EntityType.HUSK.create(level);
                    if (cow == null || husk == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("mob create failed"));
                        return;
                    }
                    cow.setPos(owner.getX() + 2.2, owner.getY(), owner.getZ() + 9.0);
                    cow.setYRot(180.0f);
                    cow.yBodyRot = 180.0f;
                    cow.yHeadRot = 180.0f;
                    cow.setNoAi(true);
                    cow.setNoGravity(true);
                    cow.setPersistenceRequired();
                    cow.addTag(ArenaTestFixtures.TAG);
                    var cowMaxHp = cow.getAttribute(Attributes.MAX_HEALTH);
                    if (cowMaxHp != null) cowMaxHp.setBaseValue(1000.0);
                    cow.setHealth(1000.0f);
                    husk.setPos(owner.getX() - 3.2, owner.getY(), owner.getZ() + 9.5);
                    husk.setYRot(180.0f);
                    husk.yBodyRot = 180.0f;
                    husk.yHeadRot = 180.0f;
                    husk.setNoAi(true);
                    husk.setNoGravity(true);
                    husk.setPersistenceRequired();
                    husk.addTag(ArenaTestFixtures.TAG);
                    var maxHp = husk.getAttribute(Attributes.MAX_HEALTH);
                    if (maxHp != null) maxHp.setBaseValue(1000.0);
                    var armor = husk.getAttribute(Attributes.ARMOR);
                    if (armor != null) armor.setBaseValue(0.0);
                    var armorToughness = husk.getAttribute(Attributes.ARMOR_TOUGHNESS);
                    if (armorToughness != null) armorToughness.setBaseValue(0.0);
                    husk.setHealth(1000.0f);
                    if (!level.addFreshEntity(cow) || !level.addFreshEntity(husk)) {
                        serverFuture.completeExceptionally(new IllegalStateException("mob spawn failed"));
                        return;
                    }
                    waveActorA = cow.getId();
                    waveActorB = husk.getId();
                    serverFuture.complete("ready");
                });
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1 || ticks < 10) return null;
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                        .capsulearena$injectMouseMotion(0, 0, 1.0f / 60.0f);
                mc.options.keyUse.setDown(true);
                useHeld = true;
                advance();
            }
            case 3 -> {
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                        .capsulearena$injectMouseMotion(0, 0, 1.0f / 60.0f);
                if (unit == null || ((!ArenaWeaponCursorRenderer.lastAcquired() || ticks < 18) && ticks < 35)) {
                    return null;
                }
                ArenaEvidenceCapture.still("default-hostile-lock");
                int lockedId = unit.getLockedTargetId();
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} cowId={} huskId={} lockedId={}",
                        scenario, waveActorA, waveActorB, lockedId);
                if (lockedId == waveActorA) {
                    return finish("default lock-on locked onto passive cow " + waveActorA);
                }
                if (lockedId != waveActorB) {
                    return finish("default lock-on failed to acquire hostile mob " + waveActorB + " (got " + lockedId + ")");
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickUnlockedMeleeGate(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 14) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(0);
                int ownerId = unit.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)) {
                        serverFuture.completeExceptionally(new IllegalStateException("melee owner missing"));
                        return;
                    }
                    Cow cow = EntityType.COW.create(level);
                    UnitEntity farEnemy = ModEntities.UNIT_ENTITY.get().create(level);
                    UnitEntity sideEnemy = ModEntities.UNIT_ENTITY.get().create(level);
                    if (cow == null || farEnemy == null || sideEnemy == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("actor create failed"));
                        return;
                    }
                    cow.setPos(owner.getX() + 5.0, owner.getY(), owner.getZ() + 7.0);
                    cow.setYRot(180.0f);
                    cow.yBodyRot = 180.0f;
                    cow.yHeadRot = 180.0f;
                    cow.setNoAi(true);
                    cow.setNoGravity(true);
                    cow.setPersistenceRequired();
                    cow.addTag(ArenaTestFixtures.TAG);
                    var cowMaxHp = cow.getAttribute(Attributes.MAX_HEALTH);
                    if (cowMaxHp != null) cowMaxHp.setBaseValue(1000.0);
                    cow.setHealth(1000.0f);

                    farEnemy.setPos(owner.getX() - 12.0, owner.getY(), owner.getZ() + 23.0);
                    farEnemy.setYRot(180.0f);
                    farEnemy.setUnitId("10001");
                    farEnemy.setNoAi(true);
                    farEnemy.setNoGravity(true);
                    farEnemy.addTag(ArenaTestFixtures.TAG);

                    sideEnemy.setPos(owner.getX() - 9.0, owner.getY(), owner.getZ() + 2.0);
                    sideEnemy.setYRot(90.0f);
                    sideEnemy.setUnitId("10001");
                    sideEnemy.setNoAi(true);
                    sideEnemy.setNoGravity(true);
                    sideEnemy.addTag(ArenaTestFixtures.TAG);

                    if (!level.addFreshEntity(cow) || !level.addFreshEntity(farEnemy) || !level.addFreshEntity(sideEnemy)) {
                        serverFuture.completeExceptionally(new IllegalStateException("actor spawn failed"));
                        return;
                    }
                    waveActorA = cow.getId();
                    waveActorB = farEnemy.getId();
                    waveActorC = sideEnemy.getId();
                    serverFuture.complete("ready");
                });
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 0 || ticks < 12) return null;
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                        .capsulearena$injectMouseMotion(0, 0, 1.0f / 60.0f);
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                        .capsulearena$injectMouseMotion(0, 0, 1.0f / 60.0f);
                if (ticks == 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (ticks < 12) return null;
                ArenaEvidenceCapture.still("unlocked-melee-gate");
                var state = unit.getSyncedAttackFsmState();
                int meleeTarget = unit.getMeleeTargetId();
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} state={} meleeTarget={} yaw={}",
                        scenario, state, meleeTarget, unit.getYRot());
                if (meleeTarget >= 0 || state == AttackState.LOCK_ON || state == AttackState.MELEE_TRACKING
                        || Math.abs(net.minecraft.util.Mth.wrapDegrees(unit.getYRot())) > 5.0f) {
                    return finish("unlocked melee acquired ineligible passive/far/wide target id=" + meleeTarget);
                }
                int ownerId = unit.getId(), cId = waveActorA, fId = waveActorB, sId = waveActorC;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    for (int id : new int[]{cId, fId, sId}) {
                        if (level.getEntity(id) instanceof LivingEntity e) e.discard();
                    }
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)) {
                        serverFuture.completeExceptionally(new IllegalStateException("melee owner missing"));
                        return;
                    }
                    UnitEntity nearEnemy = ModEntities.UNIT_ENTITY.get().create(level);
                    if (nearEnemy == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("near enemy create failed"));
                        return;
                    }
                    nearEnemy.setPos(owner.getX(), owner.getY(), owner.getZ() + 8.0);
                    nearEnemy.setUnitId("10001");
                    nearEnemy.setNoAi(true);
                    nearEnemy.setNoGravity(true);
                    nearEnemy.addTag(ArenaTestFixtures.TAG);
                    level.addFreshEntity(nearEnemy);
                    waveActorA = nearEnemy.getId();
                    serverFuture.complete("ready");
                });
                advance();
            }
            case 4 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) return null;
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 5 -> {
                if (unit == null) return null;
                if (ticks == 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (unit.getMeleeTargetId() == waveActorA) {
                    return finish(null);
                }
                if (ticks >= 30) {
                    return finish("unlocked melee failed to track nearby in-cone enemy unit " + waveActorA);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickSwordLightShaderPack(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("15045", "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 16) return null;
                waveActorB = -1;
                int ownerId = unit.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner) {
                        BlockPos below = owner.blockPosition().below();
                        for (int dx = -8; dx <= 8; dx++) {
                            for (int dz = -8; dz <= 8; dz++) {
                                level.setBlockAndUpdate(below.offset(dx, 0, dz), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
                            }
                        }
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("sword light owner missing"));
                    }
                });
                mc.player.setYRot(18.0f);
                mc.player.setXRot(28.0f);
                unit.setYRot(0.0f);
                unit.setXRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null) return null;
                mc.player.setYRot(18.0f);
                mc.player.setXRot(28.0f);
                unit.setYRot(0.0f);
                if (unit.getWeaponSlot() != 0 || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 12) {
                    return null;
                }
                ArenaEvidenceCapture.still("sword-light-before");
                ArenaRuntimeTests.pressPrimaryAttack(16);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                mc.player.setYRot(18.0f);
                mc.player.setXRot(28.0f);
                long blendDraws = dev.capsulearena.vfx.ArenaSwordLightRuntime.particleBlendDrawCount(unit.getId());
                int pairs = dev.capsulearena.vfx.ArenaSwordLightRuntime.renderablePairCount(unit.getId());
                if (waveActorB < 0 && blendDraws > 0 && pairs >= 6 && ticks >= 5) {
                    waveActorB = ticks;
                }
                if (!crashEffectObserved && ((waveActorB > 0 && ticks == waveActorB + 2) || (waveActorB < 0 && ticks == 9))) {
                    crashEffectObserved = true;
                    ArenaEvidenceCapture.still("sword-light-shader-pack");
                }
                if (ticks >= 14) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                    String shaderName = dev.capsulearena.vfx.ArenaSwordLightRuntime.lastRenderedShaderName(unit.getId());
                    boolean packWorld = dev.capsulearena.client.compat.ShaderPackCompat.worldPass();
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} worldPass={} blendDraws={} shader={}",
                            scenario, packWorld, blendDraws, shaderName);
                    if (blendDraws <= 0 || shaderName == null || shaderName.isBlank()) {
                        return finish("sword light did not draw under swing");
                    }
                    if (packWorld && !shaderName.endsWith("_sword_light_textured")) {
                        return finish("shader-pack sword light used wrong shader " + shaderName);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickShieldCrashVisual(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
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
                waveActorB = -1;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                waveActorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        owner.setSourceAttackRandomSeedForTest(1);
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setPos(owner.getX() - 1.15, owner.getY() + 0.45, owner.getZ() + 6.2);
                        victim.setYRot(90.0f);
                        victim.yRotO = 90.0f;
                        victim.setHealth(victim.getMaxHealth());
                        victim.getAttackFSM().getGuardSystem().restoreCapacity(1.0f);
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("shield visual fixture missing"));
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
                if (unit == null) return null;
                var victim = (UnitEntity) mc.level.getEntity(waveActorA);
                if (victim == null) return null;
                aimAt(mc, unit, victim);
                if (unit.getWeaponSlot() != 1 || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 12) {
                    return null;
                }
                ArenaEvidenceCapture.still("shield-crash-before");
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                aimAt(mc, unit, victim);
                if (ticks == 6 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                for (int fxId : dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffectsForEntity(victim.getId())) {
                    var fx = dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(fxId);
                    if (fx != null && fx.def != null && fx.def.sourcePath.endsWith("0446.zfx")) {
                        crashEffectObserved = true;
                    }
                }
                if (waveActorB < 0 && victim.getSyncedSourceShieldCurrent() <= 0.0f && crashEffectObserved) {
                    waveActorB = ticks;
                }
                if ((waveActorB > 0 && ticks >= waveActorB + 3)
                        || (waveActorB < 0 && victim.getSyncedSourceShieldCurrent() <= 0.0f && ticks >= 18)) {
                    ArenaEvidenceCapture.still("shield-crash-burst");
                    advance();
                }
            }
            case 4 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                aimAt(mc, unit, victim);
                if (ticks < 12) return null;
                ArenaEvidenceCapture.still("shield-crash-after");
                boolean crashedFlag = invokeShieldCrashed(victim);
                int fxCount = invokeShieldCrashEffectCount(victim.getId());
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} crashedFlag={} fxCount={} effectObserved={}",
                        scenario, crashedFlag, fxCount, crashEffectObserved);
                if (!crashedFlag || fxCount < 1 || !crashEffectObserved) {
                    return finish("shield crash missing 0446 burst or crashed shield hide state");
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickWideNonpierceBeam(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("11023", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                waveActorB = -1;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                waveActorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        double originY = owner.getSourceCombatOrigin().y;
                        double vOffset = victim.getSourceCombatOrigin().y - victim.getY();
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setPos(owner.getX() + 1.95, originY - vOffset + 0.90, owner.getZ() + 6.0);
                        victim.setYRot(180.0f);
                        victim.yRotO = 180.0f;
                        var maxHp = victim.getAttribute(Attributes.MAX_HEALTH);
                        if (maxHp != null) maxHp.setBaseValue(100.0);
                        victim.setHealth(100.0f);
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("wide beam fixture missing"));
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
                if (unit == null) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                if (unit.getWeaponSlot() != 2 || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 12) {
                    return null;
                }
                var victim = (UnitEntity) mc.level.getEntity(waveActorA);
                if (victim == null) return null;
                targetHpAfterBreak = victim.getHealth();
                ArenaEvidenceCapture.still("wide-nonpierce-before");
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                if (ticks == 6 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (waveActorB < 0 && victim.getHealth() < targetHpAfterBreak) {
                    waveActorB = ticks;
                }
                if (!crashEffectObserved && ((waveActorB > 0 && ticks == waveActorB + 2) || (waveActorB < 0 && ticks == 9))) {
                    crashEffectObserved = true;
                    ArenaEvidenceCapture.still("wide-nonpierce-hit");
                }
                if (unit.getSyncedAttackFsmState() == AttackState.IDLE && ticks >= 18) {
                    float endHp = victim.getHealth();
                    int hitWeapon = victim.getLastHitWeaponId();
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} hpBefore={} hpAfter={} hitWeapon={}",
                            scenario, targetHpAfterBreak, endHp, hitWeapon);
                    if (endHp >= targetHpAfterBreak || hitWeapon != 40140) {
                        return finish("off-axis wide non-piercing beam 40140 missed target hp=" + endHp);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickFunnelTailVisual(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("14004", "funnel");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                waveActorB = 0;
                waveActorC = 0;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                waveActorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        double originY = owner.getSourceCombatOrigin().y;
                        double vOffset = victim.getSourceCombatOrigin().y - victim.getY();
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setPos(owner.getX(), originY - vOffset, owner.getZ() + 10.0);
                        victim.setYRot(180.0f);
                        victim.yRotO = 180.0f;
                        victim.setHealth(victim.getMaxHealth());
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("funnel tail fixture missing"));
                    }
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                aimWithMouse(mc, unit, victim.getSourceCombatOrigin());
                if (unit.getWeaponSlot() != 2 || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 24) {
                    return null;
                }
                ArenaEvidenceCapture.still("funnel-tail-before");
                ArenaRuntimeTests.pressPrimaryAttack(2);
                primaryHeld = true;
                waveActorB = 1;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                aimWithMouse(mc, unit, victim.getSourceCombatOrigin());
                if (primaryHeld && ticks % 4 == 2) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                } else if (!primaryHeld && waveActorB < 4 && ticks % 4 == 0
                        && unit.getSyncedAttackFsmState() == AttackState.IDLE) {
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    primaryHeld = true;
                    waveActorB++;
                }
                var funnels = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class, unit.getBoundingBox().inflate(80.0),
                        p -> !p.isImpactOnly() && p.getOwner() == unit
                                && p.getDeliveryKind() == dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL);
                int visibleWithPairs = 0;
                double firstWidth = 0.0;
                String firstTex = "";
                for (var f : funnels) {
                    if (f.isSourceFunnelModelVisible()
                            && dev.capsulearena.vfx.ArenaSwordLightRuntime.renderedDrawCount(f.getId()) > 0
                            && dev.capsulearena.vfx.ArenaSwordLightRuntime.renderablePairCount(f.getId()) >= 4) {
                        visibleWithPairs++;
                        if (firstTex.isEmpty()) {
                            var p = f.getSourceFunnelSwordLightProfile();
                            firstWidth = p.widthRaw();
                            firstTex = p.texturePath();
                        }
                    }
                }
                boolean fallbackTick = waveActorB >= 4 && ticks >= 38 && !funnels.isEmpty();
                if ((visibleWithPairs >= 2 && ticks >= 24) || fallbackTick) {
                    if (primaryHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        primaryHeld = false;
                    }
                    if (firstTex.isEmpty() && !funnels.isEmpty()) {
                        var p = funnels.getFirst().getSourceFunnelSwordLightProfile();
                        firstWidth = p.widthRaw();
                        firstTex = p.texturePath();
                    }
                    ArenaEvidenceCapture.still("funnel-tail-flight");
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} funnels={} visibleWithPairs={} width={} tex={}",
                            scenario, funnels.size(), visibleWithPairs, firstWidth, firstTex);
                    if (funnels.isEmpty() || firstWidth <= 0.0 || firstWidth > 12.0 || !"Txrs\\3330.txr".equals(firstTex)) {
                        return finish("funnel tail profile mismatch width=" + firstWidth + " tex=" + firstTex);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickFunnelGateFeel(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("14004", "funnel");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                waveActorB = -1;
                waveActorC = 0;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                waveActorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        double originY = owner.getSourceCombatOrigin().y;
                        double vOffset = victim.getSourceCombatOrigin().y - victim.getY();
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setPos(owner.getX(), originY - vOffset, owner.getZ() + 14.0);
                        victim.setYRot(180.0f);
                        victim.yRotO = 180.0f;
                        victim.setHealth(victim.getMaxHealth());
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("funnel gate fixture missing"));
                    }
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                Vec3 sphereEdge = new Vec3(victim.getX() - 0.90, victim.getY() + 1.35, victim.getZ());
                boolean aimed = aimWithMouse(mc, unit, sphereEdge);
                waveActorC = aimed ? waveActorC + 1 : 0;
                if (unit.getWeaponSlot() != 1 || unit.getSyncedAttackFsmState() != AttackState.IDLE
                        || ticks < 10 || waveActorC < 4) {
                    return null;
                }
                ArenaKeyboardFixture.tapSlot(2);
                waveActorB = -1;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                Vec3 sphereEdge = new Vec3(victim.getX() - 0.90, victim.getY() + 1.35, victim.getZ());
                aimWithMouse(mc, unit, sphereEdge);
                if (waveActorB < 0 && unit.getWeaponSlot() == 2) {
                    waveActorB = ticks;
                }
                // 8 ticks after slot=2 (~0.40s): past scaled atk03_stay (~6t) so visually idle,
                // while unscaled baseline (20t) is still locked in FUNNEL_DEPLOY.
                if (waveActorB >= 0 && ticks >= waveActorB + 8) {
                    ArenaEvidenceCapture.still("funnel-gate-before");
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    primaryHeld = true;
                    waveActorC = 1;
                    advance();
                }
            }
            case 4 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                Vec3 sphereEdge = new Vec3(victim.getX() - 0.90, victim.getY() + 1.35, victim.getZ());
                aimWithMouse(mc, unit, sphereEdge);
                if (primaryHeld && ticks % 5 == 2) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                } else if (!primaryHeld && waveActorC < 4 && ticks % 5 == 0) {
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    primaryHeld = true;
                    waveActorC++;
                }
                if (ticks >= 26) {
                    if (primaryHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        primaryHeld = false;
                    }
                    int ammo = unit.getSyncedWeaponHudAmmoCurrent(2);
                    var funnels = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class, unit.getBoundingBox().inflate(80.0),
                            p -> !p.isImpactOnly() && p.getOwner() == unit
                                    && p.getDeliveryKind() == dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL);
                    ArenaEvidenceCapture.still("funnel-gate-after");
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} ammo={} deployed={} state={}",
                            scenario, ammo, funnels.size(), unit.getSyncedAttackFsmState());
                    if (ammo > 3 || funnels.size() < 3) {
                        return finish("funnel deploy gate refused prompt LMB on target sphere ammo=" + ammo + " deployed=" + funnels.size());
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickFangTailVisual(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("14026", "fang_lifecycle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                waveActorB = 0;
                waveActorC = 0;
                wordsBefore = 0;
                int ownerId = unit.getId();
                int targetId = targets.getFirst().getId();
                waveActorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(targetId) instanceof UnitEntity victim) {
                        double originY = owner.getSourceCombatOrigin().y;
                        double vOffset = victim.getSourceCombatOrigin().y - victim.getY();
                        victim.setNoAi(true);
                        victim.setNoGravity(true);
                        victim.setPos(owner.getX(), originY - vOffset, owner.getZ() + 20.0);
                        victim.setYRot(180.0f);
                        victim.yRotO = 180.0f;
                        victim.setHealth(victim.getMaxHealth());
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("fang tail fixture missing"));
                    }
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                boolean aimed = aimWithMouse(mc, unit, victim.getSourceCombatOrigin());
                waveActorC = aimed ? waveActorC + 1 : 0;
                if (unit.getWeaponSlot() != 2 || unit.getSyncedAttackFsmState() != AttackState.IDLE
                        || ticks < 14 || waveActorC < 3) {
                    return null;
                }
                if (unit.getLockedTargetId() != waveActorA) {
                    if (!useHeld) {
                        mc.options.keyUse.setDown(true);
                        useHeld = true;
                    }
                    return null;
                }
                ArenaEvidenceCapture.still("fang-tail-before");
                ArenaRuntimeTests.pressPrimaryAttack(3);
                primaryHeld = true;
                waveActorB = 0;
                wordsBefore = 0;
                advance();
            }
            case 3 -> {
                if (unit == null || !(mc.level.getEntity(waveActorA) instanceof UnitEntity victim)) return null;
                aimWithMouse(mc, unit, victim.getSourceCombatOrigin().add(-2.0, 1.5, -3.0));
                if (ticks == 3 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                var fangs = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class, unit.getBoundingBox().inflate(80.0),
                        p -> !p.isImpactOnly() && p.getOwner() == unit
                                && p.getDeliveryKind() == dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE);
                if (useHeld && (fangs.size() >= 3 || ticks >= 10)) {
                    mc.options.keyUse.setDown(false);
                    useHeld = false;
                }
                int minTick = fangs.isEmpty() ? 0 : fangs.stream().mapToInt(f -> f.tickCount).min().orElse(0);
                for (var f : fangs) {
                    waveActorB = Math.max(waveActorB, dev.capsulearena.vfx.ArenaSwordLightRuntime.constructedTrailCount(f.getId()));
                    wordsBefore = Math.max(wordsBefore, dev.capsulearena.vfx.ArenaSwordLightRuntime.renderedDrawCount(f.getId()));
                }
                if ((fangs.size() >= 3 && minTick >= 8) || ticks >= 16) {
                    if (primaryHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        primaryHeld = false;
                    }
                    ArenaEvidenceCapture.still("fang-tail-flight");
                    CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} fangs={} constructedMax={} renderedMax={}",
                            scenario, fangs.size(), waveActorB, wordsBefore);
                    if (fangs.size() < 3 || waveActorB < 2 || wordsBefore <= 0) {
                        return finish("remote melee fang missing tale_01/tale_02 contrails constructed="
                                + waveActorB + " rendered=" + wordsBefore);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static boolean aimWithMouse(Minecraft mc, UnitEntity owner, Vec3 targetPoint) {
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 delta = targetPoint.subtract(camera.getPosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        float ye = net.minecraft.util.Mth.wrapDegrees(yaw - camera.getYRot());
        float pe = pitch - camera.getXRot();
        var profile = dev.capsulearena.client.camera.SourceMouseProfile.load();
        double denom = owner.getSourceCameraInputScale() * (profile.mouseSettingRaw208() * 30.0 + 150.0);
        int dx = (int) Math.round(Math.toRadians(ye) * denom * 0.75);
        int dy = (int) Math.round(Math.toRadians(pe) * denom * 0.75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                .capsulearena$injectMouseMotion(dx, profile.invertMouseY() ? -dy : dy, 1.0 / 60.0);
        return Math.abs(ye) < 0.35f && Math.abs(pe) < 0.35f;
    }

    private static void aimAtPoint(Minecraft mc, UnitEntity owner, Vec3 targetPoint) {
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 delta = targetPoint.subtract(cam);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(delta.y, horiz));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        owner.setYRot(yaw);
    }

    private static boolean invokeShieldCrashed(UnitEntity victim) {
        try {
            return (boolean) UnitEntity.class.getMethod("isActiveFormShieldCrashed").invoke(victim);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static int invokeShieldCrashEffectCount(int entityId) {
        try {
            return (int) dev.capsulearena.client.renderer.UnitMeshRenderer.class
                    .getMethod("shieldCrashEffectCount", int.class).invoke(null, entityId);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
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

    private static Integer tickMode1PulseDeferred(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("17017", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var targets = findTargets(unit);
                if (targets.size() != 1) return null;
                int ownerId = unit.getId();
                int victimId = targets.getFirst().getId();
                waveActorA = victimId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(victimId) instanceof UnitEntity victim) {
                        owner.setNoAi(true); owner.setNoGravity(true);
                        victim.setNoAi(true); victim.setNoGravity(true);
                        victim.setPos(owner.getX(), owner.getY(), owner.getZ() + 1.8);
                        victim.setYRot(180.0f); victim.yRotO = 180.0f;
                        victim.setHealth(victim.getMaxHealth());
                        if (dev.capsulearena.data.UnitRegistry.getUnit("3607027") != null) {
                            var npc = ModEntities.UNIT_ENTITY.get().create(level);
                            if (npc != null) {
                                npc.setUnitId("3607027");
                                npc.setNoAi(true); npc.setNoGravity(true);
                                npc.moveTo(owner.getX() + 1.8, owner.getY(), owner.getZ() + 3.0, 180.0f, 0.0f);
                                level.addFreshEntity(npc);
                                npc.setSourceSpForTest(20000);
                                waveActorB = npc.getId();
                            }
                        }
                        owner.setHealth(owner.getMaxHealth() * 0.4f);
                        owner.enterSourceSpecialHurt(victim.getId());
                        owner.setSourceSpForTest(20000);
                        serverFuture.complete("ready");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("mode1 pulse fixture missing"));
                    }
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || ticks < 6) return null;
                mc.player.setYRot(0.0f); mc.player.setXRot(10.0f); unit.setYRot(0.0f);
                ArenaEvidenceCapture.still("mode1-pulse-before");
                int ownerId = unit.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    if (server.overworld().getEntity(ownerId) instanceof UnitEntity owner) {
                        owner.endSourceSpecialHurt(false, Vec3.ZERO);
                        serverFuture.complete("released");
                    } else {
                        serverFuture.completeExceptionally(new IllegalStateException("mode1 pulse owner lost"));
                    }
                });
                advance();
            }
            case 3 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || ticks < 10) return null;
                var victim = mc.level.getEntity(waveActorA) instanceof UnitEntity u ? u : null;
                ArenaEvidenceCapture.still("mode1-pulse-after");
                boolean knocked = victim != null && victim.isSourceReactionKnockdown();
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} unit={} victimKnocked={} victimStatus={} npc78005={}",
                        scenario, unit.getUnitId(), knocked,
                        victim == null ? null : victim.getCurrentSourceUnitStatus(),
                        mc.level.getEntity(waveActorB) instanceof UnitEntity npc ? npc.isSourceUnitSkillActive(78005) : null);
                int npcId = waveActorB;
                server.execute(() -> {
                    if (npcId >= 0 && server.overworld().getEntity(npcId) instanceof UnitEntity npc) npc.discard();
                });
                if (!"17018".equals(unit.getUnitId()) || !knocked) {
                    return finish("deferred Mode-1 entry did not knock down nearby victim unit="
                            + unit.getUnitId() + " knocked=" + knocked);
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickDisadvantageMode1Swap(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("15210", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                int oldOwnerId = unit.getId();
                var oldTargets = findTargets(unit);
                int oldTargetId = oldTargets.isEmpty() ? -1 : oldTargets.getFirst().getId();
                int gen = generation;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(oldOwnerId) instanceof UnitEntity oldOwner)
                            || !(oldOwner.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer sp)) {
                        serverFuture.completeExceptionally(new IllegalStateException("match pilot missing"));
                        return;
                    }
                    Vec3 pos = oldOwner.position();
                    sp.stopRiding();
                    oldOwner.discard();
                    if (oldTargetId >= 0 && level.getEntity(oldTargetId) instanceof UnitEntity ot) ot.discard();
                    var carrier = new dev.capsulearena.battle.SourceBattleLifeRuntime.UnitCarrier(3, 334, 6, 1001);
                    var match = new dev.capsulearena.battle.SourceTimeMatchController(level, 1, 180, 2);
                    var p1 = sp.getUUID();
                    var p2 = java.util.UUID.randomUUID();
                    var u1 = match.spawn(p1, 1, "15210", java.util.Map.of("15210", carrier, "15211", carrier), pos, 0.0f);
                    var u2 = match.spawn(p2, 2, "10001", java.util.Map.of("10001", carrier), pos.add(0, 0, 8), 180.0f);
                    u1.setNoAi(true); u1.setNoGravity(true);
                    u2.setNoAi(true); u2.setNoGravity(true);
                    u1.setTestFixtureGeneration(gen);
                    match.start();
                    sp.startRiding(u1, true);
                    u1.setSourceSpForTest(20000);
                    activeMatch = match;
                    waveActorA = u1.getId();
                    serverFuture.complete(p1.toString());
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                String p1Id = serverFuture.join();
                if (unit == null || ticks < 10) return null;
                mc.player.setYRot(0.0f); mc.player.setXRot(12.0f); unit.setYRot(0.0f);
                ArenaEvidenceCapture.still("disadvantage-mode1-before");
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var match = activeMatch;
                    if (match != null) {
                        var p1 = java.util.UUID.fromString(p1Id);
                        for (int seq = 1; seq <= 3; seq++) {
                            match.session().death(match.session().authorityId(), p1, seq);
                            match.session().admitRespawn(match.session().authorityId(), p1, seq);
                        }
                    }
                    serverFuture.complete("deficit");
                });
                advance();
            }
            case 3 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || ticks < 10) return null;
                ArenaEvidenceCapture.still("disadvantage-mode1-after");
                boolean swapped = "15211".equals(unit.getUnitId()) && unit.isSourceUnitSkillActive(71224);
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} unit={} skill71224Active={} slots={}",
                        scenario, unit.getUnitId(), unit.isSourceUnitSkillActive(71224),
                        unit.getSyncedWeaponHudSourceWeaponId(0) + "," + unit.getSyncedWeaponHudSourceWeaponId(1));
                if (!swapped) {
                    return finish("disadvantage type-4 skill 71224 did not swap 15210 -> 15211 unit="
                            + unit.getUnitId() + " active=" + unit.isSourceUnitSkillActive(71224));
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickSpecialMeleeCameraRelease(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "special_melee");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                mc.player.setYRot(0.0f); mc.player.setXRot(0.0f); unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(3);
                advance();
            }
            case 2 -> {
                if (unit == null || unit.getWeaponSlot() != 3 || unit.getSourceSp() < 30000
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 10) return null;
                var targets = findTargets(unit);
                if (targets.isEmpty()) return null;
                aimAt(mc, unit, targets.getFirst());
                parityCameraGate = installParityCameraGate(mc, unit);
                if (parityCameraGate == null) return finish("could not install camera packet gate");
                ArenaRuntimeTests.pressPrimaryAttack(6);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (unit.getSyncedAttackFsmState() == AttackState.SPECIAL_MELEE_ATTACK
                        && "CINEMATIC".equals(unit.getSpecialAttackPhase().name())) {
                    ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                            .capsulearena$injectMouseMotion(40, 0, 1.0 / 60.0);
                    gaugeAtLand = dev.capsulearena.client.camera.ArenaMouseInputController.rates().yawRate();
                    ArenaEvidenceCapture.still("special-melee-camera-before");
                    initialYawSample = mc.player.getYRot();
                    advance();
                }
            }
            case 4 -> {
                if (unit == null || unit.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                if (!parityCameraGate.held || unit.isSourceCameraInputEnabled()) {
                    return finish("camera enable packet was not held at special melee release");
                }
                for (int i = 0; i < 3; i++) {
                    ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                            .capsulearena$injectMouseMotion(120, 0, 1.0 / 60.0);
                }
                float rate = dev.capsulearena.client.camera.ArenaMouseInputController.rates().yawRate();
                targetHpAfterBreak = Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - initialYawSample));
                ArenaEvidenceCapture.still("special-melee-camera-after");
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} cinematicRate={} releaseRate={} yawDelta={} serverCameraEnabled={}",
                        scenario, gaugeAtLand, rate, targetHpAfterBreak, unit.isSourceCameraInputEnabled());
                parityCameraGate.replay();
                parityCameraGate = null;
                if (Math.abs(gaugeAtLand) > 0.0001f || Math.abs(rate) <= 0.0001f || targetHpAfterBreak <= 1.0f) {
                    return finish("special melee camera release waited for server packet cinematicRate="
                            + gaugeAtLand + " releaseRate=" + rate + " yawDelta=" + targetHpAfterBreak);
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickRoomMode1OverlaySwap(
            Minecraft mc, net.minecraft.server.MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("15411", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                int oldOwnerId = unit.getId();
                var oldTargets = findTargets(unit);
                int oldTargetId = oldTargets.isEmpty() ? -1 : oldTargets.getFirst().getId();
                int gen = generation;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(oldOwnerId) instanceof UnitEntity oldOwner)
                            || !(oldOwner.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer sp)) {
                        serverFuture.completeExceptionally(new IllegalStateException("overlay room pilot missing"));
                        return;
                    }
                    Vec3 pos = oldOwner.position();
                    sp.stopRiding();
                    oldOwner.discard();
                    if (oldTargetId >= 0 && level.getEntity(oldTargetId) instanceof UnitEntity ot) ot.discard();
                    var carrier = new dev.capsulearena.battle.SourceBattleLifeRuntime.UnitCarrier(3, 334, 6, 1001);
                    var match = new dev.capsulearena.battle.SourceTimeMatchController(level, 1, 180, 2);
                    var u1 = match.spawn(sp.getUUID(), 1, "15411",
                            java.util.Map.of("15411", carrier, "15412", carrier), pos, 0.0f);
                    var u2 = match.spawn(java.util.UUID.randomUUID(), 2, "10001",
                            java.util.Map.of("10001", carrier), pos.add(0, 0, 8), 180.0f);
                    u1.setNoAi(true); u1.setNoGravity(true);
                    u2.setNoAi(true); u2.setNoGravity(true);
                    u1.setTestFixtureGeneration(gen);
                    match.start();
                    sp.startRiding(u1, true);
                    activeMatch = match;
                    waveActorA = u1.getId();
                    serverFuture.complete("ready");
                });
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || ticks < 10) return null;
                mc.player.setYRot(0.0f); mc.player.setXRot(12.0f); unit.setYRot(0.0f);
                ArenaEvidenceCapture.still("room-mode1-before");
                int entityId = waveActorA;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    if (server.overworld().getEntity(entityId) instanceof UnitEntity u) {
                        u.setHealth(u.getMaxHealth() * 0.6f);
                        u.setSourceSpForTest(20000);
                    }
                    serverFuture.complete("sp");
                });
                advance();
            }
            case 3 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || ticks < 10) return null;
                ArenaEvidenceCapture.still("room-mode1-after");
                boolean ok = "15412".equals(unit.getUnitId()) && unit.isSourceUnitSkillActive(71284);
                CapsuleArena.LOGGER.info("[Arena combat parity] scenario={} unit={} skill71284Active={}",
                        scenario, unit.getUnitId(), unit.isSourceUnitSkillActive(71284));
                if (!ok) {
                    return finish("room-bound overlay Mode-1 type-2 did not transform 15411 -> 15412 unit="
                            + unit.getUnitId() + " active=" + unit.isSourceUnitSkillActive(71284));
                }
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static ParityCameraGate installParityCameraGate(Minecraft mc, UnitEntity owner) {
        if (mc.getConnection() == null) return null;
        try {
            var field = UnitEntity.class.getDeclaredField("CAMERA_INPUT_ENABLED");
            field.setAccessible(true);
            int id = ((net.minecraft.network.syncher.EntityDataAccessor<?>) field.get(null)).id();
            var conn = mc.getConnection().getConnection();
            io.netty.channel.Channel channel = conn.channel();
            var ctx = channel.pipeline().context(conn);
            if (ctx == null) return null;
            var gate = new ParityCameraGate(channel, owner.getId(), id);
            channel.pipeline().addBefore(ctx.name(), "arena_parity_camera_gate", gate);
            return gate;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static final class ParityCameraGate extends io.netty.channel.ChannelInboundHandlerAdapter {
        private final io.netty.channel.Channel channel;
        private final int entityId, fieldId;
        private boolean sawDisabled;
        private final List<net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket> delayed = new ArrayList<>();
        private volatile boolean held;

        ParityCameraGate(io.netty.channel.Channel channel, int entityId, int fieldId) {
            this.channel = channel;
            this.entityId = entityId;
            this.fieldId = fieldId;
        }

        @Override
        public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket pkt)
                    || pkt.id() != entityId) {
                ctx.fireChannelRead(msg);
                return;
            }
            var all = pkt.packedItems();
            var selected = all.stream()
                    .filter(item -> item.id() == fieldId && Boolean.TRUE.equals(item.value()))
                    .toList();
            if (sawDisabled && !selected.isEmpty()) {
                var remaining = all.stream().filter(item -> item.id() != fieldId).toList();
                delayed.add(new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(entityId, selected));
                held = true;
                if (!remaining.isEmpty()) {
                    ctx.fireChannelRead(new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(entityId, remaining));
                }
                return;
            }
            for (var item : all) {
                if (item.id() == fieldId && Boolean.FALSE.equals(item.value())) sawDisabled = true;
            }
            ctx.fireChannelRead(msg);
        }

        void replay() {
            channel.eventLoop().execute(() -> {
                var ctx = channel.pipeline().context(this);
                if (ctx == null) return;
                delayed.forEach(ctx::fireChannelRead);
                delayed.clear();
                held = false;
                channel.pipeline().remove(this);
            });
        }
    }
}
