package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.hud.ArenaSourceDialogScreen;
import dev.capsulearena.hud.SourceUiLibrary;
import dev.capsulearena.hud.SourceUiPanel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/** Actual main framebuffer gate for the source-sprite canvas, not room/catalog or original UI parity.
 * Input is injected into Screen callbacks, never hardware or native mouse callbacks.
 */
public final class ArenaSourceUiClientTest implements ArenaSourceDialogScreen.FrameObserver {
    public static final String SCENARIO = "runtime_render_source_dialogs";
    private static final String[] DIALOGS = {"0399", "0547", "0556", "0618", "1338", "1339", "1340", "1341"};
    private static final int[][] SIZES = {{1280, 720, 2}, {1280, 960, 3}, {1600, 720, 3}};
    private static final ArenaSourceUiClientTest INSTANCE = new ArenaSourceUiClientTest();
    private static final Map<String, NativeImage> TEXTURES = new HashMap<>();
    private static final List<JsonObject> CAPTURES = new ArrayList<>();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static int caseIndex, waitTicks, failures, oldWidth, oldHeight, oldScale;
    private static boolean saved, restored, requested, done, displayRestoreRequested;
    private static NativeImage before;
    private static ArenaSourceDialogScreen screen;
    private static Path output;
    private static int activations;
    private static String activated = "";
    private static final List<Case> CASES = cases();
    private record Case(String dialog, int viewport, String state) {}

