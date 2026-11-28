package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * Controlled dispatch of literal source OBS events against the live client.
 * Not a claim that the special action was entered by combat input or that its
 * complete animation matches an original-client capture.
 */
public final class ArenaObsVisibilityClientChecks {
    private static int stage, ticks, failures, ownerId = -1, renderedSlot = -1;
    private static long serial, fence;
    private static boolean attachmentVisible, finished;
    private static List<String> submitted = List.of();
    private static JsonArray frames = new JsonArray();
    private ArenaObsVisibilityClientChecks() {}

    public static boolean observes(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        return Boolean.getBoolean("capsulearena.tests.enabled") && !finished && stage > 0
                && ArenaBareMetalFunnelTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && mc.player != null && owner == mc.player.getVehicle()
                && owner.getUnitId().equals("14004");
    }
    public static void observe(UnitEntity owner, int slot, List<String> draws,
                               BakedArenaModel model, SourceWeaponVisibility.Mask mask) {
        renderedSlot = slot; submitted = List.copyOf(draws);
        attachmentVisible = model.isEffectAttachmentVisible("FUNNEL6", mask);
        serial++;
    }
    public static Integer tick() {
        if (finished) return failures;
        var mc = Minecraft.getInstance();
        var owner = mc.player.getVehicle() instanceof UnitEntity g ? g : null;
        if (++ticks > 180) return fail("stage timeout " + stage + " slot=" + renderedSlot
                + " attachment=" + attachmentVisible + " draws=" + submitted);
        if (stage == 0) {
            ownerId = owner == null ? -1 : owner.getId();
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload("14004", "visual_boost_no_target"));
            next(1);
        } else if (stage == 1) {
            if (owner != null && owner.getId() != ownerId && owner.hasAppliedUnitDefinition()
                    && owner.getUnitId().equals("14004") && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && mc.player.getInventory().selected == owner.getWeaponSlot()) {
                ownerId = owner.getId();
                KeyMapping.click(mc.options.keyHotbarSlots[1].getKey()); next(2);
            }
        } else if (owner == null || owner.getId() != ownerId) {
            return fail("controlled fixture owner changed");
        } else if (stage == 2 && ready(owner, 1, false)) {
            if (!capture(owner, "weapon-rifle-hidden", -1)) return failures;
            dispatch(owner, 0, AnimEventType.SHOW); next(3);
        } else if (stage == 3 && ready(owner, 1, true)) {
            if (!capture(owner, "obs-show-after-weapon-hide", 0)) return failures;
            dispatch(owner, 10, AnimEventType.HIDE); next(4);
        } else if (stage == 4 && ready(owner, 1, false)) {
            if (!capture(owner, "obs-hide-after-show", 10)) return failures;
            KeyMapping.click(mc.options.keyHotbarSlots[2].getKey()); next(5);
        } else if (stage == 5 && ready(owner, 2, true)) {
            if (!capture(owner, "weapon-selection-after-obs-hide", -1)) return failures;
            finished = true;
            CapsuleArena.LOGGER.info("[Arena OBS visibility] PASS four real renderer windows: physical key2/key3, literal 1290 atk0_stay0 SHOW@0/HIDE@10 controlled dispatch");
            return failures;
        }
        return null;
    }
    private static boolean ready(UnitEntity owner, int slot, boolean visible) {
        return serial > fence && ticks >= 3 && renderedSlot == slot && owner.getWeaponSlot() == slot
                && Minecraft.getInstance().player.getInventory().selected == slot
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && submitted.contains("d1") && submitted.contains("d2")
                && submitted.contains("FUNNEL6") == visible && attachmentVisible == visible;
    }
    private static void dispatch(UnitEntity owner, int sourceFrame, AnimEventType type) {
        var model = ArenaModelManager.getModel(
                ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"/models/1290.mod")));
        if (model == null) { fail("literal source model unavailable"); return; }
        var action = model.getObsDataStore().getAnimation("atk0_stay0");
        if (action == null) { fail("literal source action unavailable"); return; }
        var events = action.getEventsAtFrame(sourceFrame).stream()
                .filter(e -> e.resolvedType() == type && e.boneName.equals("FUNNEL6")).toList();
        if (events.size() != 1) { fail("literal source visibility event drift"); return; }
        // Dispatch exactly the source visibility event, not invented model flags.
        // Other SP combat/effect events are deliberately outside this fixture.
        if (type == AnimEventType.SHOW) ObsEventProcessor.INSTANCE.handleShow(owner, events.getFirst());
        else ObsEventProcessor.INSTANCE.handleHide(owner, events.getFirst());
    }
    private static boolean capture(UnitEntity owner, String phase, int eventFrame) {
        try {
            var mc = Minecraft.getInstance();
            JsonObject row = new JsonObject();
            row.addProperty("phase", phase); row.addProperty("tick", owner.tickCount);
            row.addProperty("slot", owner.getWeaponSlot()); row.addProperty("renderSerial", serial);
            row.addProperty("model", "1290"); row.addProperty("form", "14004");
            row.addProperty("action", "atk0_stay0"); row.addProperty("eventFrame", eventFrame);
            row.addProperty("controlledSourceEventDispatch", true);
            row.addProperty("attachmentGateVisible", attachmentVisible);
            row.add("submittedMeshNodes", new Gson().toJsonTree(submitted));
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                var path = mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/obs-visibility-") + phase
                        + "-" + UUID.randomUUID() + ".png");
                Files.createDirectories(path.getParent()); image.writeToFile(path);
                row.addProperty("framebuffer", path.toAbsolutePath().toString());
                row.addProperty("sha256", HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            }
            frames.add(row);
            return true;
        } catch (Exception error) { fail("capture: " + error); return false; }
    }
    private static void next(int value) { stage = value; ticks = 0; fence = serial; }
    private static Integer fail(String reason) {
        failures++; finished = true; CapsuleArena.LOGGER.error("[Arena OBS visibility] FAIL {}", reason);
        return failures;
    }
    public static JsonArray frames() { return frames; }
    public static void reset() {
        stage = ticks = failures = 0; ownerId = renderedSlot = -1; serial = fence = 0;
        finished = attachmentVisible = false; submitted = List.of(); frames = new JsonArray();
    }
}
