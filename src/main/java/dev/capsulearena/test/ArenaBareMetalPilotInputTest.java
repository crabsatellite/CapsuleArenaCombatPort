package dev.capsulearena.test;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

/** Same loaded world, two actual networked mounts, unchanged held W/fire, then
 * a raw scope press before the new owner's first Post callback. No OS input. */
public final class ArenaBareMetalPilotInputTest {
    public static final String SCENARIO = "runtime_input_pilot_handoff";
    private static int stage, ticks, firstId = -1, secondId = -1, generation, failures;
    private static boolean scopeDispatched, firstDelivery, secondDelivery;
    // Client ticks observing the renderer's retained animation, not frame counts
    // or a framebuffer/pixel gate.
    private static int firstRendererObservedTicks, secondRendererObservedTicks;
    private static long firstEpoch;
    private static CompletableFuture<ServerSample> serverFence;
    private static CompletableFuture<Void> mountFence;
    private static final ArrayList<ServerSample> samples = new ArrayList<>();
    private ArenaBareMetalPilotInputTest() {}

    public static void resetForBatch() {
        stage = ticks = failures = firstRendererObservedTicks = secondRendererObservedTicks = generation = 0;
        firstId = secondId = -1; firstEpoch = 0;
        scopeDispatched = firstDelivery = secondDelivery = false;
        serverFence = null; mountFence = null; samples.clear(); release();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 140) {
            var owner = current();
            return fail("timeout stage=" + stage + " requestedGeneration=" + generation
                    + " owner=" + (owner == null ? "none" : owner.getId() + "/" + owner.getUnitId()
                    + " generation=" + owner.getTestFixtureGeneration() + " slot=" + owner.getWeaponSlot()
                    + " definitionApplied=" + owner.hasAppliedUnitDefinition())
                    + " firstId=" + firstId + " secondId=" + secondId
                    + " packetPair=" + new Gson().toJson(ClientSetup.lastPilotInputSnapshot())
                    + " lastServerSample=" + (samples.isEmpty() ? "none" : samples.get(samples.size() - 1)));
        }
        try {
            var owner = current();
            if (owner != null && UnitMeshRenderer.lastRenderedAnimation(owner.getId()) != null) {
                if (owner.getId() == firstId) firstRendererObservedTicks++;
                if (owner.getId() == secondId) secondRendererObservedTicks++;
            }
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload("10005", "pilot_input_pair");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (owner == null || owner.getTestFixtureGeneration() != generation
                            || !owner.hasAppliedUnitDefinition() || owner.getWeaponSlot() != 2 || ticks < 8) return null;
                    for (var entity : mc.level.entitiesForRendering()) if (entity instanceof UnitEntity other
                            && other != owner && other.getTestFixtureGeneration() == generation) secondId = other.getId();
                    if (secondId < 0) return null;
                    firstId = owner.getId();
                    mc.options.keyUp.setDown(true); mc.options.keyAttack.setDown(true); next(2);
                }
                case 2 -> {
                    var sample = pollServer(firstId); if (sample == null) return null;
                    firstDelivery |= sample.deliveries() > 0;
                    if (ticks < 8 || sample.direction() != 1 || !sample.held() || sample.sounds() < 1 || !firstDelivery) return null;
                    var probe = ClientSetup.lastPilotInputSnapshot();
                    if (probe == null || probe.entityId() != firstId) return fail("missing initial owner packet pair");
                    firstEpoch = probe.epoch(); transfer(secondId); next(3);
                }
                case 3 -> {
                    if (!transferComplete() || owner == null || owner.getId() != secondId) return null;
                    var probe = ClientSetup.lastPilotInputSnapshot();
                    if (probe == null || probe.entityId() != secondId) return null;
                    if (!probe.directHandoff() || probe.epoch() <= firstEpoch || probe.direction() != 1
                            || !probe.primaryHeld() || !probe.primaryPressed() || probe.weaponSlot() != 2)
                        return fail("direct handoff lost identical held commands: " + new Gson().toJson(probe));
                    var sample = pollServer(secondId); if (sample == null) return null;
                    secondDelivery |= sample.deliveries() > 0;
                    if (ticks < 8 || sample.direction() != 1 || !sample.held() || sample.sounds() < 1 || !secondDelivery) return null;
                    release(); next(4);
                }
                case 4 -> {
                    var sample = pollServer(secondId); if (sample == null || sample.direction() != 0
                            || sample.held() || sample.state() != AttackState.IDLE || ticks < 6) return null;
                    transfer(firstId); next(5);
                }
                case 5 -> {
                    if (!transferComplete() || owner == null || owner.getId() != firstId) return null;
                    if (!scopeDispatched) {
                        // runClientTick executes before ClientSetup synchronizes
                        // its new owner in this same Post. Retain this fresh edge.
                        ArenaKeyboardFixture.tapScope(); scopeDispatched = true;
                    }
                    var sample = pollServer(firstId); if (sample == null || sample.state() != AttackState.SNIPING) return null;
                    var probe = ClientSetup.lastPilotInputSnapshot();
                    if (probe == null || probe.entityId() != firstId || !probe.directHandoff()
                            || probe.direction() != 0 || probe.primaryHeld() || probe.primaryPressed())
                        return fail("neutral remount snapshot or fresh scope edge was lost");
                    if (firstRendererObservedTicks < 3 || secondRendererObservedTicks < 3)
                        return fail("both live mounts must have retained renderer animation observations");
                    return finish();
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static ServerSample pollServer(int id) {
        if (serverFence == null) {
            var mc = Minecraft.getInstance(); var playerId = mc.player.getUUID();
            serverFence = new CompletableFuture<>(); var result = serverFence;
            mc.getSingleplayerServer().execute(() -> {
                try {
                    var player = mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                    if (player == null || !(player.serverLevel().getEntity(id) instanceof UnitEntity owner))
                        throw new IllegalStateException("missing owned server fixture " + id);
                    int deliveries = owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                            owner.getBoundingBox().inflate(100), p -> p.getOwner() == owner).size();
                    result.complete(new ServerSample(id, owner.tickCount, owner.getMovementInputSnapshot().dashDirection,
                            owner.isOriginalPrimaryAttackInputHeld(), owner.getAttackFSM().getCurrentState(),
                            owner.getWeaponSoundSequence(), deliveries));
                } catch (Throwable error) { result.completeExceptionally(error); }
            });
            return null;
        }
        if (!serverFence.isDone()) return null;
        var sample = serverFence.join(); serverFence = null;
        if (sample.entityId() != id) return null;
        samples.add(sample); return sample;
    }

