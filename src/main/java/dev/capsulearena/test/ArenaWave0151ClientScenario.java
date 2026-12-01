package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.input.SourcePilotKeyTransitions;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Bare-metal client scenario covering stairs, dive VFX, air dismount, moving-shot, melee collision/combo, and charge/double-jump. */
public final class ArenaWave0151ClientScenario {
    public static final String SCENARIO = "runtime_input_wave0151_combat_movement_feel";

    private static final ResourceLocation SPACE_SOURCE_ID =
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "wave0151_space_test");
    private static boolean active;
    private static int phase, ticks, generation;
    private static boolean upHeld, rightHeld, diveHeld, attackHeld, jumpHeld, useHeld;
    private static boolean spaceTerrainRegistered;
    private static final Map<BlockPos, BlockState> savedBlocks = new LinkedHashMap<>();
    private static ServerLevel stairLevel;
    private static UUID dismountedUnitUuid;
    private static UUID targetDummyUuid;

    private static double stairStartY, stairMaxY;
    private static boolean stairClimbed;
    private static boolean diveVfxActive;
    private static double dismountStartY, dismountEndY;
    private static boolean airDismountLanded;
    private static double movingShotStartZ, movingShotMaxDist;
    private static boolean movingShotUnlocked;
    private static double minMeleeCenterDist = 999.0;
    private static double maxMeleeOvershootZ = -999.0;
    private static int singleClickMaxCombo = -1;
    private static boolean melee1ClickSent;
    private static int melee1StartTick = -1;
    private static boolean comboStage2Observed;
    private static int comboStage2ObservedTick = -1;
    private static boolean melee2Click1Sent;
    private static int melee2StartTick = -1;
    private static int comboClickPhaseTick = -1;
    private static boolean subTickDoubleJumpObserved;
    private static boolean doubleJumpInjected;
    private static int doubleJumpInjectTick = -1;
    private static float doubleJumpGaugeBefore, doubleJumpGaugeAfter;
    private static boolean chargeStageBuilt;
    private static int chargeReleaseTick = -1;
    private static boolean chargeStageBuiltAndFired;
    private static boolean chargeSecondClickSent;
    private static double arenaX, arenaY, arenaZ;

    private ArenaWave0151ClientScenario() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        phase = 0;
        ticks = 0;
        generation = 0;
        stairStartY = stairMaxY = 0.0;
        stairClimbed = false;
        diveVfxActive = false;
        dismountStartY = dismountEndY = 0.0;
        airDismountLanded = false;
        movingShotStartZ = movingShotMaxDist = 0.0;
        movingShotUnlocked = false;
        minMeleeCenterDist = 999.0;
        maxMeleeOvershootZ = -999.0;
        singleClickMaxCombo = -1;
        melee1ClickSent = false;
        melee1StartTick = -1;
        comboStage2Observed = false;
        comboStage2ObservedTick = -1;
        melee2Click1Sent = false;
        melee2StartTick = -1;
        comboClickPhaseTick = -1;
        subTickDoubleJumpObserved = false;
        doubleJumpInjected = false;
        doubleJumpInjectTick = -1;
        doubleJumpGaugeBefore = doubleJumpGaugeAfter = 0.0f;
        chargeStageBuilt = false;
        chargeReleaseTick = -1;
        chargeStageBuiltAndFired = false;
        chargeSecondClickSent = false;
    }

    public static void cleanup() {
        active = false;
        if (spaceTerrainRegistered) {
            SourceTerrainFlags.unregisterSource(SPACE_SOURCE_ID);
            spaceTerrainRegistered = false;
        }
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            if (upHeld) { ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE); upHeld = false; }
            if (rightHeld) { ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(), GLFW.GLFW_RELEASE); rightHeld = false; }
            if (diveHeld) { ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_RELEASE); diveHeld = false; }
            if (jumpHeld) { ArenaKeyboardFixture.key(mc.options.keyJump.getKey().getValue(), GLFW.GLFW_RELEASE); jumpHeld = false; }
            if (useHeld) { mc.options.keyUse.setDown(false); useHeld = false; }
            if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null) {
            var levelRef = stairLevel;
            var snapshot = new LinkedHashMap<>(savedBlocks);
            var du = dismountedUnitUuid;
            var tu = targetDummyUuid;
            savedBlocks.clear();
            stairLevel = null;
            dismountedUnitUuid = null;
            targetDummyUuid = null;
            server.execute(() -> {
                if (levelRef != null) {
                    for (var e : snapshot.entrySet()) levelRef.setBlock(e.getKey(), e.getValue(), 2);
                }
                for (var lvl : server.getAllLevels()) {
                    if (du != null) { var e = lvl.getEntity(du); if (e != null) e.discard(); }
                    if (tu != null) { var e = lvl.getEntity(tu); if (e != null) e.discard(); }
                }
            });
        } else {
            savedBlocks.clear();
            stairLevel = null;
            dismountedUnitUuid = null;
            targetDummyUuid = null;
        }
        ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        if (!active) return null;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 260) {
            return finish("timed out in wave0151 phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;

        return switch (phase) {
            case 0 -> {
                String unitId = UnitRegistry.getUnit("90003") != null ? "90003" : "10001";
                var fixture = new BareMetalCombatFixturePayload(unitId, "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
                yield null;
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition()
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 14) {
                    yield null;
                }
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                stairStartY = arenaY;
                stairMaxY = arenaY;
                var uuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                            buildStaircase(lvl, BlockPos.containing(arenaX, arenaY, arenaZ));
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                        }
                    }
                });
                advance();
                yield null;
            }
            case 2 -> {
                // Phase A: Stair climb
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 2) {
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_PRESS);
                    upHeld = true;
                }
                stairMaxY = Math.max(stairMaxY, unit.getY());
                if (ticks == 14) {
                    ArenaEvidenceCapture.still("wave0151-234-stair-climb");
                }
                if (ticks >= 24 && stairMaxY >= stairStartY + 2.5) {
                    stairClimbed = true;
                }
                if (ticks == 28 || (ticks >= 24 && stairClimbed)) {
                    if (upHeld) {
                        ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE);
                        upHeld = false;
                    }
                    restoreStaircase(server);
                    SourceTerrainFlags.registerSource(SPACE_SOURCE_ID, (lvl, pos) -> SourceTerrainFlags.FLIGHT);
                    spaceTerrainRegistered = true;
                    teleportUnit(unit, server, arenaX, arenaY + 14.0, arenaZ);
                    advance();
                }
                yield null;
            }
            case 3 -> {
                // Phase B1: V Dive particle VFX (flight/space terrain triggers dive on protocol unit)
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 4) {
                    ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
                    diveHeld = true;
                }
                if (ticks >= 5 && ticks <= 14 && MechVfx.hasActiveDiveEffect(unit.getId())) {
                    diveVfxActive = true;
                }
                if (ticks == 10) {
                    ArenaEvidenceCapture.still("wave0151-233-dive-vfx");
                }
                if (ticks == 14) {
                    if (diveHeld) {
                        ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                        diveHeld = false;
                    }
                    if (spaceTerrainRegistered) {
                        SourceTerrainFlags.unregisterSource(SPACE_SOURCE_ID);
                        spaceTerrainRegistered = false;
                    }
                    teleportUnit(unit, server, arenaX, arenaY + 10.0, arenaZ);
                    dismountStartY = arenaY + 10.0;
                    advance();
                }
                yield null;
            }
            case 4 -> {
                // Phase B2: Mid-air dismount falls smoothly onto floor
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 2 && unit != null) {
                    dismountedUnitUuid = unit.getUUID();
                    mc.player.stopRiding();
                    mc.player.setPos(arenaX, arenaY + 2.0, arenaZ - 6.0);
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(10.0f);
                    var playerUuid = mc.player.getUUID();
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (lvl.getEntity(dismountedUnitUuid) instanceof UnitEntity su) {
                                su.ejectPassengers();
                                su.teleportTo(arenaX, arenaY + 10.0, arenaZ);
                                su.setDeltaMovement(Vec3.ZERO);
                            }
                            var sp = server.getPlayerList().getPlayer(playerUuid);
                            if (sp != null && sp.level() == lvl) {
                                sp.teleportTo(lvl, arenaX, arenaY, arenaZ - 6.0, 0.0f, 10.0f);
                            }
                        }
                    });
                }
                if (ticks >= 20 && ticks <= 42 && !airDismountLanded) {
                    var du = dismountedUnitUuid;
                    server.execute(() -> {
                        for (var lvl : server.getAllLevels()) {
                            if (du != null && lvl.getEntity(du) instanceof UnitEntity su) {
                                dismountEndY = su.getY();
                                if (su.onGround() && dismountStartY - dismountEndY >= 7.5) {
                                    airDismountLanded = true;
                                }
                            }
                        }
                    });
                }
                if (ticks == 44) {
                    ArenaEvidenceCapture.still("wave0151-232-air-dismount-landed");
                    var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                    generation = fixture.generation();
                    PacketDistributor.sendToServer(fixture);
                    advance();
                }
                yield null;
            }
            case 5 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !"10001".equals(unit.getUnitId())
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 12) {
                    yield null;
                }
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                ArenaKeyboardFixture.tapSlot(1);
                var suUuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(suUuid) instanceof UnitEntity su) {
                            var dummy = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            dummy.setUnitId("10001");
                            dummy.moveTo(arenaX, arenaY, arenaZ + 4.5, 180.0f, 0.0f);
                            dummy.setNoAi(true);
                            lvl.addFreshEntity(dummy);
                            targetDummyUuid = dummy.getUUID();
                        }
                    }
                });
                advance();
                yield null;
            }
            case 6 -> {
                // Phase C1: Moving shot (W+D walk while firing slot 1)
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 2) {
                    movingShotStartZ = unit.getZ();
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_PRESS);
                    ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(), GLFW.GLFW_PRESS);
                    upHeld = true;
                    rightHeld = true;
                    ArenaRuntimeTests.pressPrimaryAttack(6);
                    attackHeld = true;
                }
                if (unit.getSyncedAttackFsmState() == AttackState.RANGE_ATTACK
                        && unit.effectiveSourceAttackB38() == 1) {
                    movingShotUnlocked = true;
                }
                double d = Math.hypot(unit.getX() - arenaX, unit.getZ() - movingShotStartZ);
                movingShotMaxDist = Math.max(movingShotMaxDist, d);
                if (ticks == 6) {
                    ArenaEvidenceCapture.still("wave0151-235-moving-shot");
                }
                if (ticks == 14) {
                    if (upHeld) { ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE); upHeld = false; }
                    if (rightHeld) { ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(), GLFW.GLFW_RELEASE); rightHeld = false; }
                    if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
                    ArenaKeyboardFixture.tapSlot(0);
                    teleportUnit(unit, server, arenaX, arenaY, arenaZ);
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(4.0f);
                    advance();
                }
                yield null;
            }
            case 7 -> {
                // Phase C2: Melee body collision (single click stays on stay1 & does not pass through)
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 1 && unit.getWeaponSlot() != 0) {
                    ArenaKeyboardFixture.tapSlot(0);
                }
                if (!useHeld) {
                    mc.options.keyUse.setDown(true);
                    useHeld = true;
                }
                if (!melee1ClickSent && ticks >= 2 && unit.getWeaponSlot() == 0
                        && unit.getSyncedAttackFsmState() == AttackState.IDLE) {
                    melee1ClickSent = true;
                    melee1StartTick = ticks;
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    attackHeld = true;
                }
                if (melee1ClickSent && attackHeld && ticks >= melee1StartTick + 2) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (melee1ClickSent && ticks >= melee1StartTick) {
                    EntityPos dist = measureDummyDist(unit);
                    if (dist != null) {
                        minMeleeCenterDist = Math.min(minMeleeCenterDist, dist.dist);
                        maxMeleeOvershootZ = Math.max(maxMeleeOvershootZ, dist.attackerZ - dist.targetZ);
                    }
                    if (unit.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) {
                        singleClickMaxCombo = Math.max(singleClickMaxCombo, unit.getCombatComboIndex());
                    }
                }
                if (melee1ClickSent && ticks == melee1StartTick + 6) {
                    ArenaEvidenceCapture.still("wave0151-236-melee-collision");
                }
                if (melee1ClickSent && ticks >= melee1StartTick + 16
                        && unit.getSyncedAttackFsmState() == AttackState.IDLE) {
                    if (useHeld) {
                        mc.options.keyUse.setDown(false);
                        useHeld = false;
                    }
                    teleportUnit(unit, server, arenaX, arenaY, arenaZ);
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(4.0f);
                    advance();
                }
                yield null;
            }
            case 8 -> {
                // Phase C3: Melee slot second-stage combo on second click
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (!useHeld) {
                    mc.options.keyUse.setDown(true);
                    useHeld = true;
                }
                if (!melee2Click1Sent && ticks >= 2 && unit.getWeaponSlot() == 0
                        && unit.getSyncedAttackFsmState() == AttackState.IDLE) {
                    melee2Click1Sent = true;
                    melee2StartTick = ticks;
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    attackHeld = true;
                }
                if (melee2Click1Sent && !chargeSecondClickSent && attackHeld && ticks >= melee2StartTick + 2) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (melee2Click1Sent && !chargeSecondClickSent && !attackHeld && ticks >= melee2StartTick + 4
                        && unit.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                        && unit.isSyncedMeleeSheathOpen()) {
                    chargeSecondClickSent = true;
                    comboClickPhaseTick = ticks;
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    attackHeld = true;
                }
                if (chargeSecondClickSent && attackHeld && ticks >= comboClickPhaseTick + 2) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (unit.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                        && (unit.getCombatComboIndex() >= 1 || "stay2".equals(unit.getCombatPlaybackToken()))) {
                    if (!comboStage2Observed) {
                        comboStage2Observed = true;
                        comboStage2ObservedTick = ticks;
                    }
                }
                if (comboStage2ObservedTick >= 0 && ticks == comboStage2ObservedTick + 1) {
                    ArenaEvidenceCapture.still("wave0151-238-melee-combo-stage2");
                }
                if (ticks >= 48 || (comboStage2ObservedTick >= 0 && ticks >= comboStage2ObservedTick + 5)) {
                    if (attackHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        attackHeld = false;
                    }
                    if (useHeld) {
                        mc.options.keyUse.setDown(false);
                        useHeld = false;
                    }
                    var fixture = new BareMetalCombatFixturePayload("10121", "visual_melee_no_target");
                    generation = fixture.generation();
                    PacketDistributor.sendToServer(fixture);
                    advance();
                }
                yield null;
            }
            case 9 -> {
                // Wait for charge fixture unit 10121
                if (unit == null || !unit.hasAppliedUnitDefinition() || !"10121".equals(unit.getUnitId())
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 12) {
                    yield null;
                }
                ArenaKeyboardFixture.tapSlot(2);
                mc.player.setYRot(0.0f);
                mc.player.setXRot(6.0f);
                advance();
                yield null;
            }
            case 10 -> {
                // Phase D1: Sub-tick Space double-jump once air JUMP state starts
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                int jumpKey = mc.options.keyJump.getKey().getValue();
                if (ticks == 2) {
                    ArenaKeyboardFixture.key(jumpKey, GLFW.GLFW_PRESS);
                    jumpHeld = true;
                }
                var jumpSnap = unit.getPredictedSourceJumpActionSnapshot();
                if (!doubleJumpInjected && ticks >= 5 && !unit.onGround()
                        && jumpSnap.available() && jumpSnap.effectiveState() == SourceJumpActionRuntime.JUMP) {
                    doubleJumpInjected = true;
                    doubleJumpInjectTick = ticks;
                    doubleJumpGaugeBefore = unit.getBoostGauge();
                    SourcePilotKeyTransitions.recordKey(mc, jumpKey, 0, GLFW.GLFW_RELEASE);
                    SourcePilotKeyTransitions.recordKey(mc, jumpKey, 0, GLFW.GLFW_PRESS);
                }
                if (doubleJumpInjected && ticks == doubleJumpInjectTick + 3) {
                    doubleJumpGaugeAfter = unit.getBoostGauge();
                    if (doubleJumpGaugeBefore - doubleJumpGaugeAfter >= 15.0f || unit.getDeltaMovement().y > 0.15) {
                        subTickDoubleJumpObserved = true;
                    }
                    if (jumpHeld) {
                        ArenaKeyboardFixture.key(jumpKey, GLFW.GLFW_RELEASE);
                        jumpHeld = false;
                    }
                }
                if (ticks >= 16 && (unit.onGround() || ticks >= 70)) {
                    advance();
                }
                yield null;
            }
            case 11 -> {
                // Phase D2: Charge stage reach & release
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0151-overview-clip");
                if (ticks == 1 && unit.getWeaponSlot() != 2) {
                    ArenaKeyboardFixture.tapSlot(2);
                }
                if (ticks >= 3 && !chargeStageBuilt && !attackHeld && unit.getWeaponSlot() == 2) {
                    ArenaRuntimeTests.pressPrimaryAttack(200);
                    attackHeld = true;
                }
                if (attackHeld && !chargeStageBuilt
                        && (unit.getClientPredictedChargeShot().stage() >= 1
                                || unit.getSourceChargeAttachedRecord() != 0)) {
                    chargeStageBuilt = true;
                    chargeReleaseTick = ticks;
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (chargeStageBuilt && ticks == chargeReleaseTick + 2) {
                    ArenaEvidenceCapture.still("wave0151-239-doublejump-charge");
                }
                if ((chargeStageBuilt && ticks >= chargeReleaseTick + 6) || ticks >= 80) {
                    if (attackHeld) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        attackHeld = false;
                    }
                    chargeStageBuiltAndFired = chargeStageBuilt
                            && (unit.getClientPredictedChargeShot().stage() == 0
                                    || unit.getSourceChargeAttachedRecord() == 0
                                    || unit.getSyncedAttackFsmState() == AttackState.RANGE_ATTACK);
                    writeTrace(mc, "wave0151-trace.json", String.format(Locale.ROOT,
                            "{\"scenario\":\"%s\",\"stairClimbed\":%s,\"stairMaxY\":%.4f,\"stairStartY\":%.4f,"
                                    + "\"diveVfxActive\":%s,\"airDismountLanded\":%s,\"dismountDrop\":%.4f,"
                                    + "\"movingShotUnlocked\":%s,\"movingShotMaxDist\":%.4f,"
                                    + "\"minMeleeCenterDist\":%.4f,\"maxMeleeOvershootZ\":%.4f,"
                                    + "\"singleClickMaxCombo\":%d,\"comboStage2Observed\":%s,"
                                    + "\"subTickDoubleJumpObserved\":%s,\"doubleJumpCost\":%.2f,"
                                    + "\"chargeStageBuilt\":%s,\"chargeStageBuiltAndFired\":%s}",
                            SCENARIO, stairClimbed, stairMaxY, stairStartY,
                            diveVfxActive, airDismountLanded, dismountStartY - dismountEndY,
                            movingShotUnlocked, movingShotMaxDist,
                            minMeleeCenterDist, maxMeleeOvershootZ,
                            singleClickMaxCombo, comboStage2Observed,
                            subTickDoubleJumpObserved, doubleJumpGaugeBefore - doubleJumpGaugeAfter,
                            chargeStageBuilt, chargeStageBuiltAndFired));
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0151] stair={} diveVfx={} dismount={} movingShot={}/{} meleeDist={} ov={} singleCombo={} stage2={} doubleJump={} chargeFired={}",
                            stairClimbed, diveVfxActive, airDismountLanded, movingShotUnlocked, movingShotMaxDist,
                            minMeleeCenterDist, maxMeleeOvershootZ, singleClickMaxCombo, comboStage2Observed,
                            subTickDoubleJumpObserved, chargeStageBuiltAndFired);
                    boolean ok = stairClimbed && diveVfxActive && airDismountLanded
                            && movingShotUnlocked && movingShotMaxDist > 0.8
                            && minMeleeCenterDist >= 1.2 && maxMeleeOvershootZ < 0.5
                            && singleClickMaxCombo <= 0 && comboStage2Observed
                            && subTickDoubleJumpObserved && chargeStageBuiltAndFired;
                    if (!ok) {
                        yield finish("wave0151 assertion failed: stair=" + stairClimbed
                                + " diveVfx=" + diveVfxActive
                                + " dismount=" + airDismountLanded
                                + " movingShot=" + movingShotUnlocked + "/" + movingShotMaxDist
                                + " meleeDist=" + minMeleeCenterDist + " ov=" + maxMeleeOvershootZ
                                + " singleCombo=" + singleClickMaxCombo + " stage2=" + comboStage2Observed
                                + " doubleJump=" + subTickDoubleJumpObserved
                                + " chargeFired=" + chargeStageBuiltAndFired);
                    }
                    yield finish(null);
                }
                yield null;
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        };
    }

    private record EntityPos(double dist, double attackerZ, double targetZ) {}

    private static EntityPos measureDummyDist(UnitEntity unit) {
        if (targetDummyUuid == null || unit.level() == null) return null;
        for (var e : unit.level().getEntitiesOfClass(UnitEntity.class, unit.getBoundingBox().inflate(32.0))) {
            if (targetDummyUuid.equals(e.getUUID())) {
                double dx = unit.getX() - e.getX();
                double dz = unit.getZ() - e.getZ();
                return new EntityPos(Math.hypot(dx, dz), unit.getZ(), e.getZ());
            }
        }
        return null;
    }

    private static void buildStaircase(ServerLevel level, BlockPos base) {
        stairLevel = level;
        savedBlocks.clear();
        for (int step = 0; step < 4; step++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int h = 0; h <= step; h++) {
                    BlockPos p = new BlockPos(base.getX() + dx, base.getY() + h, base.getZ() + 3 + step);
                    savedBlocks.putIfAbsent(p, level.getBlockState(p));
                    BlockState state = (h == step)
                            ? Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH)
                            : Blocks.STONE_BRICKS.defaultBlockState();
                    level.setBlock(p, state, 2);
                }
            }
        }
    }

    private static void restoreStaircase(MinecraftServer server) {
        var lvl = stairLevel;
        if (lvl == null || savedBlocks.isEmpty()) return;
        var snap = new LinkedHashMap<>(savedBlocks);
        savedBlocks.clear();
        server.execute(() -> {
            for (var e : snap.entrySet()) lvl.setBlock(e.getKey(), e.getValue(), 2);
        });
    }

    private static void teleportUnit(UnitEntity clientUnit, MinecraftServer server, double x, double y, double z) {
        if (clientUnit != null) {
            clientUnit.setPos(x, y, z);
            clientUnit.xo = clientUnit.xOld = x;
            clientUnit.yo = clientUnit.yOld = y;
            clientUnit.zo = clientUnit.zOld = z;
            clientUnit.setDeltaMovement(Vec3.ZERO);
        }
        if (clientUnit != null) {
            var uuid = clientUnit.getUUID();
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                        su.teleportTo(x, y, z);
                        su.setDeltaMovement(Vec3.ZERO);
                        su.hasImpulse = true;
                    }
                }
            });
        }
    }

    private static void writeTrace(Minecraft mc, String fileName, String json) {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(fileName), json);
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0151] failed to write trace {}", fileName, e);
        }
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0151] {}", failure);
        return 1;
    }
}
