package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceMapWeaponTiming;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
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
import net.neoforged.neoforge.network.PacketDistributor;

/** Compares visible local attack admission with delivery of the server update. */
public final class ArenaCombatInputTimingClientTest {
    public static final String SCENARIO = "runtime_input_local_combat_timing";
    private static int stage, ticks, generation;
    private static volatile boolean serverWaiting, fenceExpired;
    private static CountDownLatch releaseServer;
    private static boolean predictedAttack, initialCameraInputEnabled;
    private static long pressedAt;
    private static boolean mapWeapon;
    private static int mapAttackFrame;
    private static CameraPacketGate cameraGate;
    private static int cameraHeldTicks;

    private ArenaCombatInputTimingClientTest() {}

    public static void resetForBatch() {
        clearInput();
        stage = ticks = generation = 0;
        serverWaiting = fenceExpired = false;
        releaseServer = new CountDownLatch(1);
        predictedAttack = false;
        initialCameraInputEnabled = false;
        pressedAt = 0;
        mapWeapon = Boolean.getBoolean("capsulearena.tests.localCombatMapTiming");
        mapAttackFrame = -1;
        cameraHeldTicks = 0;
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
                var request = mapWeapon
                        ? new BareMetalCombatFixturePayload("10005", "special_map_weapon")
                        : new BareMetalCombatFixturePayload("10001", "normal_melee_side");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance();
            }
            case 1 -> {
                if (owner == null || !owner.hasAppliedUnitDefinition() || ticks < 20) return null;
                mc.player.setYRot(0);
                owner.setYRot(0);
                ArenaKeyboardFixture.tapSlot(mapWeapon ? 3 : 0);
                advance();
            }
            case 2 -> {
                if (owner == null || owner.getWeaponSlot() != (mapWeapon ? 3 : 0) || ticks < 14) return null;
                if (owner.getSyncedAttackFsmState() != AttackState.IDLE) return fail("fixture was not idle");
                initialCameraInputEnabled = owner.isSourceCameraInputEnabled();
                if (mapWeapon) {
                    var slot = owner.getAttackFSM().getWeaponSlot(3);
                    var timing = SourceMapWeaponTiming.find(owner.getUnitId(), slot);
                    if (timing == null) return fail("map weapon has no source attack-point data");
                    mapAttackFrame = timing.attackPointFrames().getFirst();
                    cameraGate = installCameraGate(mc, owner);
                    if (cameraGate == null) return fail("could not hook the isolated client's camera packet");
                    ArenaRuntimeTests.pressPrimaryAttack(10);
                } else {
                    holdServer(server);
                }
                advance();
            }
            case 3 -> {
                if (mapWeapon) return waitForMapAttackPoint(owner);
                if (!serverWaiting || owner == null) return null;
                pressedAt = System.nanoTime();
                ArenaRuntimeTests.pressPrimaryAttack(10);
                advance();
            }
            case 4 -> {
                if (mapWeapon) return observeLocalMapPlayback(owner);
                if (!serverWaiting || owner == null) return fail("server resumed before local observation");
                AttackState current = owner.getSyncedAttackFsmState();
                if (current != AttackState.IDLE && owner.getMeleeTargetId() >= 0) predictedAttack = true;
                if (ticks < 6) return null;
                ArenaEvidenceCapture.still("local-combat-before-server");
                CapsuleArena.LOGGER.info("[Arena combat input timing] before server: clientTicks={} elapsedMs={} state={} target={} cameraInputInitial={} cameraInput={}",
                        ticks, (System.nanoTime() - pressedAt) / 1_000_000, current, owner.getMeleeTargetId(),
                        initialCameraInputEnabled, owner.isSourceCameraInputEnabled());
                releaseServer.countDown();
                advance();
            }
            case 5 -> {
                if (mapWeapon) return observeServerMapCamera(owner);
                if (owner == null || serverWaiting || owner.getMeleeTargetId() < 0
                        || owner.getSyncedAttackFsmState() == AttackState.IDLE) return null;
                ArenaEvidenceCapture.still("local-combat-after-server");
                CapsuleArena.LOGGER.info("[Arena combat input timing] after server: elapsedMs={} state={} target={} cameraInput={}",
                        (System.nanoTime() - pressedAt) / 1_000_000, owner.getSyncedAttackFsmState(),
                        owner.getMeleeTargetId(), owner.isSourceCameraInputEnabled());
                clearInput();
                return predictedAttack ? 0 : fail("local attack state and target waited for server delivery");
            }
            default -> throw new IllegalStateException("unknown local combat timing phase");
        }
        return null;
    }

    private static void holdServer(MinecraftServer server) {
        CountDownLatch gate = releaseServer;
        server.execute(() -> {
            serverWaiting = true;
            try {
                fenceExpired = !gate.await(1500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fenceExpired = true;
            } finally {
                serverWaiting = false;
            }
        });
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
        float mouseRate;
        ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
        try {
            var input = (SourceMouseTestAccess)(Object)Minecraft.getInstance().mouseHandler;
            input.capsulearena$injectMouseMotion(60, 0, 1.0 / 60.0);
            mouseRate = ArenaMouseInputController.rates().yawRate();
        } finally {
            ArenaMouseInputController.endDeterministicTest();
        }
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
        if (cameraGate != null) {
            cameraGate.replay();
            cameraGate = null;
        }
        ArenaRuntimeTests.releasePrimaryAttack();
    }

    private static CameraPacketGate installCameraGate(Minecraft mc, UnitEntity owner) {
        if (mc.getSingleplayerServer() == null || mc.getConnection() == null) return null;
        try {
            var field = UnitEntity.class.getDeclaredField("CAMERA_INPUT_ENABLED");
            field.setAccessible(true);
            int cameraDataId = ((EntityDataAccessor<?>)field.get(null)).id();
            var connection = mc.getConnection().getConnection();
            Channel channel = connection.channel();
            var ctx = channel.pipeline().context(connection);
            if (ctx == null) return null;
            var gate = new CameraPacketGate(channel, owner.getId(), cameraDataId);
            channel.pipeline().addBefore(ctx.name(), "arena_test_camera_data_delay", gate);
            return gate;
        } catch (ReflectiveOperationException error) {
            CapsuleArena.LOGGER.error("[Arena combat input timing] camera packet gate unavailable", error);
            return null;
        }
    }

    /** Delays only the test pilot's view-input enable field. The session and renderer keep running. */
    private static final class CameraPacketGate extends ChannelInboundHandlerAdapter {
        private final Channel channel;
        private final int entityId, fieldId;
        private boolean sawDisabled;
        private final List<ClientboundSetEntityDataPacket> delayed = new ArrayList<>();
        private volatile boolean held;

        CameraPacketGate(Channel channel, int entityId, int fieldId) {
            this.channel = channel;
            this.entityId = entityId;
            this.fieldId = fieldId;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) {
            if (!(message instanceof ClientboundSetEntityDataPacket packet) || packet.id() != entityId) {
                context.fireChannelRead(message);
                return;
            }
            var all = packet.packedItems();
            var enabled = all.stream().filter(item -> item.id() == fieldId && Boolean.TRUE.equals(item.value())).toList();
            if (sawDisabled && !enabled.isEmpty()) {
                var remaining = all.stream().filter(item -> item.id() != fieldId).toList();
                delayed.add(new ClientboundSetEntityDataPacket(entityId, enabled));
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
