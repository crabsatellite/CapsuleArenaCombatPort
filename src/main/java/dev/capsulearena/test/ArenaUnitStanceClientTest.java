package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/** How each listed unit stands while idle: one unedited still per unit and the
 * renderer's floor reference. The original stands the model origin on the unit
 * position (0x6D5BB0, 0x67EC60, 0xBF4FE0), so the reference must be 0. */
public final class ArenaUnitStanceClientTest {
    public static final String SCENARIO = "runtime_render_unit_stance";
    private static List<String> units = List.of();
    private static int stage, ticks, generation, failures, index, previousId = -1;

    private ArenaUnitStanceClientTest() {}

    public static void resetForBatch() {
        units = Arrays.stream(System.getProperty("capsulearena.tests.stanceUnits", "10001").split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        stage = ticks = generation = failures = index = 0;
        previousId = -1;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        if (++ticks > 300) return fail("timeout stage=" + stage + " unit=" + unit());
        try {
            var owner = current();
            switch (stage) {
                case 0 -> {
                    previousId = owner == null ? -1 : owner.getId();
                    var request = new BareMetalCombatFixturePayload(unit(), "visual_boost_no_target");
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                    stage = 1; ticks = 0;
                }
                case 1 -> {
                    if (owner == null || owner.getId() == previousId || owner.getTestFixtureGeneration() != generation
                            || !owner.hasAppliedUnitDefinition() || !owner.onGround() || ticks < 40) return null;
                    var anchor = UnitMeshRenderer.modelFloorAnchorProbe(owner);
                    if (anchor == null) return null;
                    ArenaEvidenceCapture.still("stance-" + unit());
                    CapsuleArena.LOGGER.info("[Arena unit stance] unit={} floorReference={} policy={} livePoseMinimum={}",
                            unit(), anchor.reference().minimumY(), anchor.reference().policy(), anchor.livePoseMinimumY());
                    if (anchor.reference().minimumY() != 0f)
                        failures++;
                    if (++index < units.size()) { stage = 0; ticks = 0; return null; }
                    if (failures == 0) CapsuleArena.LOGGER.info("[Arena unit stance] PASS units={}", units);
                    return failures;
                }
                default -> { return failures; }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static String unit() { return units.isEmpty() ? "10001" : units.get(Math.min(index, units.size() - 1)); }
    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }
    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena unit stance] {}", message);
        return failures;
    }
}