    private static void transfer(int id) {
        serverFence = null;
        var mc = Minecraft.getInstance(); var playerId = mc.player.getUUID();
        mountFence = new CompletableFuture<>(); var result = mountFence;
        mc.getSingleplayerServer().execute(() -> {
            try {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                if (player == null || !(player.serverLevel().getEntity(id) instanceof UnitEntity owner)
                        || owner.getTestFixtureGeneration() != generation || !player.startRiding(owner, true))
                    throw new IllegalStateException("cannot transfer to owned fixture " + id);
                result.complete(null);
            } catch (Throwable error) { result.completeExceptionally(error); }
        });
    }
    private static boolean transferComplete() {
        if (mountFence == null || !mountFence.isDone()) return false;
        mountFence.join(); return true;
    }
    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static void release() {
        var mc = Minecraft.getInstance();
        if (mc.options == null) return;
        mc.options.keyUp.setDown(false); mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false); ClientSetup.SNIPER_SCOPE_KEY.setDown(false);
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static Integer fail(String message) {
        failures++; CapsuleArena.LOGGER.error("[Arena pilot input] {}", message); return finish();
    }
    private static Integer finish() {
        release();
        CapsuleArena.LOGGER.info("[Arena pilot input evidence] {}", new Gson().toJson(samples));
        if (failures == 0) CapsuleArena.LOGGER.info("[Arena pilot input] PASS directHandoffs=2 heldForwardFire=true neutralResent=true freshScopeEdge=true serverDeliveries=true firstRendererObservedTicks={} secondRendererObservedTicks={}", firstRendererObservedTicks, secondRendererObservedTicks);
        return failures;
    }
    private record ServerSample(int entityId, int tick, int direction, boolean held,
                                AttackState state, int sounds, int deliveries) {}
}
