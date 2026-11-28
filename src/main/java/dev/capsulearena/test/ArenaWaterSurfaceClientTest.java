package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.SourceWaterPresentation;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceEnvironmentState.WaterEvent;
import dev.capsulearena.movement.SourceWaterVolumes;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Water on a real held W, with a pool sunk into the ground ahead: a shallow part one block deep,
 * then a deep part two blocks deep.
 * <ul>
 * <li>{@link #SURFACE}: the hovering unit 11023 stands on the shallow surface, then sinks in the
 * deep part of the same water.</li>
 * <li>{@link #SPLASH}: the walking unit 10001 enters the shallow part and jumps forward out of it
 * into the deep part, then jumps straight up out of the deep part and falls back in; every entry
 * and exit splashes, and deep water alone plays its sound.</li>
 * </ul>
 */
public final class ArenaWaterSurfaceClientTest {
    public static final String SURFACE = "runtime_input_water_surface";
    public static final String SPLASH = "runtime_input_water_splash";
    private static final int SHALLOW_START = 6, DEEP_START = 18, POOL_END = 36, HALF_WIDTH = 3;
    private static boolean splash;
    private static int stage, ticks, generation, failures, runTicks, surfaceTicks, jumps, jumpHold, deepJumpEvents;
    private static double lowestBelowSurface;
    private static String clip;

    private ArenaWaterSurfaceClientTest() {}

    public static void resetForBatch(String scenario) {
        splash = SPLASH.equals(scenario);
        clip = splash ? "water-splash" : "water-surface";
        stage = ticks = generation = failures = runTicks = surfaceTicks = jumps = jumpHold = deepJumpEvents = 0;
        lowestBelowSurface = 0;
        SourceWaterPresentation.clearObservations();
        ArenaEvidenceCapture.reset();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 600) return fail("timeout stage=" + stage);
        try {
            var unit = current();
            if (stage >= 2) ArenaEvidenceCapture.frame(clip);
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload(splash ? "10001" : "11023", "visual_boost_no_target");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (unit == null || unit.getTestFixtureGeneration() != generation
                            || !unit.hasAppliedUnitDefinition() || ticks < 10) return null;
                    digPool(mc.getSingleplayerServer(), unit.getId());
                    next(2);
                }
                case 2 -> {
                    if (ticks < 20) return null;
                    key(mc.options.keyUp.getKey().getValue(), true);
                    next(3);
                }
                case 3 -> {
                    runTicks++;
                    var environment = unit.getSourceEnvironment();
                    if (splash) {
                        if (jumpHold > 0 && --jumpHold == 0) key(mc.options.keyJump.getKey().getValue(), false);
                        boolean ready = jumpHold == 0 && environment.inWater() && unit.onGround();
                        if (ready && jumps == 0 && environment.waterState() == SourceWaterVolumes.SHALLOW) jump(mc);
                        else if (ready && jumps == 1 && environment.waterState() == SourceWaterVolumes.DEEP) {
                            // Straight up, so the unit falls back into the deep part it left.
                            key(mc.options.keyUp.getKey().getValue(), false);
                            deepJumpEvents = events().size();
                            jump(mc);
                        }
                        if (jumps == 2 && leftAndReentered(events().subList(deepJumpEvents, events().size()))) return finish();
                    } else {
                        if (environment.surfaceContact() && Math.abs(unit.getY() - environment.surfaceY()) < 1.0e-6) {
                            surfaceTicks++;
                            if (surfaceTicks == 5) ArenaEvidenceCapture.still(clip + "-on-surface");
                        }
                        if (environment.inWater() && !environment.surfaceContact())
                            lowestBelowSurface = Math.max(lowestBelowSurface, environment.surfaceY() - unit.getY());
                        if (lowestBelowSurface > 1.0) return finish();
                    }
                    if (runTicks > 400) return fail("the run never completed: " + summary(unit));
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static void jump(Minecraft mc) {
        jumps++;
        jumpHold = 6;
        key(mc.options.keyJump.getKey().getValue(), true);
    }

    /** After the deep jump: the unit left the deep water and fell back in. */
    private static boolean leftAndReentered(java.util.List<WaterEvent> since) {
        int left = since.indexOf(WaterEvent.LEAVE_DEEP);
        return left >= 0 && since.subList(left + 1, since.size()).stream()
                .anyMatch(e -> e == WaterEvent.ENTER_DEEP || e == WaterEvent.ENTER_SHALLOW);
    }

    private static java.util.List<WaterEvent> events() {
        var unit = current();
        return SourceWaterPresentation.played().stream().filter(p -> unit != null && p.unitId() == unit.getId())
                .map(SourceWaterPresentation.Played::event).toList();
    }

    private static String summary(UnitEntity unit) {
        return "surfaceTicks=" + surfaceTicks + " sank=" + String.format("%.2f", lowestBelowSurface)
                + " jumps=" + jumps + " events=" + events() + " y=" + String.format("%.3f", unit.getY());
    }

    /** Server thread: the pool, sunk into the ground ahead of the unit and closed by it. */
    private static void digPool(net.minecraft.server.MinecraftServer server, int unitId) {
        server.execute(() -> {
            if (!(server.overworld().getEntity(unitId) instanceof UnitEntity unit)) return;
            var level = server.overworld();
            double yaw = Math.toRadians(unit.getYRot());
            double forwardX = -Math.sin(yaw), forwardZ = Math.cos(yaw);
            BlockPos ground = BlockPos.containing(unit.getX(), unit.getY() - 0.5, unit.getZ());
            for (int along = SHALLOW_START; along < POOL_END; along++)
                for (int side = -HALF_WIDTH; side <= HALF_WIDTH; side++) {
                    BlockPos top = BlockPos.containing(
                            ground.getX() + 0.5 + forwardX * along - forwardZ * side, ground.getY(),
                            ground.getZ() + 0.5 + forwardZ * along + forwardX * side);
                    int depth = along < DEEP_START ? 1 : 2;
                    for (int down = 0; down < depth; down++)
                        level.setBlockAndUpdate(top.below(down), Blocks.WATER.defaultBlockState());
                }
        });
    }

    private static void key(int key, boolean down) {
        ArenaKeyboardFixture.key(key, down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static void next(int value) { stage = value; ticks = 0; }

    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena water surface] {}", message);
        return finish();
    }

    private static Integer finish() {
        var mc = Minecraft.getInstance();
        if (mc.options != null) {
            key(mc.options.keyUp.getKey().getValue(), false);
            key(mc.options.keyJump.getKey().getValue(), false);
        }
        var unit = current();
        if (failures == 0 && unit != null) {
            if (splash) checkSplashes(unit);
            else if (surfaceTicks < 5) fail("the hovering unit never stood on the shallow surface: " + summary(unit));
            else if (lowestBelowSurface <= 1.0) fail("the hovering unit did not sink in the deep part: " + summary(unit));
        }
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena water surface] PASS {} {} frames={}", clip,
                    unit == null ? "" : summary(unit), ArenaEvidenceCapture.frames(clip));
        return failures;
    }

    private static void checkSplashes(UnitEntity unit) {
        var played = SourceWaterPresentation.played().stream().filter(p -> p.unitId() == unit.getId()).toList();
        var events = played.stream().map(SourceWaterPresentation.Played::event).toList();
        for (var expected : new WaterEvent[]{WaterEvent.ENTER_SHALLOW, WaterEvent.LEAVE_SHALLOW,
                WaterEvent.ENTER_DEEP, WaterEvent.LEAVE_DEEP})
            if (!events.contains(expected)) { fail("missing " + expected + ": " + events); return; }
        for (var p : played) {
            boolean deep = p.event() == WaterEvent.ENTER_DEEP || p.event() == WaterEvent.LEAVE_DEEP;
            if (p.sound() != deep) { fail("deep water alone plays the sound: " + p); return; }
            Vec3 size = p.size();
            double s = 0.5;
            Vec3 want = switch (p.event()) {
                case ENTER_DEEP -> new Vec3(s * 1.7, s * 1.7, s * 1.7);
                case LEAVE_DEEP -> new Vec3((float) (s * 1.7) * 1.7, (float) (s * 1.7) * 1.7, s * 1.7);
                default -> new Vec3(s, s, s);
            };
            if (size.distanceTo(want) > 1.0e-6) { fail("splash size " + size + " != " + want + " for " + p.event()); return; }
        }
    }
}
