package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceWeaponCursorState;

import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/** One-shot pixel brackets reused by existing funnel/special/rush scenarios. */
public final class ArenaBareMetalCursorFeedbackCapture {
    private static final Set<String> CAPTURED = new HashSet<>();
    private static NativeImage before;
    private static JsonObject pending;
    private static String label;
    private static int mapOwner = -1, rushOwner = -1;
    private static int failures;
    private ArenaBareMetalCursorFeedbackCapture() {}

    public static void before(GuiGraphics graphics, UnitEntity owner,
                              SourceWeaponCursorState.Snapshot snapshot, boolean visible) {
        if (!Boolean.getBoolean("capsulearena.tests.enabled") || before != null) return;
        String scenario = System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "");
        String candidate = null;
        var state = owner.getSyncedAttackFsmState();
        if (scenario.equals("runtime_input_funnel") && snapshot.type() == 8
                && !snapshot.funnelAccepted() && snapshot.warningAlpha() > 128) {
            candidate = "funnel-request-warning";
        } else if (scenario.equals("runtime_input_specials")
                && state == AttackState.SPECIAL_MAP_WEAPON_COMBO) {
            mapOwner = owner.getId();
            candidate = "map-combo-hidden";
        } else if (scenario.equals("runtime_input_specials")
                && owner.getId() == mapOwner && state == AttackState.IDLE) {
            candidate = "map-release-visible";
        } else if (scenario.equals("runtime_input_server_rush")
                && state == AttackState.SPECIAL_RUSH_COMBO) {
            rushOwner = owner.getId();
            candidate = "rush-combo-hidden";
        } else if (scenario.equals("runtime_input_server_rush")
                && owner.getId() == rushOwner && state == AttackState.IDLE) {
            candidate = "rush-release-visible";
        }
        if (candidate == null || CAPTURED.contains(candidate)) return;
        label = candidate;
        pending = new JsonObject();
        pending.addProperty("label", label);
        pending.addProperty("scenario", scenario);
        pending.addProperty("unit", owner.getUnitId());
        pending.addProperty("attackState", state.name());
        pending.addProperty("visible", visible);
        pending.addProperty("cameraInputEnabled", owner.isSourceCameraInputEnabled());
        pending.addProperty("framebufferWidth", Minecraft.getInstance().getWindow().getWidth());
        pending.addProperty("framebufferHeight", Minecraft.getInstance().getWindow().getHeight());
        pending.add("weaponCursor", new GsonBuilder().create().toJsonTree(snapshot));
        graphics.flush();
        before = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    public static void after(GuiGraphics graphics) {
        if (before == null) return;
        graphics.flush();
        try (var after = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            int changed = 0;
            for (int y = 0; y < after.getHeight(); y++) for (int x = 0; x < after.getWidth(); x++)
                if ((after.getPixelRGBA(x, y) & 0xFFFFFF) != (before.getPixelRGBA(x, y) & 0xFFFFFF))
                    changed++;
            boolean expectedVisible = !label.endsWith("-hidden");
            boolean passed = pending.get("visible").getAsBoolean() == expectedVisible
                    && (expectedVisible ? changed > 0 : changed == 0);
            if (!passed) failures++;
            pending.addProperty("changedPixels", changed);
            pending.addProperty("passed", passed);
            var directory = Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            String name = "cursor-feedback-" + label + "-" + UUID.randomUUID();
            var a = directory.resolve(name + "-before.png");
            var b = directory.resolve(name + "-after.png");
            before.writeToFile(a);
            after.writeToFile(b);
            pending.addProperty("before", a.getFileName().toString());
            pending.addProperty("after", b.getFileName().toString());
            pending.addProperty("beforeSha256", sha(a));
            pending.addProperty("afterSha256", sha(b));
            Files.writeString(directory.resolve(name + ".json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(pending) + "\n");
            CapsuleArena.LOGGER.info("[Arena cursor feedback framebuffer] {}", pending);
            CAPTURED.add(label);
        } catch (Exception error) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena cursor feedback framebuffer] capture failed", error);
        } finally {
            before.close();
            before = null;
            pending = null;
        }
    }

    private static String sha(java.nio.file.Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }
    public static boolean captured(String key) { return CAPTURED.contains(key); }
    public static int failures() { return failures; }
    public static void resetForScenario() {
        if (before != null) before.close();
        before = null; pending = null; label = null;
        CAPTURED.clear(); failures = 0; mapOwner = rushOwner = -1;
    }
}
