package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** The pilot's water unit 11008 runs forward on a real held W over dry ground and then into a
 * water trench sunk into the ground ahead. Its shallow-water AdaptEnviron delta is +5, so
 * its run level goes from 12 to 17 and the 0013.gdt run coefficient from 269 to 354.
 * Records unedited client frames of the run, and puts back the ground the trench replaced so the
 * next scenario in the session starts on the same flat world. */
public final class ArenaWaterRunClientTest {
    public static final String SCENARIO = "runtime_input_water_run";
    public static final String CLIP = "water-run";
    /** 0013.gdt run coefficients of move levels 12 and 17. */
    private static final double EXPECTED_RATIO = 354.0 / 269.0;
    private static final int TRENCH_START = 6, TRENCH_LENGTH = 26, TRENCH_HALF_WIDTH = 3;
    private static final int DRY_SAMPLE_START = 12, SAMPLE_TICKS = 8, WATER_SETTLE_TICKS = 10;
    private static int stage, ticks, generation, failures, runTicks, waterTicks, drySamples, waterSamples;
    private static double dryDistance, waterDistance;
    private static Vec3 last;
    /** Server thread only: each trench cell and the block it replaced. */
    private static final java.util.Map<BlockPos, BlockState> REPLACED = new java.util.LinkedHashMap<>();

    private ArenaWaterRunClientTest() {}

    public static void resetForBatch() {
        restoreGround();
        stage = ticks = generation = failures = runTicks = waterTicks = drySamples = waterSamples = 0;
        dryDistance = waterDistance = 0;
        last = null;
        ArenaEvidenceCapture.reset();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 400) return fail("timeout stage=" + stage);
        try {
            var unit = current();
            if (stage >= 2) ArenaEvidenceCapture.frame(CLIP);
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload("11008", "visual_boost_no_target");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (unit == null || unit.getTestFixtureGeneration() != generation
                            || !unit.hasAppliedUnitDefinition() || ticks < 10) return null;
                    digTrench(mc.getSingleplayerServer(), unit.getId());
                    next(2);
                }
                case 2 -> {
                    if (ticks < 20) return null;
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_PRESS);
                    last = unit.position();
                    next(3);
                }
                case 3 -> {
                    Vec3 now = unit.position();
                    double step = now.subtract(last).horizontalDistance();
                    last = now;
                    runTicks++;
                    if (!unit.isInWater()) {
                        if (runTicks >= DRY_SAMPLE_START && drySamples < SAMPLE_TICKS) { dryDistance += step; drySamples++; }
                    } else if (++waterTicks > WATER_SETTLE_TICKS && waterSamples < SAMPLE_TICKS) {
                        waterDistance += step; waterSamples++;
                        if (waterSamples == SAMPLE_TICKS / 2) ArenaEvidenceCapture.still(CLIP + "-in-water");
                    }
                    if (waterSamples == SAMPLE_TICKS) {
                        ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE);
                        next(4);
                    } else if (runTicks > 200) return fail("the unit never ran through the water: dry=" + drySamples + " water=" + waterTicks);
                }
                case 4 -> {
                    if (ticks < 10) return null;
                    if (drySamples < SAMPLE_TICKS) return fail("too few dry samples " + drySamples);
                    double dry = dryDistance / drySamples, water = waterDistance / waterSamples;
                    double ratio = water / dry;
                    CapsuleArena.LOGGER.info("[Arena water run] dry={} water={} ratio={} expected={}",
                            String.format("%.4f", dry), String.format("%.4f", water),
                            String.format("%.3f", ratio), String.format("%.3f", EXPECTED_RATIO));
                    if (Math.abs(ratio - EXPECTED_RATIO) > 0.02)
                        return fail("water run speed must follow move level 17: ratio " + String.format("%.3f", ratio));
                    return finish();
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    /** Server thread: a trench one block deep ahead of the unit, filled with water sources and
     * closed on every side by the ground around it. */
    private static void digTrench(net.minecraft.server.MinecraftServer server, int unitId) {
        server.execute(() -> {
            if (!(server.overworld().getEntity(unitId) instanceof UnitEntity unit)) return;
            var level = server.overworld();
            double yaw = Math.toRadians(unit.getYRot());
            double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
            BlockPos ground = BlockPos.containing(unit.getX(), unit.getY() - 0.5, unit.getZ());
            for (int along = TRENCH_START; along < TRENCH_START + TRENCH_LENGTH; along++)
                for (int side = -TRENCH_HALF_WIDTH; side <= TRENCH_HALF_WIDTH; side++) {
                    BlockPos cell = BlockPos.containing(
                            ground.getX() + 0.5 + forwardX * along - forwardZ * side, ground.getY(),
                            ground.getZ() + 0.5 + forwardZ * along + forwardX * side);
                    REPLACED.putIfAbsent(cell, level.getBlockState(cell));
                    level.setBlockAndUpdate(cell, Blocks.WATER.defaultBlockState());
                }
        });
    }

    /** Puts every replaced block back on the server thread, before any later scenario's request. */
    private static void restoreGround() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            if (REPLACED.isEmpty()) return;
            var level = server.overworld();
            REPLACED.forEach(level::setBlockAndUpdate);
            REPLACED.clear();
        });
    }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena water run] {}", message);
        return finish();
    }
    private static Integer finish() {
        var mc = Minecraft.getInstance();
        if (mc.options != null) ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), GLFW.GLFW_RELEASE);
        restoreGround();
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena water run] PASS frames={}", ArenaEvidenceCapture.frames(CLIP));
        return failures;
    }
}
