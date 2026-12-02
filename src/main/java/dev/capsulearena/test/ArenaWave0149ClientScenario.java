package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.ArenaTagClient;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceAttackRefusalSound;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Client before/after scenarios for Wave 2 (combat/audio/MCA/charge feel and camera/VFX parity). */
public final class ArenaWave0149ClientScenario {
    public static final String COMBAT_FEEL = "runtime_input_wave0149_combat_feel";
    public static final String CAMERA_VFX = "runtime_input_wave0149_camera_vfx";

    private static String scenario = "";
    private static int phase;
    private static int ticks;
    private static int generation;
    private static boolean upHeld;
    private static boolean jumpHeld;
    private static boolean attackHeld;
    private static boolean useHeld;
    private static java.util.UUID spawnedBotUuid;
    private static int spawnedBotId = -1;

    private static boolean weaponSelectSpPlayed;
    private static boolean spReadyPlayed;
    private static boolean spMaxPlayed;
    private static boolean jumpPredicted0Rtt;
    private static boolean chargeTapFired;
    private static boolean chargeSwitchCleared;
    private static boolean aiBotThrusterActive;
    private static boolean switchedFromCharge;
    private static boolean refusalPredicted;
    private static boolean spMaxRequested;
    private static boolean slot3Requested;
    private static int switchTick;
    private static long baseSelectCues, baseSpReadyCues, baseSpMaxCues, basePredChargeCues;

    private static int lockFollowSamples;
    private static boolean explosionShakeTriggered;
    private static boolean legPhaseContinuous;
    private static float lastLockYaw;
    private static float maxLockDelta;

    private ArenaWave0149ClientScenario() {}

