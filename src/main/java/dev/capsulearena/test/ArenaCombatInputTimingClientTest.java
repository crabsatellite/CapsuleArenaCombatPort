package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceMapWeaponTiming;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalTestControlPayload;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compares visible local attack admission with delivery of the server update. */
public final class ArenaCombatInputTimingClientTest {
    public static final String SCENARIO = "runtime_input_local_combat_timing";
    public static final String TARGET_LOST = "runtime_input_local_combat_target_lost";
    public static final String MAP_CAMERA = "runtime_input_local_combat_map_camera";
    public static final String MAP_BEGIN_CAMERA = "runtime_input_local_map_begin_camera";
    public static final String RANGED_SPECIAL_CAMERA = "runtime_input_local_ranged_special_camera";
    public static final String SCOPE_CAMERA = "runtime_input_local_scope_camera";
    public static final String SCOPE_EXIT = "runtime_input_local_scope_exit";
    public static final String SCOPE_DENIED = "runtime_input_local_scope_denied";
    private static int stage, ticks, generation;
    private static volatile boolean serverWaiting, fenceExpired;
    private static CountDownLatch releaseServer;
    private static boolean predictedAttack, initialCameraInputEnabled;
    private static long pressedAt;
    private static boolean mapWeapon, rangedSpecial, scope, scopeExit, scopeDenied, preparedScope;
    private static boolean mapBegin;
    private static int scopeSequenceBefore;
    private static float initialScopeFov;
    private static int mapAttackFrame, rangedAttackUpdate, disableSequenceBefore;
    private static CameraPacketGate cameraGate;
    private static int cameraHeldTicks;
    private static Vec3 beforeMeleePosition;
    private static float beforeMeleeYaw, previewYaw;
    private static volatile int previewTarget;
    private static boolean targetLost;
    private static volatile boolean removedFixtureTarget;
    private static long previewEpoch;
    private static float previewFrame;

    private ArenaCombatInputTimingClientTest() {}

    public static boolean handles(String scenario) {
        return SCENARIO.equals(scenario) || TARGET_LOST.equals(scenario) || MAP_CAMERA.equals(scenario)
                || MAP_BEGIN_CAMERA.equals(scenario)
                || RANGED_SPECIAL_CAMERA.equals(scenario) || SCOPE_CAMERA.equals(scenario)
                || SCOPE_EXIT.equals(scenario) || SCOPE_DENIED.equals(scenario);
    }

