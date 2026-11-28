package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Drives real attack admission against two candidates ranked differently by feet and camera. */
public final class ArenaMeleeAcquisitionClientTest {
    public static final String SCENARIO = "runtime_input_melee_acquisition";
    private static int stage, ticks, generation, result;
    private static volatile Fixture fixture;
    private static volatile boolean restored;
    private static String lossCase;
    private static Vec3 positionBeforeLoss;

    private record Fixture(ServerLevel world, int nearby, int distant, Map<BlockPos, BlockState> wall) {}
    private ArenaMeleeAcquisitionClientTest() {}

    public static void resetForBatch() {
        stage = ticks = generation = result = 0;
        fixture = null;
        restored = false;
        lossCase = System.getProperty("capsulearena.tests.meleeLossCase", "");
        positionBeforeLoss = null;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > 160) {
            restore();
            CapsuleArena.LOGGER.error("[Arena melee acquisition] timed out at stage {}", stage);
            return 1;
        }
        UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
        switch (stage) {
            case 0 -> {
                var request = new BareMetalTestControlPayload("10001");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance(1);
            }
            case 1 -> {
                if (owner == null || !owner.hasAppliedUnitDefinition() || ticks < 16) return null;
                mc.player.setYRot(0);
                mc.player.yRotO = 0;
                mc.player.setXRot(0);
                mc.player.xRotO = 0;
                owner.setYRot(0);
                owner.yRotO = 0;
                ArenaKeyboardFixture.tapSlot(0);
                advance(2);
            }
            case 2 -> {
                if (owner == null || owner.getWeaponSlot() != 0 || ticks < 25) return null;
                if (owner.getLockedTargetId() >= 0) return fail("a fixture lock already existed");
                var camera = mc.gameRenderer.getMainCamera();
                double cameraHeight = camera.getPosition().y;
                int ownerId = owner.getId();
                server.execute(() -> arrange(server, ownerId, cameraHeight));
                advance(3);
            }
            case 3 -> {
                Fixture targets = fixture;
                if (owner == null || targets == null || ticks < 20
                        || !(mc.level.getEntity(targets.nearby()) instanceof UnitEntity close)
                        || !(mc.level.getEntity(targets.distant()) instanceof UnitEntity far)) return null;
                var camera = mc.gameRenderer.getMainCamera();
                var cameraForward = new Vec3(camera.getLookVector()).normalize();
                double closeView = score(close, camera.getPosition(), cameraForward);
                double farView = score(far, camera.getPosition(), cameraForward);
                double closeFeet = score(close, owner.position(), owner.getViewVector(1));
                double farFeet = score(far, owner.position(), owner.getViewVector(1));
                CapsuleArena.LOGGER.info("[Arena melee acquisition] near={},far={}, camera={}/{}, feet={}/{}",
                        targets.nearby(), targets.distant(), closeView, farView, closeFeet, farFeet);
                if (!(closeView > farView && (farFeet > closeFeet || !lossCase.isEmpty())))
                    return fail("fixture unexpectedly favors the distant target in the camera");
                ArenaRuntimeTests.pressPrimaryAttack(2);
                advance(4);
            }
            case 4 -> {
                if (owner == null) return null;
                if (owner.getMeleeTargetId() < 0) {
                    if (ticks >= 5 && owner.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) {
                        ArenaEvidenceCapture.still("initial-melee-acquisition");
                        return fail("plain melee started without acquiring either target");
                    }
                    return null;
                }
                ArenaEvidenceCapture.still("initial-melee-acquisition");
                int selected = owner.getMeleeTargetId();
                boolean near = selected == fixture.nearby();
                CapsuleArena.LOGGER.info("[Arena melee acquisition] selected={} expectedNear={} first attack phase={}",
                        selected, fixture.nearby(), owner.getSyncedAttackFsmState());
                if (!near) return fail("initial melee acquisition selected the distant candidate");
                if (lossCase.isEmpty()) {
                    restore();
                    advance(6);
                    return null;
                }
                positionBeforeLoss = owner.position();
                Fixture targets = fixture;
                server.execute(() -> {
                    var close = targets.world().getEntity(targets.nearby());
                    if (close != null) close.discard();
                    if (lossCase.equals("empty")) {
                        var far = targets.world().getEntity(targets.distant());
                        if (far != null) far.discard();
                    }
                });
                advance(5);
            }
            case 5 -> {
                if (owner == null || mc.level.getEntity(fixture.nearby()) != null) return null;
                int target = owner.getMeleeTargetId();
                double travel = owner.position().subtract(positionBeforeLoss).horizontalDistance();
                var state = owner.getSyncedAttackFsmState();
                if (target == fixture.distant()) return fail("the lunge switched to the distant target after loss");
                if (state == AttackState.MELEE_ATTACK && travel < .1)
                    return fail("the lunge ended without forward movement after target loss");
                if (state != AttackState.MELEE_TRACKING || target != fixture.nearby() || travel < .1)
                    return null;
                CapsuleArena.LOGGER.info("[Arena melee acquisition] lost={} retained={} state={} travel={} case={}",
                        fixture.nearby(), target, state, travel, lossCase);
                ArenaEvidenceCapture.still("melee-continued-after-loss");
                restore();
                advance(6);
            }
            case 6 -> {
                if (!restored) return null;
                return result;
            }
            default -> throw new IllegalStateException("unknown melee acquisition fixture stage");
        }
        return null;
    }

    private static double score(UnitEntity target, Vec3 origin, Vec3 direction) {
        return target.position().subtract(origin).normalize().dot(direction);
    }

    private static void arrange(MinecraftServer server, int ownerId, double cameraHeight) {
        var world = server.overworld();
        if (!(world.getEntity(ownerId) instanceof UnitEntity owner)) return;
        Vec3 origin = owner.position();
        var near = spawn(world, lossCase.isEmpty() ? new Vec3(origin.x + 2, cameraHeight, origin.z + 6)
                : new Vec3(origin.x, cameraHeight, origin.z + 14));
        var far = spawn(world, origin.add(4.5, 0, 22));
        Map<BlockPos, BlockState> wall = new LinkedHashMap<>();
        for (int y = 0; lossCase.isEmpty() && y < 7; y++) {
            BlockPos pos = BlockPos.containing(origin.x + 1, origin.y + y, origin.z + 3);
            wall.put(pos, world.getBlockState(pos));
            world.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        fixture = new Fixture(world, near.getId(), far.getId(), wall);
    }

    private static UnitEntity spawn(ServerLevel level, Vec3 position) {
        UnitEntity unit = ModEntities.UNIT_ENTITY.get().create(level);
        if (unit == null) throw new IllegalStateException("failed to create acquisition fixture");
        unit.setUnitId("10001");
        unit.setNoGravity(true);
        unit.addTag(ArenaTestFixtures.TAG);
        unit.setPos(position);
        if (!level.addFreshEntity(unit)) throw new IllegalStateException("failed to spawn acquisition fixture");
        return unit;
    }

    private static void restore() {
        Fixture state = fixture;
        fixture = null;
        if (state == null) {
            restored = true;
            return;
        }
        state.world().getServer().execute(() -> {
            state.wall().forEach(state.world()::setBlockAndUpdate);
            restored = state.wall().entrySet().stream()
                    .allMatch(e -> state.world().getBlockState(e.getKey()) == e.getValue());
        });
    }

    private static Integer fail(String message) {
        CapsuleArena.LOGGER.error("[Arena melee acquisition] {}", message);
        result = 1;
        restore();
        advance(6);
        return null;
    }

    private static void advance(int next) {
        stage = next;
        ticks = 0;
    }
}
