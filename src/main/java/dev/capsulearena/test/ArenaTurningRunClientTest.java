package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Drives forward movement and observes the heading used by the three Move updates. */
public final class ArenaTurningRunClientTest {
    public static final String SCENARIO = "runtime_input_turning_run";
    private static int stage, ticks, generation, distinctTicks;
    private static Vec3 start;
    private static boolean usingMouseProbe;

    private ArenaTurningRunClientTest() {}

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = distinctTicks = 0;
        start = Vec3.ZERO;
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.screen != null)
            return null;
        if (++ticks > 200) return finish("timed out in phase " + stage);
        var unit = mc.player.getVehicle() instanceof UnitEntity g
                && g.getTestFixtureGeneration() == generation ? g : null;
        if (stage == 0) {
            if (ticks < 20) return null;
            var request = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
            generation = request.generation();
            PacketDistributor.sendToServer(request);
            stage = 1;
            ticks = 0;
            return null;
        }
        if (unit == null || !unit.hasAppliedUnitDefinition()) return null;
        if (stage == 1) {
            if (ticks < 20) return null;
            start = unit.position();
            ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
            usingMouseProbe = true;
            mc.options.keyUp.setDown(true);
            stage = 2;
            ticks = 0;
            return null;
        }
        var mouse = (SourceMouseTestAccess) (Object) mc.mouseHandler;
        for (int update = 0; update < 3; update++)
            mouse.capsulearena$injectMouseMotion(12, 0, 1.0 / 60.0);
        var steps = unit.getMovementFSM().observedStepFacings();
        if (ticks < 10 || steps == null || steps[0] == null || steps[1] == null || steps[2] == null) return null;
        float first = heading(steps[0]), second = heading(steps[1]), third = heading(steps[2]);
        if (Math.abs(Mth.wrapDegrees(second - first)) > 0.01
                && Math.abs(Mth.wrapDegrees(third - second)) > 0.01) distinctTicks++;
        if (ticks % 10 == 0)
            CapsuleArena.LOGGER.info("[Arena turning run] tick={} moveHeadings={}/{}/{} body={} turnTicks={}",
                    ticks, first, second, third, unit.getYRot(), distinctTicks);
        if (ticks < 40) return null;
        ArenaEvidenceCapture.still("run-while-turning");
        double distance = unit.position().subtract(start).horizontalDistance();
        CapsuleArena.LOGGER.info("[Arena turning run] distinctTicks={} netRunDistance={}", distinctTicks, distance);
        if (distance <= 1) return finish("the pilot did not run during the sample");
        return finish(distinctTicks < 20 ? "three Move updates reused the same heading while turning" : null);
    }

    private static float heading(Vec3 direction) {
        return (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena turning run] {}", failure);
        return 1;
    }

    private static void cleanup() {
        Minecraft.getInstance().options.keyUp.setDown(false);
        if (usingMouseProbe) ArenaMouseInputController.endDeterministicTest();
        usingMouseProbe = false;
    }
}
