package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.SourceMeleeTrackingRuntime;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Verifies the physical pick-block and held-use entry points of combat locking. */
public final class ArenaLockLifetimeClientTest {
    public static final String SCENARIO = "runtime_input_lock_lifetime";
    private static int stage, ticks, generation;
    private static volatile int targetId, replacementId;
    private static volatile boolean moved;

    private ArenaLockLifetimeClientTest() {}

    public static void resetForBatch() {
        stage = ticks = generation = 0;
        targetId = replacementId = -1;
        moved = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > 240) return fail("timed out in stage " + stage
                + ", vehicle=" + mc.player.getVehicle() + ", generation=" + generation);
        UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
        switch (stage) {
            case 0 -> {
                if (ticks < 20 || mc.player.getVehicle() != null) return null;
                var request = new BareMetalTestControlPayload("10001");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance(1);
            }
            case 1 -> {
                if (owner == null || !owner.hasAppliedUnitDefinition() || ticks < 18) return null;
                int ownerId = owner.getId();
                mc.player.setYRot(0);
                mc.player.yRotO = 0;
                mc.player.setXRot(0);
                mc.player.xRotO = 0;
                owner.setYRot(0);
                ArenaKeyboardFixture.tapSlot(0);
                server.execute(() -> spawn(server, ownerId));
                advance(2);
            }
            case 2 -> {
                if (owner == null || targetId < 0 || mc.level.getEntity(targetId) == null || ticks < 20) return null;
                if (owner.getLockedTargetId() >= 0) return fail("unexpected initial test lock");
                KeyMapping.click(mc.options.keyPickItem.getKey());
                advance(3);
            }
            case 3 -> {
                if (owner == null || ticks < 12) return null;
                ArenaEvidenceCapture.still("middle-input-lock-state");
                if (owner.getLockedTargetId() >= 0) return fail("middle click created a persistent lock");
                CapsuleArena.LOGGER.info("[Arena lock lifetime] middle click left the lock clear");
                mc.options.keyUse.setDown(true);
                advance(4);
            }
            case 4 -> {
                if (owner == null) return null;
                if (owner.getLockedTargetId() != targetId) return null;
                ArenaEvidenceCapture.still("held-lock-acquired");
                CapsuleArena.LOGGER.info("[Arena lock lifetime] acquired target {} on right press", targetId);
                int ownerId = owner.getId();
                server.execute(() -> moveBeyondSight(server, ownerId));
                advance(5);
            }
            case 5 -> {
                if (owner == null || !moved || ticks < 14) return null;
                ArenaEvidenceCapture.still("held-lock-outside-sight");
                if (owner.getLockedTargetId() != targetId) return fail("the held target was discarded on crossing Sight");
                CapsuleArena.LOGGER.info("[Arena lock lifetime] target {} retained beyond Sight", targetId);
                int ownerId = owner.getId();
                server.execute(() -> arrangeRearAndForwardTargets(server, ownerId));
                advance(6);
            }
            case 6 -> {
                if (owner == null || replacementId < 0 || ticks < 12
                        || mc.level.getEntity(replacementId) == null) return null;
                ArenaEvidenceCapture.still("held-lock-front-reselected");
                if (owner.getLockedTargetId() != replacementId) return fail("rear target did not yield to front target");
                CapsuleArena.LOGGER.info("[Arena lock lifetime] target {} behind unit replaced by {}",
                        targetId, replacementId);
                mc.options.keyUse.setDown(false);
                advance(7);
            }
            case 7 -> {
                if (owner == null || ticks < 10 || owner.getLockedTargetId() >= 0) return null;
                ArenaEvidenceCapture.still("lock-after-release");
                CapsuleArena.LOGGER.info("[Arena lock lifetime] releasing right click cleared the lock");
                return 0;
            }
            default -> throw new IllegalStateException("unknown lock fixture stage");
        }
        return null;
    }

    private static void spawn(MinecraftServer server, int ownerId) {
        var world = server.overworld();
        if (!(world.getEntity(ownerId) instanceof UnitEntity owner)) return;
        targetId = spawnTarget(world, owner.position().add(0, 0, 12));
    }

    private static int spawnTarget(net.minecraft.server.level.ServerLevel world, Vec3 position) {
        UnitEntity target = ModEntities.UNIT_ENTITY.get().create(world);
        if (target == null) throw new IllegalStateException("failed to create lock fixture");
        target.setUnitId("10001");
        target.setNoGravity(true);
        target.addTag(ArenaTestFixtures.TAG);
        target.setPos(position);
        if (!world.addFreshEntity(target)) throw new IllegalStateException("failed to spawn lock fixture");
        return target.getId();
    }

    private static void moveBeyondSight(MinecraftServer server, int ownerId) {
        var world = server.overworld();
        if (!(world.getEntity(ownerId) instanceof UnitEntity owner)
                || !(world.getEntity(targetId) instanceof UnitEntity target)) return;
        var definition = owner.getUnitDefinition();
        double sight = SourceMeleeTrackingRuntime.acquisitionRangeBlocks(definition.getSourceSightRaw(), 0);
        Vec3 destination = owner.position().add(0, 0, sight + 8.0);
        target.setPos(destination);
        target.setDeltaMovement(Vec3.ZERO);
        CapsuleArena.LOGGER.info("[Arena lock lifetime] moved target {} beyond sight {} to {}",
                targetId, sight, destination);
        moved = true;
    }

    private static void arrangeRearAndForwardTargets(MinecraftServer server, int ownerId) {
        var world = server.overworld();
        if (!(world.getEntity(ownerId) instanceof UnitEntity owner)
                || !(world.getEntity(targetId) instanceof UnitEntity target)) return;
        Vec3 frontOffset = Vec3.directionFromRotation(0, owner.getYRot()).scale(12);
        replacementId = spawnTarget(world, owner.position().add(frontOffset));
        target.setPos(owner.position().subtract(frontOffset));
        target.setDeltaMovement(Vec3.ZERO);
    }

    private static void advance(int next) {
        stage = next;
        ticks = 0;
    }

    private static int fail(String reason) {
        Minecraft.getInstance().options.keyUse.setDown(false);
        CapsuleArena.LOGGER.error("[Arena lock lifetime] {}", reason);
        return 1;
    }
}
