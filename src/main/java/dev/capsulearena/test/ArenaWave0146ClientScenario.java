package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.hud.ArenaHitWordRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Client before/after scenarios and still-frame captures for Wave 6 parity issues (#209-#214). */
public final class ArenaWave0146ClientScenario {
    public static final String SPLIT_209 = "runtime_input_wave0146_split_209";
    public static final String REPAIR_210 = "runtime_input_wave0146_repair_210";
    public static final String RUSH_MELEE_211 = "runtime_input_wave0146_rush_melee_211";
    public static final String MELEE_BODY_213 = "runtime_input_wave0146_melee_body_213";
    public static final String DOWNED_HIT_214 = "runtime_input_wave0146_downed_hit_214";

    private static String scenario = "";
    private static int phase;
    private static int ticks;
    private static int generation;
    private static boolean primaryHeld;
    private static CompletableFuture<String> serverFuture;

    private static int actorA = -1;
    private static int actorB = -1;
    private static double metricD;
    private static double metricE;
    private static float initialHpA;
    private static float initialHpB;
    private static float lastObservedHp;
    private static int hitPulses;
    private static int wordCountBefore;
    private static int soundSeqBefore;
    private static boolean afterCaptured;
    private static boolean sawHealWord;
    private static boolean sawDownedBeamPass;
    private static boolean sawDownedImpact;
    private static final Set<Integer> seenChildIds = new HashSet<>();
    private static final Set<Integer> seenChildTargets = new HashSet<>();

    private ArenaWave0146ClientScenario() {}

    public static boolean handles(String id) {
        return SPLIT_209.equals(id)
                || REPAIR_210.equals(id)
                || RUSH_MELEE_211.equals(id)
                || MELEE_BODY_213.equals(id)
                || DOWNED_HIT_214.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = 0;
        ticks = 0;
        generation = 0;
        serverFuture = null;
        actorA = -1;
        actorB = -1;
        metricD = 0.0;
        metricE = 0.0;
        initialHpA = 0.0f;
        initialHpB = 0.0f;
        lastObservedHp = 0.0f;
        hitPulses = 0;
        wordCountBefore = 0;
        soundSeqBefore = 0;
        afterCaptured = false;
        sawHealWord = false;
        sawDownedBeamPass = false;
        sawDownedImpact = false;
        seenChildIds.clear();
        seenChildTargets.clear();
    }

    public static void cleanup() {
        if (primaryHeld) {
            ArenaRuntimeTests.releasePrimaryAttack();
            primaryHeld = false;
        }
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 420) {
            return finish("timed out in " + scenario + " phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case SPLIT_209 -> tickSplit209(mc, server, unit);
            case REPAIR_210 -> tickRepair210(mc, server, unit);
            case RUSH_MELEE_211 -> tickRushMelee211(mc, server, unit);
            case MELEE_BODY_213 -> tickMeleeBody213(mc, server, unit);
            case DOWNED_HIT_214 -> tickDownedHit214(mc, server, unit);
            default -> finish("unknown scenario " + scenario);
        };
    }

    private static Integer tickSplit209(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10043", "advanced_projectile");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int targetAId = existing.getFirst().getId();
                actorA = targetAId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(targetAId) instanceof UnitEntity targetA)) {
                        serverFuture.completeExceptionally(new IllegalStateException("split fixture missing"));
                        return;
                    }
                    configureDurableTarget(targetA, owner.getX() - 2.0, owner.getY(), owner.getZ() + 44.0, 2000.0f);
                    UnitEntity targetB = ModEntities.UNIT_ENTITY.get().create(level);
                    if (targetB == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("second split target failed"));
                        return;
                    }
                    targetB.setUnitId("10001");
                    targetB.setPos(owner.getX() + 3.5, owner.getY(), owner.getZ() + 46.0);
                    targetB.setYRot(180.0f);
                    targetB.addTag(ArenaTestFixtures.TAG);
                    level.addFreshEntity(targetB);
                    configureDurableTarget(targetB, owner.getX() + 3.5, owner.getY(), owner.getZ() + 46.0, 2000.0f);
                    actorB = targetB.getId();
                    metricD = owner.getX();
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(2.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) {
                    return null;
                }
                var tA = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                var tB = mc.level.getEntity(actorB) instanceof UnitEntity u ? u : null;
                if (tA != null && tB != null) {
                    aimAtPoint(mc, unit, tA.getSourceCombatOrigin().add(tB.getSourceCombatOrigin()).scale(0.5));
                } else if (tA != null) {
                    aimAt(mc, unit, tA);
                }
                initialHpA = tA != null ? tA.getHealth() : 2000.0f;
                initialHpB = tB != null ? tB.getHealth() : 2000.0f;
                ArenaEvidenceCapture.still("wave0146-209-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                var children = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                        unit.getBoundingBox().inflate(96.0),
                        p -> p.getOwner() == unit && p.getSourceWeaponId() == 45055 && !p.isImpactOnly());
                for (var child : children) {
                    seenChildIds.add(child.getId());
                    if (child.getSourceFunnelTargetId() > 0) seenChildTargets.add(child.getSourceFunnelTargetId());
                    metricE = Math.max(metricE, Math.abs(child.getX() - metricD));
                }
                if (!afterCaptured && (seenChildIds.size() >= 6 || ticks >= 58)) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0146-209-after");
                }
                if (ticks >= 105) {
                    var tA = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                    var tB = mc.level.getEntity(actorB) instanceof UnitEntity u ? u : null;
                    float hpA = tA != null ? tA.getHealth() : initialHpA;
                    float hpB = tB != null ? tB.getHealth() : initialHpB;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0146] scenario={} children={} targets={} spreadX={} hpA={}..{} hpB={}..{}",
                            scenario, seenChildIds.size(), seenChildTargets.size(), metricE,
                            initialHpA, hpA, initialHpB, hpB);
                    if (seenChildIds.size() < 15 || seenChildTargets.size() < 2
                            || hpA >= initialHpA || hpB >= initialHpB) {
                        return finish("split pod incomplete children=" + seenChildIds.size()
                                + " targets=" + seenChildTargets.size() + " hpA=" + hpA + " hpB=" + hpB);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickRepair210(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("12011", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int allyId = existing.getFirst().getId();
                actorA = allyId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(allyId) instanceof UnitEntity ally)) {
                        serverFuture.completeExceptionally(new IllegalStateException("repair fixture missing"));
                        return;
                    }
                    var scoreboard = server.getScoreboard();
                    PlayerTeam team = scoreboard.getPlayerTeam("wave0146_ally");
                    if (team == null) team = scoreboard.addPlayerTeam("wave0146_ally");
                    scoreboard.addPlayerToTeam(owner.getScoreboardName(), team);
                    scoreboard.addPlayerToTeam(ally.getScoreboardName(), team);
                    configureDurableTarget(ally, owner.getX(), owner.getY(), owner.getZ() + 10.0, 480.0f);
                    ally.setHealth(120.0f);
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(0.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 2
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) {
                    return null;
                }
                var ally = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (ally == null) return null;
                aimAt(mc, unit, ally);
                initialHpA = ally.getHealth();
                wordCountBefore = (int) ArenaHitWordRenderer.birthCount();
                ArenaEvidenceCapture.still("wave0146-210-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                for (var state : ArenaHitWordRenderer.stateSnapshot()) {
                    if (state.gridId() == 110006) sawHealWord = true;
                }
                var ally = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                float hpNow = ally != null ? ally.getHealth() : initialHpA;
                if (!afterCaptured && ((sawHealWord && hpNow >= initialHpA + 25.0f) || ticks >= 88)) {
                    if (hitPulses < 3 && ticks < 88) {
                        hitPulses++;
                    } else {
                        afterCaptured = true;
                        ArenaEvidenceCapture.still("wave0146-210-after");
                    }
                }
                if (ticks >= 95) {
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0146] scenario={} hpBefore={} hpAfter={} healWord={}",
                            scenario, initialHpA, hpNow, sawHealWord);
                    if (hpNow < initialHpA + 30.0f || !sawHealWord) {
                        return finish("repair shot did not heal ally hpBefore=" + initialHpA
                                + " hpAfter=" + hpNow + " healWord=" + sawHealWord);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickRushMelee211(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("17018", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int targetId = existing.getFirst().getId();
                actorA = targetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(targetId) instanceof UnitEntity target)) {
                        serverFuture.completeExceptionally(new IllegalStateException("rush melee fixture missing"));
                        return;
                    }
                    configureDurableTarget(target, owner.getX(), owner.getY(), owner.getZ() + 4.5, 1000.0f);
                    metricD = target.getZ();
                    metricE = owner.getZ();
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(6.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 2
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) {
                    return null;
                }
                var target = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (target == null) return null;
                initialHpA = target.getHealth();
                lastObservedHp = initialHpA;
                metricD = target.getZ();
                metricE = unit.getZ();
                ArenaEvidenceCapture.still("wave0146-211-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                metricE = Math.max(metricE, unit.getZ());
                var target = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (target != null && target.getHealth() + 1.0E-4f < lastObservedHp) {
                    hitPulses++;
                    lastObservedHp = target.getHealth();
                }
                if (!afterCaptured && ticks >= 18) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0146-211-after");
                }
                if (ticks >= 45) {
                    boolean passedThrough = metricE > metricD - 0.1;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0146] scenario={} hitPulses={} maxOwnerZ={} targetZ={} passedThrough={}",
                            scenario, hitPulses, metricE, metricD, passedThrough);
                    if (hitPulses < 3 || passedThrough) {
                        return finish("rush melee failed hitPulses=" + hitPulses
                                + " maxOwnerZ=" + metricE + " targetZ=" + metricD);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickMeleeBody213(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int farTargetId = existing.getFirst().getId();
                actorB = farTargetId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(farTargetId) instanceof UnitEntity farTarget)) {
                        serverFuture.completeExceptionally(new IllegalStateException("melee body fixture missing"));
                        return;
                    }
                    configureDurableTarget(farTarget, owner.getX(), owner.getY(), owner.getZ() + 7.5, 1000.0f);
                    UnitEntity blocker = ModEntities.UNIT_ENTITY.get().create(level);
                    if (blocker == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("blocker create failed"));
                        return;
                    }
                    blocker.setUnitId("10001");
                    blocker.setPos(owner.getX(), owner.getY(), owner.getZ() + 2.3);
                    blocker.setYRot(180.0f);
                    blocker.addTag(ArenaTestFixtures.TAG);
                    level.addFreshEntity(blocker);
                    configureDurableTarget(blocker, owner.getX(), owner.getY(), owner.getZ() + 2.3, 1000.0f);
                    actorA = blocker.getId();
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 0
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) {
                    return null;
                }
                var blocker = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (blocker == null) return null;
                metricD = blocker.getZ();
                metricE = unit.getZ();
                ArenaEvidenceCapture.still("wave0146-213-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                if (ticks == 14 || ticks == 24) {
                    ArenaRuntimeTests.pressPrimaryAttack(3);
                    primaryHeld = true;
                } else if ((ticks == 17 || ticks == 27) && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                metricE = Math.max(metricE, unit.getZ());
                if (!afterCaptured && ticks >= 22) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0146-213-after");
                }
                if (ticks >= 40) {
                    boolean passedThrough = metricE > metricD - 0.1;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0146] scenario={} maxOwnerZ={} blockerZ={} passedThrough={}",
                            scenario, metricE, metricD, passedThrough);
                    if (passedThrough) {
                        return finish("melee lunge passed through scene body maxOwnerZ=" + metricE
                                + " blockerZ=" + metricD);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickDownedHit214(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int victimId = existing.getFirst().getId();
                actorA = victimId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(victimId) instanceof UnitEntity victim)) {
                        serverFuture.completeExceptionally(new IllegalStateException("downed fixture missing"));
                        return;
                    }
                    configureDurableTarget(victim, owner.getX(), owner.getY(), owner.getZ() + 2.8, 2000.0f);
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null) return null;
                var victim = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (victim == null) return null;
                if (victim.getCurrentSourceUnitStatus() != SourceUnitHurtState.KNOCKDOWN) {
                    if (ticks % 8 == 1) {
                        ArenaRuntimeTests.pressPrimaryAttack(3);
                        primaryHeld = true;
                    } else if (ticks % 8 == 4 && primaryHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        primaryHeld = false;
                    }
                    return null;
                }
                if (primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                int ownerId = unit.getId();
                int victimId = victim.getId();
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (level.getEntity(ownerId) instanceof UnitEntity owner
                            && level.getEntity(victimId) instanceof UnitEntity v) {
                        owner.setPos(v.getX(), v.getY(), v.getZ() - 10.0);
                        metricD = v.getZ();
                    }
                    serverFuture.complete("repositioned");
                });
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 3 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 10) {
                    return null;
                }
                var victim = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (victim == null) return null;
                aimAtPoint(mc, unit, new Vec3(victim.getX(), victim.getY() + 0.5, victim.getZ()));
                if (ticks < 13) return null;
                wordCountBefore = (int) ArenaHitWordRenderer.birthCount();
                soundSeqBefore = unit.getWeaponSoundSequence();
                ArenaEvidenceCapture.still("wave0146-214-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 4 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                var beams = mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                        unit.getBoundingBox().inflate(64.0),
                        p -> p.getOwner() == unit && p.getSourceWeaponId() == 41002);
                for (var b : beams) {
                    if (b.getImpactTargetId() == actorA || b.isImpactOnly()) sawDownedImpact = true;
                    if (!b.isImpactOnly() && b.getBeamEnd().z > metricD + 2.0) sawDownedBeamPass = true;
                }
                if (!afterCaptured && ticks >= 4) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0146-214-after");
                }
                if (ticks >= 14) {
                    int wordDelta = (int) ArenaHitWordRenderer.birthCount() - wordCountBefore;
                    int soundDelta = unit.getWeaponSoundSequence() - soundSeqBefore;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0146] scenario={} impact={} passThrough={} wordDelta={} soundDelta={}",
                            scenario, sawDownedImpact, sawDownedBeamPass, wordDelta, soundDelta);
                    if (sawDownedImpact || !sawDownedBeamPass || wordDelta > 0) {
                        return finish("downed victim still triggered impact=" + sawDownedImpact
                                + " passThrough=" + sawDownedBeamPass + " wordDelta=" + wordDelta);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static void configureDurableTarget(UnitEntity unit, double x, double y, double z, float maxHp) {
        unit.setPos(x, y, z);
        unit.setYRot(180.0f);
        unit.yRotO = 180.0f;
        unit.setNoAi(true);
        unit.setNoGravity(true);
        var maxHealth = unit.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) maxHealth.setBaseValue(maxHp);
        unit.setHealth(maxHp);
    }

    private static List<UnitEntity> findTargets(UnitEntity owner) {
        return owner.level().getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(80.0),
                v -> v != owner && v.isAlive()).stream()
                .sorted(Comparator.comparingDouble(v -> v.distanceToSqr(owner)))
                .toList();
    }

    private static void aimAt(Minecraft mc, UnitEntity owner, UnitEntity target) {
        aimAtPoint(mc, owner, target.getSourceCombatOrigin());
    }

    private static void aimAtPoint(Minecraft mc, UnitEntity owner, Vec3 aim) {
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 delta = aim.subtract(cam);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(delta.y, horiz));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        owner.setYRot(yaw);
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0146] {}", failure);
        return 1;
    }
}
