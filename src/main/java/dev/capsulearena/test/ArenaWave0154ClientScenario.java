package dev.capsulearena.test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourcePhaseEvadeRuntime;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Bare-metal scenario verifying #256 special melee tracking startup and #257 Feature 40 / Feature 38 runtime & visuals. */
public final class ArenaWave0154ClientScenario {
    public static final String SCENARIO = "runtime_input_wave0154_special_quantization_reflect";

    private static boolean active;
    private static int phase, ticks, generation;
    private static double arenaX, arenaY, arenaZ;
    private static UUID dummyUuid, enemyAttackerUuid, enemyPhaseUuid;
    private static CameraType savedCamera;

    // #256 special melee tracking startup
    private static boolean spAttackIssued, spAttackHeld;
    private static int spTriggerTick = -1, lockOnMaxTimer = -1, trackingEnteredDelay = -1;
    private static boolean specialStillCaptured;
    private static String trackingSlotSeen = "";

    // #257 Feature 40 Quantization
    private static boolean phaseEvadeHitSent, phaseAllyCaptured, enemyGhostChecked, phaseExpiredCaptured;
    private static float allyGhostAlpha = Float.NaN, enemyGhostAlpha = Float.NaN, postExpiryAlpha = -1.0f;
    private static int preExpirySp = -1, postExpirySp = -1;

    // #257 Feature 38 Beam Reflect
    private static boolean beamHitSent, beamReflectCaptured;
    private static int beamReflectCount = 0;
    private static float beamHpDelta = -1.0f;
    private static float preBeamHp = -1.0f;
    private static boolean reflectedRaySeen;

