package dev.capsulearena.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A pilot fires unit 11005's slot-1 script: each invocation makes twelve beam factories, two along
 * the camera ray and ten from their nodes, each along its node's direction (GetNodeUp reads the
 * node's direction row). The scenario fires once, records every beam with its node, start and end,
 * and keeps the frames.
 */
public final class ArenaSpreadBeamClientTest {
    public static final String SCENARIO = "runtime_render_spread_beams";
    private static final String UNIT = "11005";
    private static final int SLOT = 1;
    private static final String CLIP = "spread-beams";
    private static final List<String> NODE_BEAMS = List.of("beam rifle_03", "beam rifle_05", "beam rifle_07",
            "beam rifle_09", "beam rifle_11", "beam rifle_16", "beam rifle_18", "beam rifle_20", "beam rifle_22",
            "beam rifle_24");
    private static final List<JsonObject> BEAMS = new CopyOnWriteArrayList<>();
    private static int stage, ticks, generation, failures, ownerId = -1;
    private static boolean listening, stillTaken;
    private static final Consumer<EntityJoinLevelEvent> BIRTH = event -> {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ArenaProjectileEntity beam)
                || !(beam.getOwner() instanceof UnitEntity owner) || owner.getId() != ownerId
                || !beam.isSourceMultiFactory() || beam.isImpactOnly()) return;
        var request = owner.getSourceRangedScriptDispatchRequest();
        var row = new JsonObject();
        row.addProperty("invocation", owner.getSourceRangedScriptInvocationCount());
        row.addProperty("factory", owner.getSourceMultiFactoryCount());
        row.addProperty("node", request == null ? "" : request.node());
        row.addProperty("weapon", beam.getSourceWeaponId());
        var start = beam.position();
        var end = beam.getBeamEnd();
        row.add("start", vector(start.x, start.y, start.z));
        row.add("end", vector(end.x, end.y, end.z));
        var direction = end.subtract(start).normalize();
        row.add("direction", vector(direction.x, direction.y, direction.z));
        BEAMS.add(row);
    };

    private ArenaSpreadBeamClientTest() {}

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = 0;
        ownerId = -1;
        stillTaken = false;
        BEAMS.clear();
        ArenaEvidenceCapture.reset();
    }

    public static void cleanup() {
        if (listening) NeoForge.EVENT_BUS.unregister(BIRTH);
        listening = false;
        ArenaRuntimeTests.releasePrimaryAttack();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        if (++ticks > 400) return fail("timeout stage=" + stage + " beams=" + BEAMS.size());
        try {
            var unit = mc.player.getVehicle() instanceof UnitEntity g && g.getTestFixtureGeneration() == generation ? g : null;
            if (stage >= 2) ArenaEvidenceCapture.frame(CLIP);
            switch (stage) {
                case 0 -> {
                    var request = new BareMetalCombatFixturePayload(UNIT, "source_multi_pair");
                    generation = request.generation(); PacketDistributor.sendToServer(request); next(1);
                }
                case 1 -> {
                    if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 20) return null;
                    ownerId = unit.getId();
                    mc.player.setYRot(0); mc.player.setXRot(0); unit.setYRot(0);
                    NeoForge.EVENT_BUS.addListener(BIRTH); listening = true;
                    ArenaKeyboardFixture.tapSlot(SLOT);
                    next(2);
                }
                case 2 -> {
                    if (unit == null || unit.getWeaponSlot() != SLOT || ticks < 16
                            || MechVfx.getWeaponMembers(unit, SLOT).isEmpty()) {
                        if (ticks > 120) return fail("slot " + SLOT + " never became ready with its nodes");
                        return null;
                    }
                    ArenaRuntimeTests.pressPrimaryAttack();
                    next(3);
                }
                case 3 -> {
                    if (ticks == 4) ArenaRuntimeTests.releasePrimaryAttack();
                    if (!stillTaken && BEAMS.size() >= 12) { ArenaEvidenceCapture.still(CLIP + "-fired"); stillTaken = true; }
                    if (ticks < 60) return null;
                    return evaluate();
                }
                default -> { return finish(); }
            }
        } catch (Throwable error) { return fail(error.toString()); }
        return null;
    }

    private static Integer evaluate() {
        List<JsonObject> beams = List.copyOf(BEAMS);
        int invocations = beams.stream().mapToInt(b -> b.get("invocation").getAsInt()).max().orElse(0);
        if (invocations < 1) return fail("the script never fired: beams=" + beams.size());
        if (beams.size() != invocations * 12)
            return fail("each invocation makes twelve beams: beams=" + beams.size() + " invocations=" + invocations);
        for (int invocation = 1; invocation <= invocations; invocation++) {
            int current = invocation;
            long fromNodes = beams.stream().filter(b -> b.get("invocation").getAsInt() == current
                    && NODE_BEAMS.contains(b.get("node").getAsString())).count();
            if (fromNodes != NODE_BEAMS.size())
                return fail("invocation " + current + " has " + fromNodes + " node beams, not " + NODE_BEAMS.size());
        }
        var rows = new JsonArray();
        beams.forEach(rows::add);
        CapsuleArena.LOGGER.info("[Arena spread beams] beams={}", rows);
        return finish();
    }

    private static JsonArray vector(double x, double y, double z) {
        var array = new JsonArray();
        array.add(x); array.add(y); array.add(z);
        return array;
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static Integer fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[Arena spread beams] {}", message);
        return finish();
    }

    private static Integer finish() {
        cleanup();
        if (failures == 0)
            CapsuleArena.LOGGER.info("[Arena spread beams] PASS beams={} frames={}", BEAMS.size(), ArenaEvidenceCapture.frames(CLIP));
        return failures;
    }
}