    public static void resetForBatch(String scenario) {
        clearInput();
        stage = ticks = generation = 0;
        serverWaiting = fenceExpired = false;
        releaseServer = new CountDownLatch(1);
        predictedAttack = false;
        initialCameraInputEnabled = false;
        pressedAt = 0;
        mapBegin = MAP_BEGIN_CAMERA.equals(scenario);
        mapWeapon = mapBegin || MAP_CAMERA.equals(scenario) || Boolean.getBoolean("capsulearena.tests.localCombatMapTiming");
        rangedSpecial = RANGED_SPECIAL_CAMERA.equals(scenario);
        scopeExit = SCOPE_EXIT.equals(scenario);
        scopeDenied = SCOPE_DENIED.equals(scenario);
        scope = SCOPE_CAMERA.equals(scenario) || scopeExit || scopeDenied;
        preparedScope = false;
        mapAttackFrame = -1;
        cameraHeldTicks = 0;
        previewTarget = -1;
        targetLost = TARGET_LOST.equals(scenario);
        removedFixtureTarget = false;
        previewEpoch = -1;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null) return null;
        if (++ticks > 160) return fail("timed out in stage " + stage);
        if (fenceExpired) return fail("the bounded server gate expired before it could be released");
        UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
        switch (stage) {
            case 0 -> {
                if (ticks < 20) return null;
                if (scope) {
                    var request = new BareMetalTestControlPayload("10005");
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                } else {
                    var request = rangedSpecial
                            ? new BareMetalCombatFixturePayload(System.getProperty("capsulearena.tests.rangedSpecialUnit", "10002"),
                                    "special_ranged")
                            : mapWeapon ? new BareMetalCombatFixturePayload("10005", "special_map_weapon")
                                        : new BareMetalCombatFixturePayload("10001", "normal_melee_side");
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                }
                advance();
            }
            case 1 -> {
                if (owner == null || !owner.hasAppliedUnitDefinition() || ticks < 20) return null;
                mc.player.setYRot(0);
                owner.setYRot(0);
                ArenaKeyboardFixture.tapSlot(inputSlot());
                advance();
            }
            case 2 -> {
                if (owner == null || owner.getWeaponSlot() != inputSlot() || ticks < 14) return null;
                if (scopeExit) {
                    if (!preparedScope) {
                        ArenaKeyboardFixture.tapScope();
                        preparedScope = true;
                        return null;
                    }
                    if (owner.getSyncedAttackFsmState() != AttackState.SNIPING || !owner.isSourceCameraScoped()
                            || ArenaSniperKeyInput.localScope(owner) != null) return null;
                    initialScopeFov = ArenaCameraController.fov(1.0f);
                    if (initialScopeFov > SourceOrbitCamera.SNIPER_FOV + 0.02f) return null;
                } else if (owner.getSyncedAttackFsmState() != AttackState.IDLE) {
                    return fail("fixture was not idle");
                }
                scopeSequenceBefore = owner.getSourceCameraScopeSequence();
                initialCameraInputEnabled = owner.isSourceCameraInputEnabled();
                if (rangedSpecial) {
                    if (!initialCameraInputEnabled || owner.getSourceSp() < 30000) return null;
                    var timing = owner.getAttackFSM().getWeaponSlot(inputSlot()).getSourceRangedPreparationTiming("sp_ranged_combo", 1);
                    if (timing == null) return fail("ranged special has no authored preparation clock");
                    rangedAttackUpdate = timing.messages().stream().filter(message -> message.value() == 1)
                            .mapToInt(message -> message.sourceUpdate()).findFirst().orElse(-1);
                    if (rangedAttackUpdate < 1) return fail("ranged special has no authored attack point");
                    disableSequenceBefore = owner.getSourceCameraDisableSequence();
                    cameraGate = installCameraGate(mc, owner, false);
                    if (cameraGate == null) return fail("could not hook the isolated client's camera packet");
                    ArenaRuntimeTests.pressPrimaryAttack(10);
                } else if (mapWeapon) {
                    var slot = owner.getAttackFSM().getWeaponSlot(3);
                    var timing = SourceMapWeaponTiming.find(owner.getUnitId(), slot);
                    if (timing == null) return fail("map weapon has no source attack-point data");
                    mapAttackFrame = timing.attackPointFrames().getFirst();
                    cameraGate = installCameraGate(mc, owner, !mapBegin);
                    if (cameraGate == null) return fail("could not hook the isolated client's camera packet");
                    ArenaRuntimeTests.pressPrimaryAttack(10);
                } else {
                    holdServer(server, owner.getId());
                }
                advance();
            }
            case 3 -> {
                if (rangedSpecial) return observeLocalRangedSpecial(owner);
                if (mapBegin) return observeLocalMapBegin(owner);
                if (mapWeapon) return waitForMapAttackPoint(owner);
                if (!serverWaiting || owner == null) return null;
                pressedAt = System.nanoTime();
                if (scope) {
                    mc.options.keyUse.setDown(true);
                    ArenaKeyboardFixture.tapScope();
                    advance();
                    return null;
                }
                beforeMeleePosition = owner.position();
                beforeMeleeYaw = owner.getYRot();
                ArenaRuntimeTests.pressPrimaryAttack(10);
                advance();
            }
            case 4 -> {
                if (rangedSpecial) return observeServerRangedSpecial(owner);
                if (mapBegin) {
                    cameraGate.replay();
                    advance();
                    return null;
                }
                if (mapWeapon) return observeLocalMapPlayback(owner);
                if (scope) return observeScopeBeforeConfirmation(owner);
                if (!serverWaiting || owner == null) return fail("server resumed before local observation");
                AttackState current = owner.getSyncedAttackFsmState();
                if (ticks < 6) return null;
                if (current != AttackState.IDLE || owner.getMeleeTargetId() >= 0
                        || beforeMeleePosition.distanceTo(owner.position()) > 0.1
                        || Math.abs(Mth.wrapDegrees(owner.getYRot() - beforeMeleeYaw)) > 1)
                    return fail("presentation changed authoritative state or vehicle motion before acknowledgement");
                var preview = owner.getLocalMeleeStart();
                var heading = UnitMeshRenderer.lastRenderedHeading(owner);
                var animation = UnitMeshRenderer.lastRenderedAnimation(owner.getId());
                var camera = mc.gameRenderer.getMainCamera();
                predictedAttack = preview != null && heading != null && animation != null
                        && animation.getPath().endsWith("/" + preview.animation() + ".ani")
                        && Math.abs(Mth.wrapDegrees(heading.drawn() - beforeMeleeYaw)) > 15
                        && Math.abs(Mth.wrapDegrees(camera.getYRot() - beforeMeleeYaw)) > 10;
                if (predictedAttack) {
                    previewTarget = preview.target().getId();
                    previewYaw = heading.drawn();
                    var playback = UnitMeshRenderer.lastPlaybackAdvance(owner);
                    if (playback == null) return fail("missing live start animation clock");
                    previewEpoch = playback.epoch();
                    previewFrame = playback.currentFrame();
                }
                ArenaEvidenceCapture.still("local-combat-before-server");
                CapsuleArena.LOGGER.info("[Arena combat input timing] before server: clientTicks={} elapsedMs={} state={} target={} previewTarget={} drawnYaw={} cameraYaw={} animation={} cameraInputInitial={} cameraInput={}",
                        ticks, (System.nanoTime() - pressedAt) / 1_000_000, current, owner.getMeleeTargetId(),
                        previewTarget, heading == null ? null : heading.drawn(), camera.getYRot(), animation,
                        initialCameraInputEnabled, owner.isSourceCameraInputEnabled());
                releaseServer.countDown();
                advance();
            }
            case 5 -> {
                if (mapBegin) return observeMapBeginRecovery(owner);
                if (mapWeapon) return observeServerMapCamera(owner);
                if (scope) return scopeDenied ? observeScopeDenied(owner) : observeScopeAfterConfirmation(owner);
                if (targetLost) return observeLostTarget(owner);
                if (owner == null || serverWaiting || owner.getMeleeTargetId() < 0
                        || owner.getSyncedAttackFsmState() == AttackState.IDLE) return null;
                var draw = UnitMeshRenderer.lastActionDraw(owner);
                if (draw == null || draw.state() != AttackState.LOCK_ON && draw.state() != AttackState.MELEE_TRACKING)
                    return null;
                var playback = UnitMeshRenderer.lastPlaybackAdvance(owner);
                float correction = Math.abs(Mth.wrapDegrees(owner.getYRot() - previewYaw));
                ArenaEvidenceCapture.still("local-combat-after-server");
                CapsuleArena.LOGGER.info("[Arena combat input timing] after server: elapsedMs={} state={} target={} cameraInput={} yawCorrection={} drawPhase={} previewEpoch={} authoritativeDrawEpoch={} previewFrame={} authoritativeDrawFrame={}",
                        (System.nanoTime() - pressedAt) / 1_000_000, owner.getSyncedAttackFsmState(),
                        owner.getMeleeTargetId(), owner.isSourceCameraInputEnabled(), correction,
                        draw.state(), previewEpoch, playback == null ? null : playback.epoch(), previewFrame,
                        playback == null ? null : playback.currentFrame());
                clearInput();
                if (!predictedAttack) return fail("local melee animation or turn waited for server delivery");
                if (owner.getMeleeTargetId() != previewTarget || correction > 15)
                    return fail("the accepted melee target or heading did not preserve its preview");
                if (draw.state() == AttackState.LOCK_ON && (playback == null
                        || playback.epoch() != previewEpoch || playback.currentFrame() < previewFrame))
                    return fail("the matching melee acknowledgement restarted or rewound its animation");
                var target = mc.level.getEntity(previewTarget);
                if (target == null || owner.position().subtract(beforeMeleePosition)
                        .dot(target.position().subtract(beforeMeleePosition)) < -0.01)
                    return fail("the first confirmed tracking step travelled away from the target");
                return 0;
            }
            case 6 -> { return 0; }
            default -> throw new IllegalStateException("unknown local combat timing phase");
        }
        return null;
    }

    private static int inputSlot() {
        return scope ? 2 : mapWeapon || rangedSpecial ? 3 : 0;
    }

    private static Integer observeScopeBeforeConfirmation(UnitEntity owner) {
        if (owner == null || !serverWaiting) return fail("server resumed before the scope sample");
        if (ticks < 6) return null;
        if (owner.getSyncedAttackFsmState() != (scopeExit ? AttackState.SNIPING : AttackState.IDLE)
                || owner.isSourceCameraScoped() != scopeExit
                || owner.getSourceCameraScopeSequence() != scopeSequenceBefore)
            return fail("scope authority arrived while the server was paused");
        float rate = sampleMouseYawRate();
        float fov = ArenaCameraController.fov(1.0f);
        predictedAttack = scopeExit
                ? !ArenaSniperKeyInput.cameraScoped(owner) && Math.abs(rate) <= 0.0001f && fov > initialScopeFov
                : ArenaSniperKeyInput.cameraScoped(owner) && Math.abs(rate) > 0.0001f
                    && fov < SourceOrbitCamera.DEFAULT_FOV;
        ArenaEvidenceCapture.still(scopeEvidence() + "-before-confirmation");
        CapsuleArena.LOGGER.info("[Arena combat input timing] scope before server: clientTicks={} elapsedMs={} state={} cameraScale={} scoped={} localScope={} mouseYawRate={} fov={}",
                ticks, (System.nanoTime() - pressedAt) / 1_000_000, owner.getSyncedAttackFsmState(),
                owner.getSourceCameraInputScale(), owner.isSourceCameraScoped(), ArenaSniperKeyInput.cameraScoped(owner), rate, fov);
        releaseServer.countDown();
        advance();
        return null;
    }

    private static Integer observeScopeAfterConfirmation(UnitEntity owner) {
        boolean scoped = !scopeExit;
        if (owner == null || serverWaiting
                || owner.getSyncedAttackFsmState() != (scoped ? AttackState.SNIPING : AttackState.IDLE)
                || owner.isSourceCameraScoped() != scoped || owner.getSourceCameraScopeSequence() == scopeSequenceBefore)
            return null;
        float rate = sampleMouseYawRate();
        boolean forecastCleared = ArenaSniperKeyInput.localScope(owner) == null;
        float scale = owner.getSourceCameraInputScale();
        ArenaEvidenceCapture.still(scopeEvidence() + "-after-confirmation");
        CapsuleArena.LOGGER.info("[Arena combat input timing] scope after server: elapsedMs={} state={} cameraScale={} scoped={} mouseYawRate={}",
                (System.nanoTime() - pressedAt) / 1_000_000, owner.getSyncedAttackFsmState(),
                owner.getSourceCameraInputScale(), owner.isSourceCameraScoped(), rate);
        clearInput();
        if ((Math.abs(rate) > 0.0001f) != scoped || !forecastCleared || scale != (scoped ? 18.0f : 1.0f))
            return fail("confirmed scope did not take ownership of the held-lock mouse exemption");
        return predictedAttack ? 0 : fail("local scope mouse input waited for server delivery");
    }

    private static String scopeEvidence() {
        return scopeExit ? "scope-exit" : scopeDenied ? "scope-denied" : "scope-camera";
    }

    private static Integer observeScopeDenied(UnitEntity owner) {
        if (owner == null || serverWaiting || owner.getWeaponSlot() != 0 || ticks < 6) return null;
        float rate = sampleMouseYawRate();
        if (!predictedAttack || owner.isSourceCameraScoped() || ArenaSniperKeyInput.cameraScoped(owner)
                || ArenaSniperKeyInput.localScope(owner) != null || Math.abs(rate) > 0.0001f
                || owner.getSyncedAttackFsmState() != AttackState.IDLE
                || owner.getSourceCameraScopeSequence() != scopeSequenceBefore)
            return fail("refused scope left a provisional camera state or committed a scope action");
        ArenaEvidenceCapture.still("scope-denied-after-confirmation");
        CapsuleArena.LOGGER.info("[Arena combat input timing] scope denied: slot={} state={} scoped={} localScope={} mouseYawRate={}",
                owner.getWeaponSlot(), owner.getSyncedAttackFsmState(), owner.isSourceCameraScoped(),
                ArenaSniperKeyInput.cameraScoped(owner), rate);
        clearInput();
        return 0;
    }

    private static void holdServer(MinecraftServer server, int actorId) {
        CountDownLatch gate = releaseServer;
        server.execute(() -> {
            serverWaiting = true;
            try {
                fenceExpired = !gate.await(1500, TimeUnit.MILLISECONDS);
                if (!fenceExpired && scopeDenied && server.overworld().getEntity(actorId) instanceof UnitEntity unit
                        && unit.getTestFixtureGeneration() == generation
                        && unit.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer player) {
                    // A valid scope press was sent under slot 2. Change the server
                    // selection before it processes that edge, as a queued swap can.
                    unit.setWeaponSlot(0);
                    player.getInventory().selected = 0;
                    player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
                }
                if (!fenceExpired && targetLost && previewTarget >= 0
                        && server.overworld().getEntity(previewTarget) instanceof net.minecraft.world.entity.animal.Cow cow
                        && cow.getTags().contains("arena_bare_metal_fixture")) {
                    cow.discard();
                    removedFixtureTarget = true;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fenceExpired = true;
            } finally {
                serverWaiting = false;
            }
        });
    }

    private static Integer observeLostTarget(UnitEntity owner) {
        if (owner == null || serverWaiting || owner.getSyncedAttackFsmState() == AttackState.IDLE) return null;
        if (!predictedAttack || !removedFixtureTarget || owner.getSyncedAttackFsmState() != AttackState.MELEE_ATTACK
                || owner.getMeleeTargetId() != -1 || owner.getLocalMeleeStart() != null)
            return fail("authoritative no-target melee did not replace the tracking preview");
        if (Math.abs(Mth.wrapDegrees(owner.getYRot() - beforeMeleeYaw)) > 1)
            return fail("a rejected preview changed the authoritative vehicle heading");
        ArenaEvidenceCapture.still("local-combat-after-target-lost");
        CapsuleArena.LOGGER.info("[Arena combat input timing] target lost: previewTarget={} serverTarget={} state={} vehicleYaw={}",
                previewTarget, owner.getMeleeTargetId(), owner.getSyncedAttackFsmState(), owner.getYRot());
        clearInput();
        return 0;
    }

    private static Integer observeLocalRangedSpecial(UnitEntity owner) {
        if (owner == null || !cameraGate.held || owner.getSourceCameraDisableSequence() == disableSequenceBefore)
            return null;
        var clock = UnitMeshRenderer.rangedPreparationClock(owner);
        if (clock == null || clock.drawSourceUpdates() < rangedAttackUpdate) return null;
        if (!owner.isSourceCameraInputEnabled()) return fail("authoritative camera disable escaped the delay fixture");
        boolean localEnabled = owner.isPilotCameraInputEnabled();
        float rate = sampleMouseYawRate();
        if (localEnabled != (Math.abs(rate) > 0.0001f)) return fail("mouse disagreed with the local camera gate");
        predictedAttack = !localEnabled;
        ArenaEvidenceCapture.still("ranged-special-before-disable-packet");
        CapsuleArena.LOGGER.info("[Arena combat input timing] ranged special before camera packet: update={} attackPointUpdate={} state={} localEnabled={} yawRate={}",
                clock.drawSourceUpdates(), rangedAttackUpdate, owner.getSyncedAttackFsmState(), localEnabled, rate);
        cameraGate.replay();
        advance();
        return null;
    }

    private static Integer observeServerRangedSpecial(UnitEntity owner) {
        if (owner == null || cameraGate.held || owner.isSourceCameraInputEnabled()) return null;
        if (Math.abs(sampleMouseYawRate()) > 0.0001f) return fail("confirmed camera disable accepted mouse motion");
        ArenaEvidenceCapture.still("ranged-special-after-disable-packet");
        clearInput();
        return predictedAttack ? 0 : fail("ranged special camera waited for the server camera-disable packet");
    }

    private static Integer observeLocalMapBegin(UnitEntity owner) {
        if (owner == null || !cameraGate.held
                || owner.getSyncedAttackFsmState() != AttackState.SPECIAL_MAP_WEAPON_COMBO) return null;
        if (owner.getSourceMapAttackPointCount() != 0) return fail("the fixture missed the map startup window");
        if (!owner.isSourceCameraInputEnabled()) return fail("authoritative camera disable escaped the delay fixture");
        boolean enabled = owner.isPilotCameraInputEnabled();
        float rate = sampleMouseYawRate();
        if (enabled != (Math.abs(rate) > 0.0001f)) return fail("mouse disagreed with the local map camera gate");
        predictedAttack = !enabled;
        ArenaEvidenceCapture.still("map-begin-before-disable-packet");
        CapsuleArena.LOGGER.info("[Arena combat input timing] map startup before camera packet: state={} firstAttackFrame={} localEnabled={} yawRate={}",
                owner.getSyncedAttackFsmState(), mapAttackFrame, enabled, rate);
        advance();
        return null;
    }

    private static Integer observeMapBeginRecovery(UnitEntity owner) {
        if (owner == null || owner.getSourceMapAttackPointCount() == 0
                || !owner.isSourceCameraInputEnabled()) return null;
        if (Math.abs(sampleMouseYawRate()) < 0.0001f) return fail("map first attack point did not resume mouse input");
        if (!predictedAttack) return fail("map startup camera waited for the server camera-disable packet");
        ArenaEvidenceCapture.still("map-begin-after-first-attack-point");
        advance();
        return null;
    }

    private static Integer waitForMapAttackPoint(UnitEntity owner) {
        if (owner == null || !cameraGate.held || owner.getSourceMapAttackPointCount() == 0)
            return null;
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        if (draw == null || draw.state() != AttackState.SPECIAL_MAP_WEAPON_COMBO
                || draw.frame() < mapAttackFrame) return null;
        advance();
        return null;
    }

    private static Integer observeLocalMapPlayback(UnitEntity owner) {
        if (owner == null || !cameraGate.held) return null;
        if (++cameraHeldTicks < 5) return null;
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        if (draw == null || draw.state() != AttackState.SPECIAL_MAP_WEAPON_COMBO
                || draw.frame() < mapAttackFrame) return null;
        if (owner.isSourceCameraInputEnabled()) return fail("the authority reached the client before local map camera observation");
        predictedAttack = owner.isPilotCameraInputEnabled();
        float mouseRate = sampleMouseYawRate();
        if (predictedAttack != (Math.abs(mouseRate) > 0.0001f))
            return fail("the actual mouse consumer did not use the local camera gate");
        ArenaEvidenceCapture.still("map-camera-before-enable-packet");
        CapsuleArena.LOGGER.info("[Arena combat input timing] local map animation frame={} firstAttackFrame={} serverAttackPoints={} localCameraInput={} cameraPacketHeldTicks={} mouseYawRate={}",
                draw.frame(), mapAttackFrame, owner.getSourceMapAttackPointCount(), predictedAttack, cameraHeldTicks, mouseRate);
        pressedAt = System.nanoTime();
        cameraGate.replay();
        advance();
        return null;
    }

    private static float sampleMouseYawRate() {
        ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
        try {
            var input = (SourceMouseTestAccess)(Object)Minecraft.getInstance().mouseHandler;
            input.capsulearena$injectMouseMotion(60, 0, 1.0 / 60.0);
            return ArenaMouseInputController.rates().yawRate();
        } finally {
            ArenaMouseInputController.endDeterministicTest();
        }
    }

    private static Integer observeServerMapCamera(UnitEntity owner) {
        if (owner == null || owner.getSourceMapAttackPointCount() == 0
                || !owner.isSourceCameraInputEnabled()) return null;
        ArenaEvidenceCapture.still("map-camera-after-enable-packet");
        CapsuleArena.LOGGER.info("[Arena combat input timing] server map attack point count={} cameraInput=true elapsedMs={}",
                owner.getSourceMapAttackPointCount(), (System.nanoTime() - pressedAt) / 1_000_000);
        clearInput();
        return predictedAttack ? 0 : fail("map camera waited for server delivery after the locally rendered attack point");
    }

    private static void advance() {
        stage++;
        ticks = 0;
    }

    private static Integer fail(String reason) {
        clearInput();
        CapsuleArena.LOGGER.error("[Arena combat input timing] {}", reason);
        return 1;
    }

    private static void clearInput() {
        if (releaseServer != null) releaseServer.countDown();
        if (scope) {
            Minecraft.getInstance().options.keyUse.setDown(false);
            ArenaKeyboardFixture.scope(false);
        }
        if (cameraGate != null) {
            cameraGate.replay();
            cameraGate = null;
        }
        ArenaRuntimeTests.releasePrimaryAttack();
    }

    private static CameraPacketGate installCameraGate(Minecraft mc, UnitEntity owner, boolean holdEnabled) {
        if (mc.getSingleplayerServer() == null || mc.getConnection() == null) return null;
        try {
            var field = UnitEntity.class.getDeclaredField("CAMERA_INPUT_ENABLED");
            field.setAccessible(true);
            int cameraDataId = ((EntityDataAccessor<?>)field.get(null)).id();
            var connection = mc.getConnection().getConnection();
            Channel channel = connection.channel();
            var ctx = channel.pipeline().context(connection);
            if (ctx == null) return null;
            var gate = new CameraPacketGate(channel, owner.getId(), cameraDataId, holdEnabled);
            channel.pipeline().addBefore(ctx.name(), "arena_test_camera_data_delay", gate);
            return gate;
        } catch (ReflectiveOperationException error) {
            CapsuleArena.LOGGER.error("[Arena combat input timing] camera packet gate unavailable", error);
            return null;
        }
    }

    /** Delays only the chosen view-input field. The session and renderer keep running. */
    private static final class CameraPacketGate extends ChannelInboundHandlerAdapter {
        private final Channel channel;
        private final int entityId, fieldId;
        private final boolean holdEnabled;
        private boolean sawDisabled;
        private final List<ClientboundSetEntityDataPacket> delayed = new ArrayList<>();
        private volatile boolean held;

        CameraPacketGate(Channel channel, int entityId, int fieldId, boolean holdEnabled) {
            this.channel = channel;
            this.entityId = entityId;
            this.fieldId = fieldId;
            this.holdEnabled = holdEnabled;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) {
            if (!(message instanceof ClientboundSetEntityDataPacket packet) || packet.id() != entityId) {
                context.fireChannelRead(message);
                return;
            }
            var all = packet.packedItems();
            var selected = all.stream().filter(item -> item.id() == fieldId
                    && Boolean.valueOf(holdEnabled).equals(item.value())).toList();
            if ((!holdEnabled || sawDisabled) && !selected.isEmpty()) {
                var remaining = all.stream().filter(item -> item.id() != fieldId).toList();
                delayed.add(new ClientboundSetEntityDataPacket(entityId, selected));
                held = true;
                if (!remaining.isEmpty()) context.fireChannelRead(new ClientboundSetEntityDataPacket(entityId, remaining));
                return;
            }
            for (SynchedEntityData.DataValue<?> item : all)
                if (item.id() == fieldId && Boolean.FALSE.equals(item.value())) sawDisabled = true;
            context.fireChannelRead(message);
        }

        void replay() {
            channel.eventLoop().execute(() -> {
                var context = channel.pipeline().context(this);
                if (context == null) return;
                delayed.forEach(context::fireChannelRead);
                delayed.clear();
                held = false;
                channel.pipeline().remove(this);
            });
        }
    }
}