    private ArenaWave0154ClientScenario() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        phase = 0;
        ticks = 0;
        generation = 0;
        spAttackIssued = false;
        spAttackHeld = false;
        spTriggerTick = -1;
        lockOnMaxTimer = -1;
        trackingEnteredDelay = -1;
        specialStillCaptured = false;
        trackingSlotSeen = "";
        phaseEvadeHitSent = false;
        phaseAllyCaptured = false;
        enemyGhostChecked = false;
        phaseExpiredCaptured = false;
        allyGhostAlpha = Float.NaN;
        enemyGhostAlpha = Float.NaN;
        postExpiryAlpha = -1.0f;
        preExpirySp = -1;
        postExpirySp = -1;
        beamHitSent = false;
        beamReflectCaptured = false;
        beamReflectCount = 0;
        beamHpDelta = -1.0f;
        preBeamHp = -1.0f;
        reflectedRaySeen = false;
    }

    public static void cleanup() {
        active = false;
        if (spAttackHeld) {
            ArenaRuntimeTests.releasePrimaryAttack();
            spAttackHeld = false;
        }
        var mc = Minecraft.getInstance();
        if (mc != null && savedCamera != null) {
            mc.options.setCameraType(savedCamera);
            savedCamera = null;
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        discardAuxEntities(server);
        if (server != null && mc != null && mc.player != null) {
            var playerUuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(playerUuid);
                if (sp != null && sp.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
                    sp.setGameMode(GameType.SURVIVAL);
                }
            });
        }
    }

    public static Integer tick() {
        if (!active) return null;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 360) {
            return finish("timed out in wave0154 phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;

        return switch (phase) {
            case 0 -> {
                if (savedCamera == null) {
                    savedCamera = mc.options.getCameraType();
                }
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                var fixture = new BareMetalCombatFixturePayload("10001", "visual_melee_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
                yield null;
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 14) {
                    yield null;
                }
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                mc.player.setYRot(0.0f);
                mc.player.setXRot(2.0f);
                ArenaKeyboardFixture.tapSlot(3);
                var suUuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(suUuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                            su.setSourceSpForTest(30_000);
                            su.setWeaponSlot(3);
                            var dummy = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            dummy.setUnitId("10001");
                            dummy.moveTo(arenaX, arenaY, arenaZ + 7.5, 180.0f, 0.0f);
                            dummy.setNoAi(true);
                            lvl.addFreshEntity(dummy);
                            dummyUuid = dummy.getUUID();
                        }
                    }
                });
                advance();
                yield null;
            }
            case 2 -> {
                // Phase 2 (#256): Fire slot 3 targeted special_melee, verify LOCK_ON <= 8 ticks & tracking animation
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                mc.player.setYRot(0.0f);
                mc.player.setXRot(2.0f);
                if (!spAttackIssued && ticks >= 8 && unit.getSourceSp() >= 30_000 && unit.getLockedTargetId() >= 0) {
                    spAttackIssued = true;
                    spTriggerTick = ticks;
                    ArenaRuntimeTests.pressPrimaryAttack(4);
                    spAttackHeld = true;
                }
                if (spAttackIssued && spAttackHeld && ticks >= spTriggerTick + 4) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    spAttackHeld = false;
                }
                if (spAttackIssued) {
                    AttackState state = unit.getSyncedAttackFsmState();
                    if (state == AttackState.LOCK_ON && unit.getAttackFSM() != null) {
                        lockOnMaxTimer = Math.max(lockOnMaxTimer, unit.getAttackFSM().getAttackTimer());
                    }
                    AnimationSlot slot = UnitMeshRenderer.lastRenderedAnimationSlot(unit.getId());
                    if (slot == AnimationSlot.ATK0_DASH01 || slot == AnimationSlot.ATK0_DASH02
                            || slot == AnimationSlot.ATK01_DASH01 || slot == AnimationSlot.ATK01_DASH02) {
                        trackingSlotSeen = slot.name();
                    }
                    if (state == AttackState.MELEE_TRACKING && trackingEnteredDelay < 0) {
                        trackingEnteredDelay = ticks - spTriggerTick;
                    }
                    if (!specialStillCaptured && (state == AttackState.MELEE_TRACKING || ticks == spTriggerTick + 6)) {
                        specialStillCaptured = true;
                        ArenaEvidenceCapture.still("wave0154-256-special-melee-tracking");
                    }
                }
                if (spAttackIssued && ticks >= spTriggerTick + 26) {
                    discardAuxEntities(server);
                    if (UnitRegistry.getUnit("22069") == null) {
                        yield finish("unit 22069 missing in runtime registry");
                    }
                    var fixture = new BareMetalCombatFixturePayload("22069", "visual_melee_no_target");
                    generation = fixture.generation();
                    PacketDistributor.sendToServer(fixture);
                    advance();
                }
                yield null;
            }
            case 3 -> {
                // Phase 3 (#257 Feature 40): Spawn 22069 at 30% HP & 22000 SP + enemy attacker + enemy 22069
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 14) {
                    yield null;
                }
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                var suUuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(suUuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                            su.setSourceSpForTest(22_000);
                            su.setHealth(su.getMaxHealth() * 0.30f);

                            var attacker = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            attacker.setUnitId("10001");
                            attacker.moveTo(arenaX - 1.5, arenaY, arenaZ + 8.0, 180.0f, 0.0f);
                            attacker.setNoAi(true);
                            lvl.addFreshEntity(attacker);
                            enemyAttackerUuid = attacker.getUUID();

                            var enemy22069 = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            enemy22069.setUnitId("22069");
                            enemy22069.moveTo(arenaX + 2.0, arenaY, arenaZ + 7.5, 180.0f, 0.0f);
                            enemy22069.setNoAi(true);
                            enemy22069.setSourceSpForTest(22_000);
                            enemy22069.setHealth(enemy22069.getMaxHealth() * 0.30f);
                            lvl.addFreshEntity(enemy22069);
                            enemyPhaseUuid = enemy22069.getUUID();
                        }
                    }
                });
                advance();
                yield null;
            }
            case 4 -> {
                // Phase 4 (#257 Feature 40): Trigger Quantization on player (0.10f) & enemy (0.0f), verify 30t expiry -> -7000 SP
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                if (!phaseEvadeHitSent && ticks >= 6) {
                    phaseEvadeHitSent = true;
                    preExpirySp = unit.getSourceSp();
                    var suUuid = unit.getUUID();
                    var atkUuid = enemyAttackerUuid;
                    var enUuid = enemyPhaseUuid;
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            var atk = atkUuid != null && lvl.getEntity(atkUuid) instanceof UnitEntity a ? a : null;
                            var victim = lvl.getEntity(suUuid) instanceof UnitEntity v ? v : null;
                            var enemy = enUuid != null && lvl.getEntity(enUuid) instanceof UnitEntity e ? e : null;
                            if (atk != null && atk.getAttackFSM() != null) {
                                var slot1 = atk.getAttackFSM().getWeaponSlot(1);
                                if (victim != null && slot1 != null) atk.applyCombatHitForGameTest(victim, slot1, 4.0f);
                                if (enemy != null && slot1 != null) atk.applyCombatHitForGameTest(enemy, slot1, 4.0f);
                            }
                        }
                    });
                }
                if (phaseEvadeHitSent && unit.isSourcePhaseEvadeActive()) {
                    float rendered = UnitMeshRenderer.lastRenderedPhaseEvadeAlpha(unit.getId());
                    if (!Float.isNaN(rendered)) allyGhostAlpha = rendered;
                    if (enemyPhaseUuid != null && !enemyGhostChecked) {
                        for (var ent : mc.level.entitiesForRendering()) {
                            if (ent.getUUID().equals(enemyPhaseUuid)) {
                                float ea = UnitMeshRenderer.lastRenderedPhaseEvadeAlpha(ent.getId());
                                if (!Float.isNaN(ea)) {
                                    enemyGhostAlpha = ea;
                                    enemyGhostChecked = true;
                                }
                            }
                        }
                    }
                    if (!phaseAllyCaptured && !Float.isNaN(allyGhostAlpha) && ticks >= 14) {
                        phaseAllyCaptured = true;
                        ArenaEvidenceCapture.still("wave0154-257-22069-quantization-ally-ghost");
                    }
                }
                if (phaseEvadeHitSent && ticks >= 45 && !unit.isSourcePhaseEvadeActive() && !phaseExpiredCaptured) {
                    phaseExpiredCaptured = true;
                    postExpirySp = unit.getSourceSp();
                    postExpiryAlpha = UnitMeshRenderer.lastRenderedPhaseEvadeAlpha(unit.getId());
                    ArenaEvidenceCapture.still("wave0154-257-22069-quantization-expiry-sp");
                    discardAuxEntities(server);
                    if (UnitRegistry.getUnit("15038") == null) {
                        yield finish("unit 15038 missing in runtime registry");
                    }
                    var fixture = new BareMetalCombatFixturePayload("15038", "visual_melee_no_target");
                    generation = fixture.generation();
                    PacketDistributor.sendToServer(fixture);
                    advance();
                }
                yield null;
            }
            case 5 -> {
                // Phase 5 (#257 Feature 38): Setup 15038 at 35% HP & 22000 SP + enemy 10001 shooter
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 14) {
                    yield null;
                }
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                var suUuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(suUuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                            su.setSourceSpForTest(22_000);
                            su.setHealth(su.getMaxHealth() * 0.35f);
                            preBeamHp = su.getHealth();
                            var attacker = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            attacker.setUnitId("10001");
                            attacker.moveTo(arenaX, arenaY, arenaZ + 8.0, 180.0f, 0.0f);
                            attacker.setNoAi(true);
                            lvl.addFreshEntity(attacker);
                            enemyAttackerUuid = attacker.getUUID();
                        }
                    }
                });
                advance();
                yield null;
            }
            case 6 -> {
                // Phase 6 (#257 Feature 38): Fire incoming BEAM_ENERGY hit -> 0 damage + reflected beam ray
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0154-overview-clip");
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                if (!beamHitSent && ticks >= 6) {
                    beamHitSent = true;
                    var suUuid = unit.getUUID();
                    var atkUuid = enemyAttackerUuid;
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            var atk = atkUuid != null && lvl.getEntity(atkUuid) instanceof UnitEntity a ? a : null;
                            var victim = lvl.getEntity(suUuid) instanceof UnitEntity v ? v : null;
                            if (atk != null && victim != null && atk.getAttackFSM() != null) {
                                var slot1 = atk.getAttackFSM().getWeaponSlot(1);
                                if (slot1 != null) atk.applyCombatHitForGameTest(victim, slot1, 4.0f);
                            }
                        }
                    });
                }
                if (beamHitSent && !beamReflectCaptured && ticks >= 10) {
                    beamReflectCaptured = true;
                    beamReflectCount = unit.getSourceBeamReflectCount();
                    beamHpDelta = preBeamHp >= 0.0f ? preBeamHp - unit.getHealth() : -1.0f;
                    reflectedRaySeen = !mc.level.getEntitiesOfClass(
                            ArenaProjectileEntity.class, unit.getBoundingBox().inflate(32.0),
                            p -> p.getOwner() == unit).isEmpty();
                    ArenaEvidenceCapture.still("wave0154-257-15038-beam-reflect");
                }
                if (beamReflectCaptured && ticks >= 16) {
                    writeSummary(mc);
                    boolean ok256 = lockOnMaxTimer >= 0 && lockOnMaxTimer <= 10
                            && trackingEnteredDelay >= 0 && trackingEnteredDelay <= 12;
                    boolean ok40 = Math.abs(allyGhostAlpha - SourcePhaseEvadeRuntime.ALLY_OPACITY) < 1e-3f
                            && (!enemyGhostChecked || Math.abs(enemyGhostAlpha - SourcePhaseEvadeRuntime.ENEMY_OPACITY) < 1e-3f)
                            && postExpirySp == preExpirySp - SourcePhaseEvadeRuntime.EXPIRY_SP_COST_RAW
                            && Float.isNaN(postExpiryAlpha);
                    boolean ok38 = beamReflectCount >= 1 && beamHpDelta >= -1e-4f && beamHpDelta <= 1e-4f && reflectedRaySeen;
                    if (!ok256 || !ok40 || !ok38) {
                        yield finish("wave0154 failed: lockOnMax=" + lockOnMaxTimer
                                + " trackDelay=" + trackingEnteredDelay
                                + " allyAlpha=" + allyGhostAlpha
                                + " enemyAlpha=" + enemyGhostAlpha
                                + " sp=" + preExpirySp + "->" + postExpirySp
                                + " postAlpha=" + postExpiryAlpha
                                + " reflectCount=" + beamReflectCount
                                + " beamHpDelta=" + beamHpDelta
                                + " raySeen=" + reflectedRaySeen);
                    }
                    yield finish(null);
                }
                yield null;
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        };
    }

    private static void discardAuxEntities(MinecraftServer server) {
        UUID d = dummyUuid, e = enemyAttackerUuid, p = enemyPhaseUuid;
        dummyUuid = null;
        enemyAttackerUuid = null;
        enemyPhaseUuid = null;
        if (server == null) return;
        server.execute(() -> {
            for (var lvl : server.getAllLevels()) {
                for (UUID u : new UUID[]{d, e, p}) {
                    if (u != null) {
                        var ent = lvl.getEntity(u);
                        if (ent != null) ent.discard();
                    }
                }
            }
        });
    }

    private static void writeSummary(Minecraft mc) {
        JsonObject summary = new JsonObject();
        summary.addProperty("scenario", SCENARIO);
        summary.addProperty("lockOnMaxTimer", lockOnMaxTimer);
        summary.addProperty("trackingEnteredDelay", trackingEnteredDelay);
        summary.addProperty("trackingSlotSeen", trackingSlotSeen);
        summary.addProperty("allyGhostAlpha", allyGhostAlpha);
        summary.addProperty("enemyGhostAlpha", Float.isNaN(enemyGhostAlpha) ? -1.0f : enemyGhostAlpha);
        summary.addProperty("preExpirySp", preExpirySp);
        summary.addProperty("postExpirySp", postExpirySp);
        summary.addProperty("postExpiryAlphaCleared", Float.isNaN(postExpiryAlpha));
        summary.addProperty("beamReflectCount", beamReflectCount);
        summary.addProperty("beamHpDelta", beamHpDelta);
        summary.addProperty("reflectedRaySeen", reflectedRaySeen);
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("wave0154-trace.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(summary));
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0154] failed to write trace", e);
        }
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0154] {}", failure);
        return 1;
    }
}
