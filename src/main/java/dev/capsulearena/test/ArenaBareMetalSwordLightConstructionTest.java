package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/** Actual renderer construction plus physical unit 10049 fire; deliberately not a pixel-parity test. */
public final class ArenaBareMetalSwordLightConstructionTest {
    public static final String SCENARIO = "runtime_render_sword_light_construction";
    private static final String[] UNITS = {"10049", "11055", "17040", "10002"};
    private static final int[] EXPECTED = {2, 1, 1, 0};
    private static int fixture, stage, ticks, generation, initialAmmo, initialSound, initialAction, minimumAmmo;
    private static final JsonArray cases = new JsonArray();
    private static boolean complete;
    private ArenaBareMetalSwordLightConstructionTest() {}

    public static void resetForBatch() {
        fixture = 0; stage = 0; ticks = 0; generation = 0;
        initialAmmo = 0; initialSound = 0; initialAction = 0; minimumAmmo = 0;
        while (!cases.isEmpty()) cases.remove(cases.size() - 1);
        complete = false;
    }

    public static Integer tick() {
        if (complete) return 0;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return null;
        try {
            if (++ticks > 250) throw new IllegalStateException("stage timeout fixture=" + fixture + " stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UNITS[fixture], "visual_melee_no_target");
                generation = request.generation(); PacketDistributor.sendToServer(request); advance(1);
                return null;
            }
            if (!(mc.player.getVehicle() instanceof UnitEntity entity)
                    || !entity.getUnitId().equals(UNITS[fixture]) || entity.getTestFixtureGeneration() != generation) return null;
            if (stage == 1) {
                require(mc.options.keyHotbarSlots[0].getKey().getValue() == GLFW.GLFW_KEY_1, "slot is not physical key 1");
                KeyMapping.click(mc.options.keyHotbarSlots[0].getKey()); advance(2); return null;
            }
            if (entity.getWeaponSlot() != 0 || UnitMeshRenderer.lastRenderedAnimation(entity.getId()) == null) return null;
            if (stage == 2) {
                if (ticks < 30) return null;
                require(ArenaSwordLightRuntime.constructedTrailCount(entity.getId()) == EXPECTED[fixture],
                        "constructed object count drift unit=" + entity.getUnitId() + " expected=" + EXPECTED[fixture]
                                + " actual=" + ArenaSwordLightRuntime.constructedTrailCount(entity.getId())
                                + " nodes=" + entity.getUnitDefinition().getSourceSwordLightConstructorNodes()
                                + " model=" + entity.getUnitDefinition().getModelLocation());
                var definition = entity.getUnitDefinition();
                if (fixture == 0) {
                    require(ArenaSwordLightRuntime.hasConstructedTrail(entity.getId(), 0, "machinegun01")
                            && ArenaSwordLightRuntime.hasConstructedTrail(entity.getId(), 1, "machinegun02"), "unit 10049 lost one source occurrence");
                    require(!definition.isSourceGlobalWeaponLightNode("machinegun01")
                            && !definition.isSourceGlobalWeaponLightNode("machinegun02"),
                            "native gun nodes invented a Global_Script weapon-light resource");
                    initialAmmo = minimumAmmo = entity.getSyncedWeaponHudAmmoCurrent(0);
                    initialSound = entity.getWeaponSoundSequence(); initialAction = entity.getCombatActionSequence();
                    require(initialAmmo > 1, "unit 10049 source ammo not synchronized");
                    require(mc.options.keyAttack.getKey().getValue() == GLFW.GLFW_MOUSE_BUTTON_LEFT, "attack is not physical left mouse");
                    ArenaRuntimeTests.pressPrimaryAttack(40); advance(3); return null;
                }
                if (fixture == 1) require(!ArenaSwordLightRuntime.hasConstructedTrail(entity.getId(), 1, " beam sword_02"), "native whitespace lookup miss was silently repaired");
                if (fixture == 2) require(!ArenaSwordLightRuntime.hasConstructedTrail(entity.getId(), 0, "beamrifle01")
                        && ArenaSwordLightRuntime.hasConstructedTrail(entity.getId(), 1, "beamrifle02"), "model miss must preserve the other valid source slot");
                record(entity, 0, 0); return next();
            }
            minimumAmmo = Math.min(minimumAmmo, entity.getSyncedWeaponHudAmmoCurrent(0));
            require(!ArenaSwordLightRuntime.hasRenderableTrail(entity.getId()), "ordinary unit 10049 gun fire enabled saber geometry");
            if (ticks < 50) return null;
            int consumed = initialAmmo - minimumAmmo, sounds = entity.getWeaponSoundSequence() - initialSound;
            // The integrated server may finish resource/world work several seconds
            // after the client render loop is ready. Wait for the actual synchronized
            // acknowledgements; the existing 250-tick stage timeout remains the
            // fail-closed bound if held fire never reaches ammo/action/sound state.
            if(consumed<2||sounds<2||entity.getCombatActionSequence()<=initialAction)return null;
            record(entity, consumed, sounds); return next();
        } catch (Exception error) {
            complete = true;
            mc.options.keyAttack.setDown(false);
            CapsuleArena.LOGGER.error("[ArenaBareMetalSwordLightConstructionTest] FAIL {}", error.toString());
            return 1;
        }
    }

    private static void record(UnitEntity entity, int consumed, int sounds) {
        JsonObject item = new JsonObject();
        item.addProperty("unitId", entity.getUnitId());
        item.addProperty("constructedTrailCount", ArenaSwordLightRuntime.constructedTrailCount(entity.getId()));
        item.addProperty("actualRendererAnimation", UnitMeshRenderer.lastRenderedAnimation(entity.getId()).toString());
        item.addProperty("sourceWeaponId", entity.getSyncedWeaponHudSourceWeaponId(0));
        item.addProperty("minimumAmmoDrop", consumed); item.addProperty("sourceSoundSequenceDelta", sounds);
        cases.add(item);
    }
    private static Integer next() throws Exception {
        if (++fixture < UNITS.length) { advance(0); return null; }
        JsonObject report = new JsonObject();
        report.addProperty("schemaVersion", 1); report.addProperty("scenario", SCENARIO);
        report.addProperty("capturedAtUtc", Instant.now().toString()); report.addProperty("passed", true);
        report.addProperty("claimStatus", "actual-renderer-native-construction-and-physical-unit10049-fire-not-pixel-or-OBS-controller-parity");
        report.add("cases", cases);
        Path root = Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath();
        Path path = root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/sword-construction-") + UUID.randomUUID() + ".json");
        Files.createDirectories(path.getParent());
        Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        CapsuleArena.LOGGER.info("[ArenaBareMetalSwordLightConstructionTest] PASS cases=4 unit10049=2 whitespaceMiss=1 partialModelMatch=1 zeroModelMatch=0 evidence={} scope=construction-and-input-not-pixel-parity",
                root.relativize(path).toString().replace('\\', '/'));
        complete = true; return 0;
    }
    private static void advance(int next) { stage = next; ticks = 0; }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
