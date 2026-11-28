package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Where a map weapon's beam starts. 0x6C2370 moves the trace to the slot's
 * named node every update, so the carrier start must follow the node the
 * client is rendering. Logs both in the unit's body frame and records frames. */
public final class ArenaMapWeaponOriginClientTest {
    public static final String SCENARIO = "runtime_input_map_weapon_origin";
    private static final double MAX_START_GAP_BLOCKS = 0.5;
    private static List<String> units = List.of();
    private static int stage, ticks, generation, failures, unitIndex, previousId = -1;
    private static int comparedTicks, traceTicks, turnTicks;
    private static double worstGap;
    private static String worstSample = "";

    private ArenaMapWeaponOriginClientTest() {}

    public static void resetForBatch() {
        units = Arrays.stream(System.getProperty("capsulearena.tests.mapOriginUnits", "24794").split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        stage = ticks = generation = failures = unitIndex = 0;
        previousId = -1;
        resetCase();
        ArenaEvidenceCapture.reset();
    }

    private static void resetCase() {
        comparedTicks = traceTicks = turnTicks = 0;
        worstGap = 0;
        worstSample = "";
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        if (++ticks > 600) return fail("timeout stage=" + stage + " unit=" + unit());
        try {
            var owner = current();
            switch (stage) {
                case 0 -> {
                    previousId = owner == null ? -1 : owner.getId();
                    resetCase();
                    ArenaMouseInputController.beginDeterministicTest(new SourceMouseProfile(10, 50, false, false));
                    var request = new BareMetalCombatFixturePayload(unit(), "special_map_weapon");
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                    next(1);
                }
                case 1 -> {
                    if (owner == null || owner.getId() == previousId || owner.getTestFixtureGeneration() != generation
                            || !owner.hasAppliedUnitDefinition() || owner.getSourceSp() < 30000 || ticks < 20) return null;
                    if (!unit().equals(owner.getUnitId())) return fail("wrong map fixture " + owner.getUnitId());
                    mc.player.setYRot(0); mc.player.setXRot(0); owner.setYRot(0); owner.setXRot(0);
                    KeyMapping.click(mc.options.keyHotbarSlots[3].getKey());
                    next(2);
                }
                case 2 -> {
                    if (owner == null || owner.getWeaponSlot() != 3 || ticks < 20) return null;
                    ArenaRuntimeTests.pressPrimaryAttack();
                    next(3);
                }
                case 3 -> {
                    if (owner == null) return null;
                    ArenaEvidenceCapture.frame("map-origin-" + unit());
                    observe(owner);
                    // Turn the camera during the active aim window, as a player does.
                    if (owner.getSourceMapAttackPointCount() >= 4 && turnTicks < 30
                            && owner.isSourceCameraInputEnabled()) {
                        turnTicks++;
                        ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler)
                                .capsulearena$injectMouseMotion(25, 0, 1.0f / 60.0f);
                    }
                    if (traceTicks > 0 && owner.getSyncedAttackFsmState() == AttackState.IDLE
                            && owner.getSourceMapTraceEntityId() < 0) {
                        CapsuleArena.LOGGER.info("[Arena map origin] unit={} traceTicks={} comparedTicks={} worstGap={} worst={}",
                                unit(), traceTicks, comparedTicks, String.format("%.3f", worstGap), worstSample);
                        if (comparedTicks < 20) return fail("too few compared beam ticks for " + unit());
                        if (worstGap > MAX_START_GAP_BLOCKS)
                            return fail("drawn beam start left the rendered weapon node of " + unit() + " by "
                                    + String.format("%.2f", worstGap) + " blocks: " + worstSample);
                        if (++unitIndex < units.size()) { next(0); return null; }
                        return finish();
                    }
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static void observe(UnitEntity owner) {
        if (owner.getSourceMapTraceEntityId() < 0) return;
        if (!(Minecraft.getInstance().level.getEntity(owner.getSourceMapTraceEntityId()) instanceof ArenaProjectileEntity trace))
            return;
        Vec3 start = trace.getSourceTraceStart();
        if (start == null) return;
        traceTicks++;
        Vec3 node = MechVfx.getWeaponPosition(owner.getId(), 3);
        var effect = dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(trace.getClientMuzzleEffectId());
        Vec3 drawn = effect == null ? null : effect.getPosition();
        double yaw = Math.toRadians(owner.getYRot());
        Vec3 base = owner.position();
        String startBody = bodyFrame(start.subtract(base), yaw);
        String drawnBody = drawn == null ? "none" : bodyFrame(drawn.subtract(base), yaw);
        String nodeBody = node == null ? "none" : bodyFrame(node.subtract(base), yaw);
        var animation = UnitMeshRenderer.lastRenderedAnimation(owner.getId());
        String sample = "tick=" + traceTicks + " state=" + owner.getSyncedAttackFsmState()
                + " points=" + owner.getSourceMapAttackPointCount()
                + " unitYaw=" + String.format("%.1f", owner.getYRot())
                + " cameraYaw=" + String.format("%.1f", Minecraft.getInstance().player.getYRot())
                + " synced[r,u,f]=" + startBody + " drawn[r,u,f]=" + drawnBody + " node[r,u,f]=" + nodeBody
                + " anim=" + (animation == null ? "none" : animation.getPath())
                + "@" + String.format("%.1f", UnitMeshRenderer.lastRenderedAnimationFrame(owner.getId()));
        if (traceTicks % 5 == 1) CapsuleArena.LOGGER.info("[Arena map origin] unit={} {}", unit(), sample);
        // What the player sees is the drawn trace effect; judge it from the
        // first attack point, including the beam's first ticks.
        if (node != null && drawn != null && traceTicks > 2) {
            comparedTicks++;
            double gap = drawn.distanceTo(node);
            if (gap > worstGap) { worstGap = gap; worstSample = sample; }
        }
    }

    private static String bodyFrame(Vec3 offset, double yaw) {
        double right = offset.x * -Math.cos(yaw) + offset.z * -Math.sin(yaw);
        double forward = offset.x * -Math.sin(yaw) + offset.z * Math.cos(yaw);
        return String.format("%.2f,%.2f,%.2f", right, offset.y, forward);
    }

    private static String unit() { return units.isEmpty() ? "24794" : units.get(Math.min(unitIndex, units.size() - 1)); }
    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena map origin] {}", message);
        return finish();
    }
    private static Integer finish() {
        ArenaRuntimeTests.releasePrimaryAttack();
        if (failures == 0) CapsuleArena.LOGGER.info("[Arena map origin] PASS units={}", units);
        return failures;
    }
}
