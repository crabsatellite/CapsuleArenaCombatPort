package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Client runtime checks for underwater seabed stability and water/space V DiveControl. */
public final class ArenaWave0150ClientScenario {
    public static final String SCENARIO = "runtime_input_wave0150_water_space_dive";
    private static final ResourceLocation SPACE_SOURCE_ID =
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "wave0150_space_test");

    private static boolean active;
    private static int phase;
    private static int ticks;
    private static int generation;
    private static boolean diveHeld;
    private static boolean upHeld;
    private static boolean spaceTerrainRegistered;
    private static final Map<BlockPos, BlockState> savedBlocks = new LinkedHashMap<>();
    private static ServerLevel poolLevel;
    private static int poolCx, poolCy, poolCz;

    private static int seabedSamples;
    private static int seabedOnGroundFlips;
    private static int seabedAirborneStates;
    private static int seabedJumpAnimTwitches;
    private static boolean seabedPrevGround;
    private static int landedTicks;

    private static double passiveWaterStartY, passiveWaterEndY, passiveWaterDrop;
    private static double diveWaterStartY, diveWaterEndY, diveWaterDrop;
    private static boolean waterDiveVfxActive, waterDiveVfxClearedOnFloor;

    private static double passiveSpaceStartY, passiveSpaceEndY, passiveSpaceDrop;
    private static double spaceDiveStartY, spaceDiveEndY, spaceDiveDrop;
    private static boolean spaceDiveVfxActive, spaceDiveVfxClearedOnFloor;

    private ArenaWave0150ClientScenario() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        phase = 0;
        ticks = 0;
        generation = 0;
        seabedSamples = seabedOnGroundFlips = seabedAirborneStates = seabedJumpAnimTwitches = 0;
        seabedPrevGround = true;
        landedTicks = 0;
        passiveWaterStartY = passiveWaterEndY = passiveWaterDrop = 0.0;
        diveWaterStartY = diveWaterEndY = diveWaterDrop = 0.0;
        waterDiveVfxActive = waterDiveVfxClearedOnFloor = false;
        passiveSpaceStartY = passiveSpaceEndY = passiveSpaceDrop = 0.0;
        spaceDiveStartY = spaceDiveEndY = spaceDiveDrop = 0.0;
        spaceDiveVfxActive = spaceDiveVfxClearedOnFloor = false;
    }

    public static void cleanup() {
        active = false;
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            if (diveHeld) {
                ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                diveHeld = false;
            }
            if (upHeld) {
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE);
                upHeld = false;
            }
        }
        if (spaceTerrainRegistered) {
            SourceTerrainFlags.unregisterSource(SPACE_SOURCE_ID);
            spaceTerrainRegistered = false;
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null && poolLevel != null && !savedBlocks.isEmpty()) {
            var levelRef = poolLevel;
            var snapshot = new LinkedHashMap<>(savedBlocks);
            savedBlocks.clear();
            poolLevel = null;
            server.execute(() -> {
                for (var entry : snapshot.entrySet()) {
                    levelRef.setBlock(entry.getKey(), entry.getValue(), 2);
                }
            });
        } else {
            savedBlocks.clear();
            poolLevel = null;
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
        if (++ticks > 420) {
            return finish("timed out in wave0150 scenario phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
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
                var uuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                            buildWaterPool(lvl, su.blockPosition());
                            su.setYRot(0.0f);
                            su.teleportTo(poolCx + 0.5, poolCy + 1.0, poolCz + 0.5);
                            su.setDeltaMovement(0.0, 0.0, 0.0);
                        }
                    }
                });
                advance();
                yield null;
            }
            case 2 -> {
                if (unit == null) yield null;
                if (ticks < 16 || !unit.onGround() || !unit.getSourceEnvironment().inWater()) {
                    yield null;
                }
                if (ticks >= 16) {
                    seabedPrevGround = unit.onGround();
                    advance();
                }
                yield null;
            }
            case 3 -> {
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0150-water-space-clip");
                if (ticks == 1) {
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_PRESS);
                    upHeld = true;
                }
                if (ticks == 14 && upHeld) {
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE);
                    upHeld = false;
                }
                if (ticks > 2) {
                    seabedSamples++;
                    boolean g = unit.onGround();
                    if (g != seabedPrevGround) seabedOnGroundFlips++;
                    seabedPrevGround = g;
                    int ms = unit.getMovementState();
                    if (ms == UnitEntity.STATE_JUMP || ms == UnitEntity.STATE_AIRBORNE || ms == UnitEntity.STATE_LANDING) {
                        seabedAirborneStates++;
                        seabedJumpAnimTwitches++;
                    }
                }
                if (ticks == 28) {
                    ArenaEvidenceCapture.still("wave0150-water-seabed");
                    moveUnit(unit, server, unit.getUUID(), poolCx + 0.5, poolCy + 7.0, poolCz + 0.5);
                    advance();
                }
                yield null;
            }
            case 4 -> {
                if (unit == null) yield null;
                if (ticks == 2) passiveWaterStartY = unit.getY();
                if (ticks == 10) {
                    passiveWaterEndY = unit.getY();
                    passiveWaterDrop = Math.max(0.0, passiveWaterStartY - passiveWaterEndY);
                    moveUnit(unit, server, unit.getUUID(), poolCx + 0.5, poolCy + 7.0, poolCz + 0.5);
                    advance();
                }
                yield null;
            }
            case 5 -> {
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0150-water-space-clip");
                if (ticks == 2) {
                    diveWaterStartY = unit.getY();
                    ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
                    diveHeld = true;
                }
                if (ticks >= 4 && ticks <= 12 && !unit.onGround() && MechVfx.hasActiveDiveEffect(unit.getId())) {
                    waterDiveVfxActive = true;
                }
                if (ticks == 8) {
                    ArenaEvidenceCapture.still("wave0150-water-dive");
                }
                if (ticks == 10) {
                    diveWaterEndY = unit.getY();
                    diveWaterDrop = Math.max(0.0, diveWaterStartY - diveWaterEndY);
                }
                if (ticks >= 10 && unit.onGround()) landedTicks++;
                else landedTicks = 0;
                if ((ticks >= 12 && landedTicks >= 4) || ticks >= 60) {
                    waterDiveVfxClearedOnFloor = unit.onGround() && !MechVfx.hasActiveDiveEffect(unit.getId());
                    if (diveHeld) {
                        ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                        diveHeld = false;
                    }
                    SourceTerrainFlags.registerSource(SPACE_SOURCE_ID, (lvl, pos) -> SourceTerrainFlags.FLIGHT);
                    spaceTerrainRegistered = true;
                    moveUnit(unit, server, unit.getUUID(), poolCx + 12.5, poolCy + 16.0, poolCz + 0.5);
                    advance();
                }
                yield null;
            }
            case 6 -> {
                if (unit == null) yield null;
                if (ticks == 2) passiveSpaceStartY = unit.getY();
                if (ticks == 10) {
                    passiveSpaceEndY = unit.getY();
                    passiveSpaceDrop = Math.abs(passiveSpaceStartY - passiveSpaceEndY);
                    moveUnit(unit, server, unit.getUUID(), poolCx + 12.5, poolCy + 16.0, poolCz + 0.5);
                    advance();
                }
                yield null;
            }
            case 7 -> {
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0150-water-space-clip");
                if (ticks == 2) {
                    spaceDiveStartY = unit.getY();
                    ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
                    diveHeld = true;
                }
                if (ticks >= 4 && ticks <= 12 && !unit.onGround() && MechVfx.hasActiveDiveEffect(unit.getId())) {
                    spaceDiveVfxActive = true;
                }
                if (ticks == 8) {
                    ArenaEvidenceCapture.still("wave0150-space-dive");
                }
                if (ticks == 10) {
                    spaceDiveEndY = unit.getY();
                    spaceDiveDrop = Math.max(0.0, spaceDiveStartY - spaceDiveEndY);
                }
                if (ticks >= 10 && unit.onGround()) landedTicks++;
                else landedTicks = 0;
                if ((ticks >= 12 && landedTicks >= 4) || ticks >= 60) {
                    spaceDiveVfxClearedOnFloor = unit.onGround() && !MechVfx.hasActiveDiveEffect(unit.getId());
                    if (diveHeld) {
                        ArenaKeyboardFixture.key(ClientSetup.DIVE_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                        diveHeld = false;
                    }
                    writeTrace(mc, "wave0150-water-space-trace.json", String.format(Locale.ROOT,
                            "{\"scenario\":\"%s\",\"seabedSamples\":%d,\"seabedOnGroundFlips\":%d,"
                                    + "\"seabedAirborneStates\":%d,\"seabedJumpAnimTwitches\":%d,"
                                    + "\"passiveWaterDrop\":%.4f,\"diveWaterDrop\":%.4f,"
                                    + "\"waterDiveVfxActive\":%s,\"waterDiveVfxClearedOnFloor\":%s,"
                                    + "\"passiveSpaceDrop\":%.4f,\"spaceDiveDrop\":%.4f,"
                                    + "\"spaceDiveVfxActive\":%s,\"spaceDiveVfxClearedOnFloor\":%s}",
                            SCENARIO, seabedSamples, seabedOnGroundFlips,
                            seabedAirborneStates, seabedJumpAnimTwitches,
                            passiveWaterDrop, diveWaterDrop,
                            waterDiveVfxActive, waterDiveVfxClearedOnFloor,
                            passiveSpaceDrop, spaceDiveDrop,
                            spaceDiveVfxActive, spaceDiveVfxClearedOnFloor));
                    boolean ok = seabedSamples >= 20
                            && seabedOnGroundFlips == 0
                            && seabedAirborneStates == 0
                            && diveWaterDrop >= Math.max(1.2, passiveWaterDrop * 3.0)
                            && waterDiveVfxActive
                            && waterDiveVfxClearedOnFloor
                            && passiveSpaceDrop < 0.5
                            && spaceDiveDrop > 2.5
                            && spaceDiveVfxActive
                            && spaceDiveVfxClearedOnFloor;
                    if (!ok) {
                        yield finish("wave0150 water/space assertion failed: flips=" + seabedOnGroundFlips
                                + " airborne=" + seabedAirborneStates
                                + " passiveWater=" + passiveWaterDrop + " diveWater=" + diveWaterDrop
                                + " wVfx=" + waterDiveVfxActive + "/" + waterDiveVfxClearedOnFloor
                                + " passiveSpace=" + passiveSpaceDrop + " diveSpace=" + spaceDiveDrop
                                + " sVfx=" + spaceDiveVfxActive + "/" + spaceDiveVfxClearedOnFloor);
                    }
                    yield finish(null);
                }
                yield null;
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        };
    }

    private static void buildWaterPool(ServerLevel level, BlockPos center) {
        poolLevel = level;
        poolCx = center.getX();
        poolCy = center.getY() - 1;
        poolCz = center.getZ();
        savedBlocks.clear();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean wall = Math.abs(dx) == 4 || Math.abs(dz) == 4;
                int minDy = 0;
                int maxDy = wall ? 11 : 10;
                for (int dy = minDy; dy <= maxDy; dy++) {
                    BlockPos p = new BlockPos(poolCx + dx, poolCy + dy, poolCz + dz);
                    savedBlocks.put(p, level.getBlockState(p));
                    if (dy == 0 || wall) {
                        level.setBlock(p, Blocks.STONE.defaultBlockState(), 2);
                    } else {
                        level.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
                    }
                }
            }
        }
    }

    private static void moveUnit(UnitEntity clientUnit, MinecraftServer server, java.util.UUID uuid, double x, double y, double z) {
        if (clientUnit != null) {
            clientUnit.setPos(x, y, z);
            clientUnit.xo = clientUnit.xOld = x;
            clientUnit.yo = clientUnit.yOld = y;
            clientUnit.zo = clientUnit.zOld = z;
            clientUnit.setDeltaMovement(0.0, 0.0, 0.0);
            clientUnit.setOnGround(false);
        }
        server.execute(() -> {
            for (var lvl : server.getAllLevels()) {
                if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                    su.teleportTo(x, y, z);
                    su.setDeltaMovement(0.0, 0.0, 0.0);
                    su.setOnGround(false);
                    su.hasImpulse = true;
                }
            }
        });
    }

    private static void writeTrace(Minecraft mc, String fileName, String json) {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(fileName), json);
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0150] failed to write trace {}", fileName, e);
        }
    }

    private static void advance() {
        phase++;
        ticks = 0;
        landedTicks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0150] {}", failure);
        return 1;
    }
}
