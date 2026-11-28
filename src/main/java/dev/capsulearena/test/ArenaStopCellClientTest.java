package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.movement.SourceUnitEnvironment;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Stopped terrain under the pilot's unit: a code terrain source turns the cells around the
 * standing unit into a stopped cell (0x0800), then back to a plain one. The unit's model must
 * show the stopped-terrain effect at its root node at the table's scale, restarted when it
 * attaches, and drop it on the plain cell.
 */
public final class ArenaStopCellClientTest {
    public static final String SCENARIO = "runtime_input_stop_cell_effect";
    private static final String CLIP = "stop-cell-effect";
    private static final int STOPPED_CELL = 0x0800;
    private static final ResourceLocation SOURCE =
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "client_test_stop_cell");
    private static volatile int cell;
    private static int stage, ticks, generation, failures, attachedTicks;
    private static long resetsAtAttach = -1;

    private ArenaStopCellClientTest() {}

    public static void resetForBatch() {
        stage = ticks = generation = failures = attachedTicks = 0;
        resetsAtAttach = -1;
        cell = 0;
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
                    var request = new BareMetalCombatFixturePayload("10001", "visual_boost_no_target");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (unit == null || unit.getTestFixtureGeneration() != generation
                            || !unit.hasAppliedUnitDefinition() || ticks < 10) return null;
                    SourceTerrainFlags.registerSource(SOURCE, (level, position) -> cell);
                    next(2);
                }
                case 2 -> {
                    if (ticks < 10) return null;
                    if (MechVfx.stopEffectSnapshot(unit.getId()).present())
                        return fail("no stopped-terrain effect may exist before a stopped cell");
                    cell = STOPPED_CELL;
                    next(3);
                }
                case 3 -> {
                    var snapshot = MechVfx.stopEffectSnapshot(unit.getId());
                    if (snapshot.attached()) {
                        if (resetsAtAttach < 0) resetsAtAttach = snapshot.resets();
                        if (++attachedTicks == 10) {
                            ArenaEvidenceCapture.still(CLIP + "-attached");
                            String wrong = check(snapshot);
                            if (wrong != null) return fail(wrong);
                            cell = 0;
                            next(4);
                        }
                    } else if (ticks > 60) return fail("the stopped cell never attached the effect: code="
                            + unit.getSourceStopEffect() + " " + snapshot);
                }
                case 4 -> {
                    var snapshot = MechVfx.stopEffectSnapshot(unit.getId());
                    if (!snapshot.attached() && ticks >= 5) {
                        ArenaEvidenceCapture.still(CLIP + "-plain");
                        if ((unit.getSourceStopEffect() & 1) != 0)
                            return fail("the plain cell must take the effect off: code=" + unit.getSourceStopEffect());
                        return finish();
                    }
                    if (ticks > 60) return fail("the plain cell never took the effect off: " + snapshot);
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static String check(MechVfx.StopEffectSnapshot snapshot) {
        double scale = SourceUnitEnvironment.get().terrain().stopEffectScale();
        if (!"NULL".equals(snapshot.node())) return "the effect must hang on the model's root node: " + snapshot.node();
        if (snapshot.localScale().distanceTo(new net.minecraft.world.phys.Vec3(scale, scale, scale)) > 1.0e-6)
            return "the effect must use the table's scale " + scale + ": " + snapshot.localScale();
        if (resetsAtAttach < 1) return "attaching must restart the effect: resets=" + resetsAtAttach;
        return null;
    }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g ? g : null;
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena stop cell] {}", message);
        return finish();
    }

    private static Integer finish() {
        SourceTerrainFlags.unregisterSource(SOURCE);
        cell = 0;
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena stop cell] PASS attachedTicks={} resets={} frames={}",
                    attachedTicks, resetsAtAttach, ArenaEvidenceCapture.frames(CLIP));
        return failures;
    }
}