    private static List<Case> cases() {
        var cases = new ArrayList<Case>();
        for (int v = 0; v < SIZES.length; v++) for (String id : DIALOGS) cases.add(new Case(id, v, "idle"));
        for (String state : List.of("hover", "press", "release")) cases.add(new Case("0547", 2, state));
        return List.copyOf(cases);
    }
    public static void resetForBatch() {
        cleanup(); CAPTURES.clear(); ARTIFACTS.clear(); caseIndex = waitTicks = failures = activations = 0;
        activated = ""; requested = done = saved = restored = displayRestoreRequested = false; output = null;
    }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (done) return failures;
        try {
            if (!saved) {
                if (mc.screen != null || mc.getOverlay() != null) return null;
                oldWidth = mc.getWindow().getScreenWidth(); oldHeight = mc.getWindow().getScreenHeight();
                oldScale = mc.options.guiScale().get(); saved = true;
                output = Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath()
                        .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/source-ui-") + UUID.randomUUID()); Files.createDirectories(output);
                arrange(); return null;
            }
            if (++waitTicks > 100) throw new IllegalStateException("source UI case timed out " + caseIndex);
            if (caseIndex >= CASES.size()) {
                if (mc.screen == null && mc.getWindow().getScreenWidth() == oldWidth
                        && mc.getWindow().getScreenHeight() == oldHeight && mc.options.guiScale().get() == oldScale) {
                    restored = true; return finish();
                }
                return null;
            }
            if (CAPTURES.size() > caseIndex) {
                if (!CAPTURES.get(caseIndex).get("passed").getAsBoolean()) {
                    failures++; caseIndex = CASES.size(); waitTicks = 0; cleanup(); return null;
                }
                caseIndex++; waitTicks = 0;
                if (caseIndex == CASES.size()) cleanup(); else arrange();
                return null;
            }
            var size = SIZES[CASES.get(caseIndex).viewport];
            if (waitTicks >= 3 && mc.screen == screen && mc.getWindow().getWidth() == size[0]
                    && mc.getWindow().getHeight() == size[1] && mc.options.guiScale().get() == size[2]) requested = true;
            return null;
        } catch (Throwable error) {
            failures++; CapsuleArena.LOGGER.error("[ArenaSourceUiClientTest] failed case={}", caseIndex, error);
            boolean alreadyRestoring = caseIndex >= CASES.size();
            caseIndex = CASES.size(); waitTicks = 0; cleanup();
            return alreadyRestoring ? finish() : null;
        }
    }
    private static void arrange() {
        var mc = Minecraft.getInstance(); var c = CASES.get(caseIndex); var size = SIZES[c.viewport];
        mc.setScreen(null); mc.options.guiScale().set(size[2]); mc.getWindow().setWindowed(size[0], size[1]); mc.resizeDisplay();
        screen = new ArenaSourceDialogScreen(c.dialog, name -> { activated = name; activations++; }); mc.setScreen(screen);
        if (c.dialog.equals("0547")) {
            // Fixture mask, NOT a recovered source room-state binding. Those three controls overlap.
            screen.panel().setVisible("ReadyBtn", false); screen.panel().setVisible("CancelBtn", false);
            screen.panel().setVisible("StartBtn", true); screen.panel().setEnabled("StartBtn", true);
        }
        if (!c.state.equals("idle")) {
            var w = screen.panel().dialog().widget("StartBtn"); var root = screen.panel().dialog().root();
            var v = SourceUiPanel.fit(mc.getWindow().getWidth()/mc.getWindow().getGuiScale(), mc.getWindow().getHeight()/mc.getWindow().getGuiScale());
            double x = v.x() + (root.x() + w.x() + w.width()/2.0)*v.scale();
            double y = v.y() + (root.y() + w.y() + w.height()/2.0)*v.scale();
            x *= mc.getWindow().getGuiScaledWidth()/v.width(); y *= mc.getWindow().getGuiScaledHeight()/v.height();
            screen.mouseMoved(x,y);
            if (!c.state.equals("hover") && !screen.mouseClicked(x,y,0)) throw new IllegalStateException("press not consumed");
            if (c.state.equals("release") && (!screen.mouseReleased(x,y,0) || activations != 1 || !activated.equals("StartBtn")))
                throw new IllegalStateException("matching release did not activate source button once");
            if (!c.state.equals("release") && activations != 0) throw new IllegalStateException("premature button activation");
        }
        requested = false; screen.setFrameObserver(INSTANCE);
    }
    @Override public void beforeDraw(ArenaSourceDialogScreen current) {
        if (requested && current == screen && before == null)
            before = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    @Override public void afterDraw(ArenaSourceDialogScreen current) {
        if (before == null || current != screen) return;
        requested = false; NativeImage start = before; before = null;
        try (start; var after = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            CAPTURES.add(inspect(start, after));
        } catch (Throwable error) {
            var result = new JsonObject(); result.addProperty("passed", false); result.addProperty("failure", error.toString());
            CAPTURES.add(result); CapsuleArena.LOGGER.error("[ArenaSourceUiClientTest] capture failed", error);
        }
    }
    /** Shared actual-framebuffer composition oracle. No native/original-pixel claim. */
    public static JsonObject compareFramebuffers(NativeImage start, NativeImage after, ArenaSourceDialogScreen current) throws Exception {
        var mc = Minecraft.getInstance();
        var viewport = SourceUiPanel.fit(mc.getWindow().getWidth()/mc.getWindow().getGuiScale(), mc.getWindow().getHeight()/mc.getWindow().getGuiScale());
        return compareFramebuffers(start,after,current.lastDraws(),viewport);
    }
    public static JsonObject compareFramebuffers(NativeImage start, NativeImage after,
            java.util.List<SourceUiPanel.Draw> draws,SourceUiPanel.Viewport viewport) throws Exception {
        var mc=Minecraft.getInstance();
        double guiScale = mc.getWindow().getGuiScale(); int samples = 0, covered = 0, changed = 0, mismatches = 0, maxError = 0;
        int firstX = -1, firstY = -1;
        for (int y = 1; y < after.getHeight(); y += 2) for (int x = 1; x < after.getWidth(); x += 2) {
            double gx = (x+.5)/guiScale, gy = (y+.5)/guiScale;
            double sx = viewport.sourceX(gx), sy = viewport.sourceY(gy);
            int base = start.getPixelRGBA(x,y), actual = after.getPixelRGBA(x,y);
            double[] expected = {base & 255, (base >>> 8) & 255, (base >>> 16) & 255}; boolean painted = false, edge = false;
            if (viewport.contains(gx,gy)) for (var d : draws) {
                if (sx < d.x() || sy < d.y() || sx >= d.x()+d.width() || sy >= d.y()+d.height()) continue;
                // Exclude rasterization/nearest-texel ties, not an RGB tolerance for missing art.
                if (Math.min(Math.min(sx-d.x(), d.x()+d.width()-sx), Math.min(sy-d.y(), d.y()+d.height()-sy))*viewport.scale()*guiScale < 1) { edge = true; break; }
                var texture = image(d.texture());
                double tx = (d.u0()+(sx-d.x())/d.width()*(d.u1()-d.u0()))*texture.getWidth();
                double ty = (d.v0()+(sy-d.y())/d.height()*(d.v1()-d.v0()))*texture.getHeight();
                if (Math.abs(tx-Math.rint(tx)) < .02 || Math.abs(ty-Math.rint(ty)) < .02) { edge = true; break; }
                int px = Math.floorMod((int)Math.floor(tx), texture.getWidth()), py = Math.floorMod((int)Math.floor(ty), texture.getHeight());
                int texel = texture.getPixelRGBA(px,py), color = d.argb();
                double alpha = ((texel >>> 24) & 255)/255.0*((color >>> 24) & 255)/255.0;
                int[] tint = {(color >>> 16)&255, (color >>> 8)&255, color&255};
                for (int channel=0;channel<3;channel++) expected[channel] = ((texel >>> (channel*8))&255)*tint[channel]/255.0*alpha + expected[channel]*(1-alpha);
                if (alpha > 0) painted = true;
            }
            if (edge) continue; samples++; if (painted) covered++; if ((base&0xFFFFFF)!=(actual&0xFFFFFF)) changed++;
            int error = 0; for (int channel=0;channel<3;channel++) error = Math.max(error, (int)Math.round(Math.abs(expected[channel]-((actual >>> (channel*8))&255))));
            maxError = Math.max(maxError,error); if (error > 4) { mismatches++; if (firstX < 0) {firstX=x;firstY=y;} }
        }
        var result = new JsonObject(); result.addProperty("framebufferWidth",after.getWidth()); result.addProperty("framebufferHeight",after.getHeight());
        result.addProperty("guiWidth",mc.getWindow().getGuiScaledWidth()); result.addProperty("guiHeight",mc.getWindow().getGuiScaledHeight()); result.addProperty("guiScale",guiScale);
        result.addProperty("drawCount",draws.size()); result.addProperty("sampleCount",samples); result.addProperty("coveredSamples",covered);
        result.addProperty("changedSamples",changed); result.addProperty("mismatches",mismatches); result.addProperty("maxRgbError",maxError);
        result.addProperty("sampleStridePixels",2); result.addProperty("maximumAcceptedRgbError",4); result.addProperty("minimumCoveredAndChangedSamples",128);
        result.addProperty("firstMismatchX",firstX); result.addProperty("firstMismatchY",firstY);
        result.addProperty("passed",covered>=128 && changed>=128 && mismatches==0);
        var gson = new GsonBuilder().setPrettyPrinting().create(); result.add("draws",gson.toJsonTree(draws));
        return result;
    }
    private static JsonObject inspect(NativeImage start, NativeImage after) throws Exception {
        var c = CASES.get(caseIndex); var draws = screen.lastDraws();
        var result = compareFramebuffers(start,after,screen);
        int expectedPack = c.state.equals("press") ? 2 : c.state.equals("idle") ? 0 : 1;
        boolean button = !c.dialog.equals("0547") || draws.stream().anyMatch(d -> d.widget().equals("StartBtn") && d.pack()==expectedPack);
        result.addProperty("dialog", c.dialog); result.addProperty("state",c.state);result.addProperty("viewportIndex",c.viewport);
        result.addProperty("buttonPackPassed",button);result.addProperty("passed",result.get("passed").getAsBoolean() && button);
        Path beforePath = output.resolve(String.format("%02d-%s-%s-before.png",caseIndex,c.dialog,c.state));
        Path afterPath = output.resolve(String.format("%02d-%s-%s-after.png",caseIndex,c.dialog,c.state));
        start.writeToFile(beforePath); after.writeToFile(afterPath); result.add("before",artifact(beforePath)); result.add("after",artifact(afterPath));
        CapsuleArena.LOGGER.info("[ArenaSourceUiClientTest] case={} dialog={} state={} covered={} changed={} mismatches={} maxError={} passed={}",
                caseIndex,c.dialog,c.state,result.get("coveredSamples"),result.get("changedSamples"),result.get("mismatches"),result.get("maxRgbError"),result.get("passed"));
        return result;
    }
    private static NativeImage image(String resource) throws Exception {
        var cached = TEXTURES.get(resource); if (cached != null) return cached;
        try (var stream = Minecraft.getInstance().getResourceManager().open(ResourceLocation.parse(resource))) {
            var image = NativeImage.read(stream); TEXTURES.put(resource,image); return image;
        }
    }
    private static JsonObject artifact(Path path) throws Exception {
        var root = Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();
        var result = new JsonObject(); result.addProperty("path",root.relativize(path).toString().replace('\\','/'));
        result.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        return result;
    }
    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (screen != null) {
            if (mc.screen == screen) mc.setScreen(null); else screen.removed();
            if (!screen.panel().isClosed() || !screen.panel().pressed().isEmpty()) failures++;
            screen = null;
        }
        if (before != null) {before.close();before=null;} requested = false;
        TEXTURES.values().forEach(NativeImage::close); TEXTURES.clear();
        if (saved && !displayRestoreRequested) {
            displayRestoreRequested = true;
            mc.options.guiScale().set(oldScale); mc.getWindow().setWindowed(oldWidth,oldHeight); mc.resizeDisplay();
        }
    }
    private static int finish() {
        done = true;
        try {
            var result = new JsonObject(); result.addProperty("schemaVersion",1); result.addProperty("scenario",SCENARIO);
            result.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            result.addProperty("claimStatus","actual-client-source-sprite-canvas-only-original-ui-and-public-entry-open");
            result.addProperty("inputScope","direct-Screen-callbacks-no-native-or-hardware-input");
            result.addProperty("roomVisibilityScope","test-fixture-mask-not-source-room-state-binding");
            result.addProperty("expectedCaptureCount",CASES.size()); result.addProperty("captureCount",CAPTURES.size());
            result.addProperty("displayRestored",restored); result.addProperty("buttonActivations",activations);
            result.addProperty("originalParityPassed",false); result.addProperty("publicMenuComplete",false);
            result.addProperty("passed",failures==0 && restored && CAPTURES.size()==CASES.size() && activations==1);
            JsonArray captures = new JsonArray(); CAPTURES.forEach(captures::add); result.add("captures",captures);
            var root = Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();
            JsonArray inputs = new JsonArray();
            for (String path : List.of("src/main/java/dev/capsulearena/test/ArenaSourceUiClientTest.java","src/main/java/dev/capsulearena/client/hud/ArenaSourceDialogScreen.java",
                    "src/main/java/dev/capsulearena/hud/SourceUiPanel.java","src/main/java/dev/capsulearena/hud/SourceUiLibrary.java",("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-ui.json"),
                    "src/main/java/dev/capsulearena/client/ArenaShaders.java",("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_source_ui.json"),
                    ("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_target_reticle.vsh"),("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.fsh"),
                    (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"source-ui.json"))) inputs.add(artifact(root.resolve(path)));
            try(var textures = Files.list(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/source-ui")))) {
                for(var path : textures.sorted().toList()) inputs.add(artifact(path));
            }
            result.add("inputs",inputs);
            Path receipt = output.resolve("receipt.json"); Files.writeString(receipt,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n",StandardCharsets.UTF_8);
            ARTIFACTS.add(artifact(receipt));
            // Latest pointer is replaceable; the versioned receipt/images above remain immutable.
            result.add("sealedReceipt",artifact(receipt));
            Files.writeString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"source-ui-client.json")),new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n",StandardCharsets.UTF_8);
            if (!result.get("passed").getAsBoolean() && failures==0) failures++;
        } catch (Throwable error) { failures++; CapsuleArena.LOGGER.error("[ArenaSourceUiClientTest] cannot seal receipt",error); }
        return failures;
    }
}
