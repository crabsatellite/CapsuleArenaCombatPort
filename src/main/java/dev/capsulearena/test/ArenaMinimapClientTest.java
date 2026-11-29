package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Captures the complete HUD while walking, piloting and walking again over the same test terrain. */
public final class ArenaMinimapClientTest {
    public static final String SCENARIO = "runtime_render_pilot_minimap";
    private static int stage, ticks, generation;
    private static volatile Fixture fixture;
    private static volatile boolean restored;

    private record Fixture(ServerLevel level, Map<BlockPos, BlockState> original) {}
    private ArenaMinimapClientTest() {}

    public static void resetForBatch() {
        stage = ticks = generation = 0;
        fixture = null;
        restored = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > 240) {
            restoreTerrain();
            ArenaKeyboardFixture.key(ClientSetup.DISMOUNT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
            CapsuleArena.LOGGER.error("[Arena minimap capture] timed out at stage {}", stage);
            return 1;
        }
        switch (stage) {
            case 0 -> {
                var origin = mc.player.blockPosition().offset(4, -1, 5);
                server.execute(() -> placeTerrain(server.overworld(), origin));
                advance(1);
            }
            case 1 -> {
                if (fixture == null || ticks < 85) return null;
                ArenaEvidenceCapture.still("on-foot-before");
                var request = new BareMetalTestControlPayload("10001");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance(2);
            }
            case 2 -> {
                if (!(mc.player.getVehicle() instanceof UnitEntity unit)
                        || unit.getTestFixtureGeneration() != generation || ticks < 45) return null;
                if (Boolean.getBoolean("capsulearena.tests.minimapExpectExternalTile")
                        && (ticks < 120 || !ArenaBattleHudRenderer.pilotMapDisplaysExternalTile())) return null;
                if (!ArenaBattleHudRenderer.hasPilotMapResources()) {
                    restoreTerrain();
                    CapsuleArena.LOGGER.error("[Arena minimap capture] the piloted HUD has no terrain resources");
                    return 1;
                }
                CapsuleArena.LOGGER.info("[Arena minimap capture] external terrain tile displayed={} tiles={}",
                        ArenaBattleHudRenderer.pilotMapDisplaysExternalTile(), ArenaBattleHudRenderer.pilotMapExternalTileCount());
                ArenaEvidenceCapture.still("piloting-minimaps");
                if (Boolean.getBoolean("capsulearena.tests.minimapReferenceScene")) {
                    advance(5);
                } else {
                    dismount();
                }
            }
            case 3 -> {
                if (mc.player.getVehicle() != null || ticks < 24) return null;
                ArenaKeyboardFixture.key(ClientSetup.DISMOUNT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                ArenaEvidenceCapture.still("on-foot-after");
                restoreTerrain();
                advance(4);
            }
            case 4 -> {
                if (!restored) return null;
                if (ArenaBattleHudRenderer.hasPilotMapResources()) {
                    CapsuleArena.LOGGER.error("[Arena minimap capture] terrain resources remained after dismount");
                    return 1;
                }
                CapsuleArena.LOGGER.info("[Arena minimap capture] walk, ride, walk and terrain restore complete, map resources released");
                return 0;
            }
            case 5 -> {
                if (!(mc.player.getVehicle() instanceof UnitEntity unit)) return null;
                if (ticks == 1) {
                    float yaw = unit.getYRot() + 90;
                    mc.player.setYRot(yaw);
                    unit.setYRot(yaw);
                    return null;
                }
                if (ticks < 8) return null;
                ArenaEvidenceCapture.still("piloting-map-turned");
                advance(6);
            }
            case 6 -> dismount();
            default -> throw new IllegalStateException("unknown minimap fixture stage");
        }
        return null;
    }

    private static void placeTerrain(ServerLevel level, BlockPos origin) {
        var original = new LinkedHashMap<BlockPos, BlockState>();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 17; x++) {
                int height = 1 + Math.max(0, 3 - Math.abs(8 - x) / 2);
                var top = x < 2 || x > 14 ? Blocks.CYAN_WOOL : Blocks.SMOOTH_STONE;
                for (int y = 0; y <= height; y++) {
                    var pos = origin.offset(x, y, z);
                    original.put(pos, level.getBlockState(pos));
                    level.setBlockAndUpdate(pos, (y == height ? top : Blocks.STONE_BRICKS).defaultBlockState());
                }
            }
        }
        if (Boolean.getBoolean("capsulearena.tests.minimapReferenceScene")) {
            placePool(level, origin.offset(-20, 0, 8), original);
        }
        fixture = new Fixture(level, original);
    }

    private static void placePool(ServerLevel level, BlockPos origin, Map<BlockPos, BlockState> original) {
        for (int z = 0; z < 9; z++) {
            for (int x = 0; x < 13; x++) {
                boolean wall = x == 0 || x == 12 || z == 0 || z == 8;
                int floor = x < 6 ? 3 : 0;
                for (int y = 0; y <= 4; y++) {
                    var pos = origin.offset(x, y, z);
                    original.putIfAbsent(pos, level.getBlockState(pos));
                    var block = wall || y <= floor ? Blocks.SMOOTH_SANDSTONE : Blocks.WATER;
                    level.setBlockAndUpdate(pos, block.defaultBlockState());
                }
            }
        }
    }

    private static void dismount() {
        ArenaKeyboardFixture.key(ClientSetup.DISMOUNT_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
        advance(3);
    }

    private static void restoreTerrain() {
        var placed = fixture;
        if (placed == null) return;
        fixture = null;
        placed.level().getServer().execute(() -> {
            placed.original().forEach(placed.level()::setBlockAndUpdate);
            restored = placed.original().entrySet().stream().allMatch(e -> placed.level().getBlockState(e.getKey()) == e.getValue());
        });
    }

    private static void advance(int next) {
        stage = next;
        ticks = 0;
    }
}