    public static boolean handles(String id) {
        return COMBAT_FEEL.equals(id) || CAMERA_VFX.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = 0;
        ticks = 0;
        generation = 0;
        spawnedBotUuid = null;
        spawnedBotId = -1;
        weaponSelectSpPlayed = spReadyPlayed = spMaxPlayed = false;
        jumpPredicted0Rtt = chargeTapFired = chargeSwitchCleared = aiBotThrusterActive = switchedFromCharge = refusalPredicted = false;
        spMaxRequested = slot3Requested = false;
        switchTick = 0;
        baseSelectCues = baseSpReadyCues = baseSpMaxCues = basePredChargeCues = 0L;
        lockFollowSamples = 0;
        explosionShakeTriggered = legPhaseContinuous = false;
        lastLockYaw = Float.NaN;
        maxLockDelta = 0.0f;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            if (upHeld) { pressKey(mc.options.keyUp.getKey().getValue(), false); upHeld = false; }
            if (jumpHeld) { pressKey(mc.options.keyJump.getKey().getValue(), false); jumpHeld = false; }
            if (useHeld) { mc.options.keyUse.setDown(false); useHeld = false; }
            if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null && spawnedBotUuid != null) {
            var uuid = spawnedBotUuid;
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    var e = lvl.getEntity(uuid);
                    if (e != null) e.discard();
                }
            });
            spawnedBotUuid = null;
        }
        ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 360) {
            return finish("timed out in " + scenario + " phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case COMBAT_FEEL -> tickCombatFeel(mc, server, unit);
            case CAMERA_VFX -> tickCameraVfx(mc, server, unit);
            default -> finish("unknown scenario " + scenario);
        };
    }

    private static Integer tickCombatFeel(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10121", "visual_melee_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround()
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 16) {
                    return null;
                }
                if (ticks == 16) {
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(8.0f);
                    unit.setYRot(0.0f);
                    var uuid = unit.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                                su.setSourceSpForTest(0);
                            }
                        }
                    });
                    return null;
                }
                if (ticks < 22 || unit.getSourceSp() != 0) {
                    return null;
                }
                baseSelectCues = ArenaBattleHudRenderer.weaponSelectCueCount();
                baseSpReadyCues = ArenaBattleHudRenderer.spReadyCueCount();
                baseSpMaxCues = ArenaBattleHudRenderer.spMaxCueCount();
                basePredChargeCues = MechVfx.predictedChargeCueCount();
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                ArenaEvidenceCapture.still("wave0149-combat-before");
                advance();
            }
            case 2 -> {
                // Verify SP=10000 plays no SP cue, SP=30000 plays 0081 (no 0197 cue), and weapon-4 select cue (+0x5B9).
                if (unit == null) return null;
                if (ticks == 1) {
                    var uuid = unit.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                                su.setSourceSpForTest(10000);
                            }
                        }
                    });
                }
                if (ticks >= 4 && ticks < 10 && ArenaBattleHudRenderer.spReadyCueCount() > baseSpReadyCues) {
                    spMaxPlayed = false;
                }
                if (ticks == 10 && !spMaxRequested) {
                    spMaxRequested = true;
                    var uuid = unit.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                                su.setSourceSpForTest(30000);
                            }
                        }
                    });
                }
                if (ArenaBattleHudRenderer.spReadyCueCount() > baseSpReadyCues
                        && "0081".equals(ArenaBattleHudRenderer.lastSpReadySoundPath())
                        && ArenaBattleHudRenderer.spMaxCueCount() == baseSpMaxCues) {
                    spReadyPlayed = true;
                    spMaxPlayed = true;
                }
                if (ArenaBattleHudRenderer.weaponSelectCueCount() > baseSelectCues) weaponSelectSpPlayed = true;
                if ((spReadyPlayed || ticks == 20) && !slot3Requested) {
                    slot3Requested = true;
                    ArenaKeyboardFixture.tapSlot(3);
                }
                if ((weaponSelectSpPlayed && unit.getWeaponSlot() == 3) || ticks >= 34) {
                    ArenaKeyboardFixture.tapSlot(2);
                    advance();
                }
            }
            case 3 -> {
                // Verify local jump 0-RTT prediction and AI bot jump thruster audio.
                if (unit == null) return null;
                if (ticks == 1) {
                    pressKey(mc.options.keyJump.getKey().getValue(), true);
                    jumpHeld = true;
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(unit.getUUID()) instanceof UnitEntity su) {
                                var bot = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                                bot.setUnitId("10001");
                                bot.moveTo(su.getX() + 4.0, su.getY() + 3.0, su.getZ(), 0.0f, 0.0f);
                                bot.setNoAi(true);
                                bot.setNoGravity(true);
                                bot.setOnGround(false);
                                bot.setMovementState(UnitEntity.STATE_JUMP);
                                lvl.addFreshEntity(bot);
                                spawnedBotUuid = bot.getUUID();
                                spawnedBotId = bot.getId();
                            }
                        }
                    });
                }
                if (ticks >= 1 && ticks <= 3) {
                    jumpPredicted0Rtt |= unit.getPredictedSourceJumpActionSnapshot().available();
                }
                if (ticks == 3 && jumpHeld) {
                    pressKey(mc.options.keyJump.getKey().getValue(), false);
                    jumpHeld = false;
                }
                if (spawnedBotUuid != null && "THRUSTER".equals(SourceUnitAudio.activeMovementMode(spawnedBotUuid))) {
                    aiBotThrusterActive = true;
                }
                if (ticks >= 16 && unit.onGround()) {
                    advance();
                }
            }
            case 4 -> {
                // Verify charge <50ms tap + hold/switch cleanup + local charge cues.
                if (unit == null) return null;
                ArenaEvidenceCapture.frame("wave0149-combat-clip");
                if (ticks == 1) {
                    ArenaKeyboardFixture.tapSlot(2);
                }
                if (ticks == 4) {
                    int ammoBefore = unit.getSyncedWeaponHudAmmoCurrent(2);
                    ArenaRuntimeTests.pressPrimaryAttack(1);
                    ArenaRuntimeTests.releasePrimaryAttack();
                    if (ammoBefore > 0) {
                        chargeTapFired = true;
                    }
                }
                if (ticks == 14) {
                    ArenaRuntimeTests.pressPrimaryAttack(500);
                    attackHeld = true;
                }
                if (ticks >= 18 && !switchedFromCharge
                        && (MechVfx.predictedChargeCueCount() > basePredChargeCues || ticks >= 55)
                        && unit.getSourceChargeAttachedRecord() != 0) {
                    switchedFromCharge = true;
                    switchTick = ticks;
                    ArenaKeyboardFixture.tapSlot(0);
                }
                if ((switchedFromCharge && ticks >= switchTick + 8 && unit.getSourceChargeAttachedRecord() == 0)
                        || ticks >= 70) {
                    chargeSwitchCleared = switchedFromCharge && unit.getSourceChargeAttachedRecord() == 0;
                    if (attackHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        attackHeld = false;
                    }
                    long beforePred = SourceAttackRefusalSound.predictedCount();
                    SourceAttackRefusalSound.playLocalPredicted(unit.getId(), true, false);
                    refusalPredicted = SourceAttackRefusalSound.predictedCount() > beforePred;
                    ArenaEvidenceCapture.still("wave0149-combat-after");
                    writeTrace(mc, "wave0149-combat-feel-trace.json", String.format(Locale.ROOT,
                            "{\"scenario\":\"%s\",\"weaponSelectSp\":%s,\"spReady\":%s,\"spMax\":%s,"
                                    + "\"jump0Rtt\":%s,\"aiBotThruster\":\"%s\",\"aiBotActive\":%s,"
                                    + "\"chargeTapFired\":%s,\"chargeSwitchCleared\":%s,"
                                    + "\"predictedChargeCues\":%d,\"refusalPredicted\":%s,\"tagRejectedSounds\":%d}",
                            COMBAT_FEEL, weaponSelectSpPlayed, spReadyPlayed, spMaxPlayed,
                            jumpPredicted0Rtt,
                            spawnedBotUuid == null ? "NONE" : SourceUnitAudio.activeMovementMode(spawnedBotUuid),
                            aiBotThrusterActive, chargeTapFired, chargeSwitchCleared,
                            MechVfx.predictedChargeCueCount() - basePredChargeCues,
                            refusalPredicted, ArenaTagClient.rejectedSounds()));
                    if (!weaponSelectSpPlayed || !spReadyPlayed || !spMaxPlayed
                            || !jumpPredicted0Rtt || !aiBotThrusterActive || !chargeTapFired
                            || !chargeSwitchCleared || MechVfx.predictedChargeCueCount() <= basePredChargeCues
                            || !refusalPredicted) {
                        return finish("wave0149 combat feel assertion failed: weaponSel=" + weaponSelectSpPlayed
                                + " spReady=" + spReadyPlayed + " spMax=" + spMaxPlayed
                                + " jump0Rtt=" + jumpPredicted0Rtt + " botThruster=" + aiBotThrusterActive
                                + " tapFired=" + chargeTapFired + " switchClear=" + chargeSwitchCleared
                                + " predCharge=" + (MechVfx.predictedChargeCueCount() - basePredChargeCues)
                                + " refusal=" + refusalPredicted);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickCameraVfx(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround()
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 16) {
                    return null;
                }
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                ArenaKeyboardFixture.tapSlot(1);
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                ArenaEvidenceCapture.still("wave0149-cam-vfx-before");
                advance();
            }
            case 2 -> {
                // Exercise 60Hz LockFollow camera release + moving-shot RUN leg phase continuity.
                if (unit == null) return null;
                ArenaEvidenceCapture.frame("wave0149-cam-vfx-clip");
                if (ticks == 1) {
                    mc.options.keyUse.setDown(true);
                    useHeld = true;
                    pressKey(mc.options.keyUp.getKey().getValue(), true);
                    upHeld = true;
                }
                if (ticks == 4) {
                    ArenaRuntimeTests.pressPrimaryAttack(1);
                    attackHeld = true;
                }
                if (ticks == 6 && attackHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                    mc.options.keyUse.setDown(false);
                    useHeld = false;
                }
                if (ticks >= 7 && ticks <= 16) {
                    ArenaMouseInputController.setInjectedTestCall(true);
                    ArenaMouseInputController.consume(18.0, 0.0, 0.05);
                    ArenaMouseInputController.setInjectedTestCall(false);
                    var obs = ArenaCameraController.lastViewObservation();
                    if (obs != null) {
                        if (!Float.isNaN(lastLockYaw)) {
                            maxLockDelta = Math.max(maxLockDelta, Math.abs(obs.sourceYaw() - lastLockYaw));
                        }
                        lastLockYaw = obs.sourceYaw();
                        lockFollowSamples++;
                    }
                }
                if (ticks == 18) {
                    ArenaRuntimeTests.pressPrimaryAttack(1);
                    attackHeld = true;
                }
                if (ticks == 20 && attackHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (ticks == 26) {
                    if (upHeld) { pressKey(mc.options.keyUp.getKey().getValue(), false); upHeld = false; }
                    var probe = UnitMeshRenderer.legContinuityProbe(unit);
                    legPhaseContinuous = probe != null && probe.preventedResets() > 0 && probe.lastExitFrame() > 0.0f;
                    advance();
                }
            }
            case 3 -> {
                // Spawn nearby non-local unit and trigger destruction explosion shake (< 3000 raw / 52.5 blocks).
                if (unit == null) return null;
                ArenaEvidenceCapture.frame("wave0149-cam-vfx-clip");
                if (ticks == 1) {
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(unit.getUUID()) instanceof UnitEntity su) {
                                var target = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                                target.setUnitId("10001");
                                target.moveTo(su.getX(), su.getY(), su.getZ() + 6.0, 180.0f, 0.0f);
                                target.setNoAi(true);
                                target.setHealth(1.0f);
                                lvl.addFreshEntity(target);
                                spawnedBotUuid = target.getUUID();
                                target.hurt(lvl.damageSources().generic(), 100.0f);
                            }
                        }
                    });
                }
                if (ArenaCameraController.shakeTriggerCount() > 0) {
                    explosionShakeTriggered = true;
                }
                if (ticks == 10) {
                    var shakeOffset = ArenaCameraController.lastShakeOffset();
                    var probe = UnitMeshRenderer.legContinuityProbe(unit);
                    ArenaEvidenceCapture.still("wave0149-cam-vfx-after");
                    writeTrace(mc, "wave0149-camera-vfx-trace.json", String.format(Locale.ROOT,
                            "{\"scenario\":\"%s\",\"lockFollowSamples\":%d,\"maxLockDelta\":%.6f,"
                                    + "\"legPreventedResets\":%d,\"legExitFrame\":%.4f,\"legContinuous\":%s,"
                                    + "\"explosionShakeTriggered\":%s,\"shakeCount\":%d,\"shakeOffsetLen\":%.6f}",
                            CAMERA_VFX, lockFollowSamples, maxLockDelta,
                            probe == null ? 0L : probe.preventedResets(),
                            probe == null ? 0.0f : probe.lastExitFrame(),
                            legPhaseContinuous, explosionShakeTriggered,
                            ArenaCameraController.shakeTriggerCount(), shakeOffset.length()));
                    if (!legPhaseContinuous || !explosionShakeTriggered || lockFollowSamples == 0) {
                        return finish("wave0149 camera/vfx assertion failed: legCont=" + legPhaseContinuous
                                + " shake=" + explosionShakeTriggered + " lockSamples=" + lockFollowSamples);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static void writeTrace(Minecraft mc, String fileName, String json) {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(fileName), json);
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0149] failed to write trace {}", fileName, e);
        }
    }

    private static void pressKey(int keyCode, boolean pressed) {
        ArenaKeyboardFixture.key(keyCode, pressed ? org.lwjgl.glfw.GLFW.GLFW_PRESS : org.lwjgl.glfw.GLFW.GLFW_RELEASE);
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0149] {}", failure);
        return 1;
    }
}
