package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.render.SourceTerrainDecalRuntime;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Actual-client terrain-decal regression.  This is deliberately separate from
 * GameTest: the assertions below are made around the production renderer and
 * the real framebuffer, after the carrier has left the world.
 */
public final class ArenaTerrainDecalClientTest {
    public static final String SCENARIO = "runtime_render_terrain_decal_lifecycle";
    private static final int MAX_TICKS = 220;
    private static final int MAX_FRAMES = 110;
    private static final int MIN_VISIBLE_FRAMES = 3;
    private static int ticks;
    private static int projectileId = -1;
    private static boolean prepared;
    private static boolean observed;
    private static boolean carrierRemoved;
    private static boolean postRemovalObserved;
    private static boolean terminalObserved;
    private static boolean depthWriteObserved;
    private static boolean depthWriteViolation;
    private static boolean visualProbeLogged;
    private static int carrierVisibleFrames, postCarrierVisibleFrames, terminalZeroFrames;
    private static int failures;
    private static String failure = "";
    private static Path output;
    private static NativeImage before;
    private static final List<Frame> frames = new ArrayList<>();

    private ArenaTerrainDecalClientTest() {}

    public static void resetForBatch() {
        if (before != null) { before.close(); before = null; }
        ticks = 0; projectileId = -1; prepared = false; observed = false;
        carrierRemoved = false; postRemovalObserved = false; terminalObserved = false;
        depthWriteObserved = false; depthWriteViolation = false; failures = 0;
        visualProbeLogged = false; failure = ""; output = null; frames.clear();
        carrierVisibleFrames = postCarrierVisibleFrames = terminalZeroFrames = 0;
    }

    private static Path projectRoot() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return null;
        ticks++;
        if (ticks > MAX_TICKS) {
            fail("terrain decal scenario timed out");
            return finish();
        }
        if (!prepared) {
            prepared = true;
            try {
                output = projectRoot().resolve(("run/"+ContentIdentity.researchPrefix()+"tests"))
                        .resolve("terrain-decal-" + UUID.randomUUID());
                Files.createDirectories(output);
            } catch (IOException e) {
                fail("cannot create terrain-decal evidence directory: " + e.getMessage());
                return finish();
            }
            var request = new BareMetalCombatFixturePayload("10001", "terrain_decal");
            PacketDistributor.sendToServer(request);
            return null;
        }
        if (projectileId < 0) {
            for (var p : mc.level.entitiesForRendering()) {
                if (p instanceof ArenaProjectileEntity projectile
                        && projectile.hasSourceRayTerrainContact()) {
                    projectileId = projectile.getId();
                    break;
                }
            }
            if (projectileId < 0) return null;
        }
        // Fixed deterministic camera: the source decal lands eight blocks in
        // front of the mounted fixture and below the third-person eye. A
        // downward pitch is part of this client-render fixture, not gameplay
        // input, and keeps the actual framebuffer gate aimed at the contact.
        if (mc.player.getVehicle() != null) {
            mc.player.setXRot(25.0f);
            mc.player.getVehicle().setXRot(25.0f);
        }
        var active = SourceTerrainDecalRuntime.active();
        if (!active.isEmpty()) observed = true;
        if (mc.level.getEntity(projectileId) == null) carrierRemoved = true;
        if (carrierRemoved && !active.isEmpty()) postRemovalObserved = true;
        if (carrierRemoved && active.isEmpty() && observed) terminalObserved = true;
        if (terminalObserved && terminalZeroFrames >= 2) return finish();
        return null;
    }

    /** Called before the independent terrain scene object is submitted. */
    public static void beforeRender() {
        if (!prepared || projectileId < 0 || before != null || frames.size() >= MAX_FRAMES) return;
        before = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    /** Called after the production renderer has flushed the independent decal. */
    public static void afterRender(Camera camera, float partialTick) {
        if (before == null || frames.size() >= MAX_FRAMES) return;
        NativeImage captured = before;
        before = null;
        Minecraft mc = Minecraft.getInstance();
        try (captured; NativeImage after = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int width = after.getWidth();
            int height = after.getHeight();
            if (captured.getWidth() != width || captured.getHeight() != height) {
                fail("framebuffer dimensions changed during one terrain-decal render");
                return;
            }
            int changed = 0;
            int minX = width, minY = height, maxX = -1, maxY = -1;
            int index = frames.size();
            String stem = String.format("frame-%03d", index);
            Path beforePath = output.resolve(stem + "-before.png");
            Path afterPath = output.resolve(stem + "-after.png");
            Path diffPath = output.resolve(stem + "-diff.png");
            try (NativeImage diff = new NativeImage(width, height, true)) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        boolean different = captured.getPixelRGBA(x, y) != after.getPixelRGBA(x, y);
                        diff.setPixelRGBA(x, y, different ? 0xffffffff : 0xff000000);
                        if (!different) continue;
                        changed++;
                        minX = Math.min(minX, x); minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
                    }
                }
                captured.writeToFile(beforePath);
                after.writeToFile(afterPath);
                diff.writeToFile(diffPath);
            }
            var draws = SourceTerrainDecalRuntime.lastDraws();
            boolean submitted = draws.stream().anyMatch(SourceTerrainDecalRuntime.Draw::submitted);
            double alpha = draws.stream().mapToDouble(SourceTerrainDecalRuntime.Draw::alpha)
                    .max().orElse(0.0);
            if (!visualProbeLogged && !draws.isEmpty()) {
                visualProbeLogged = true;
                var d = draws.getFirst().decal();
                CapsuleArena.LOGGER.info("[Arena terrain decal client] visual-probe center={} camera={} look={} alpha={} submitted={}",
                        d.center(), camera.getPosition(), camera.getLookVector(), alpha, submitted);
            }
            boolean carrier = mc.level.getEntity(projectileId) != null;
            if (draws.size()>1 || draws.stream().anyMatch(d->d.decal().producerId()!=projectileId))
                fail("terrain fixture has duplicate or foreign independent scene submissions");
            if (submitted && changed > 0) {
                if (carrier) carrierVisibleFrames++; else postCarrierVisibleFrames++;
            }
            if (terminalObserved) {
                if (submitted || !draws.isEmpty() || changed != 0) fail("terrain decal reappeared after terminal cleanup");
                else terminalZeroFrames++;
            }
            if (submitted && changed > 0) observed = true;
            if (!carrier && submitted) postRemovalObserved = true;
            if (submitted && !depthWriteObserved) {
                // The RenderType observer is called by the actual GPU pass; a
                // missing observation is kept distinct from a positive result.
            }
            frames.add(new Frame(index, ticks, carrier, draws.size(), submitted, alpha, changed,
                    changed == 0 ? 0 : minX, changed == 0 ? 0 : minY,
                    changed == 0 ? 0 : maxX - minX + 1,
                    changed == 0 ? 0 : maxY - minY + 1,
                    relative(beforePath), relative(afterPath), relative(diffPath),
                    sha256(beforePath), sha256(afterPath), sha256(diffPath)));
        } catch (Throwable t) {
            fail("terrain-decal framebuffer capture failed: " + t.getClass().getSimpleName()
                    + ": " + t.getMessage());
        }
    }

    /** Called by the terrain RenderType on the actual render thread. */
    public static void observeGpuDepthWrite(boolean enabled) {
        depthWriteObserved = true;
        if (enabled) depthWriteViolation = true;
    }

    private static String relative(Path path) {
        return projectRoot().relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static String sha256(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(path)));
    }

    private static void fail(String message) {
        if (failure.isBlank()) failure = message;
        failures++;
        CapsuleArena.LOGGER.error("[Arena terrain decal client] {}", message);
    }

    private static Integer finish() {
        if (before != null) { before.close(); before = null; }
        if (failure.isBlank()) {
            if (!observed) fail("no terrain decal draw reached the actual framebuffer");
            else if (frames.stream().noneMatch(frame -> frame.changedPixels() > 0))
                fail("terrain decal never changed the actual framebuffer pixels");
            else if (!carrierRemoved) fail("terrain carrier was not removed during capture");
            else if (carrierVisibleFrames<1 || postCarrierVisibleFrames<MIN_VISIBLE_FRAMES)
                fail("missing actual pixel coverage before and after carrier removal");
            else if (!postRemovalObserved) fail("decal did not outlive its projectile carrier");
            else if (!depthWriteObserved) fail("actual terrain RenderType never reported GPU depth mask");
            else if (depthWriteViolation) fail("terrain decal wrote depth in the actual GPU pass");
            else if (!terminalObserved) fail("terrain decal did not reach a terminal cleanup state");
        }
        Result result = new Result(1, SCENARIO, Instant.now().toString(), failure.isBlank(), failure,
                projectileId, observed, carrierRemoved, postRemovalObserved, terminalObserved,
                depthWriteObserved, depthWriteViolation, frames.size(),carrierVisibleFrames,
                postCarrierVisibleFrames,terminalZeroFrames,List.copyOf(frames));
        try {
            Files.writeString(projectRoot().resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"terrain-decal-client.json")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + System.lineSeparator());
        } catch (IOException e) {
            fail("cannot persist terrain-decal receipt: " + e.getMessage());
        }
        CapsuleArena.LOGGER.info("[Arena terrain decal client] frames={} observed={} carrierRemoved={} postRemoval={} terminal={} depthObserved={} depthViolation={} passed={}",
                frames.size(), observed, carrierRemoved, postRemovalObserved, terminalObserved,
                depthWriteObserved, depthWriteViolation, failure.isBlank());
        return failures == 0 ? 0 : failures;
    }

    public record Frame(int index, int clientTicks, boolean carrierPresent, int activeDecals,
                        boolean submitted, double alpha, int changedPixels, int boundsX, int boundsY,
                        int boundsWidth, int boundsHeight, String beforePath, String afterPath,
                        String diffPath, String beforeSha256, String afterSha256, String diffSha256) {}

    public record Result(int schemaVersion, String scenario, String capturedAtUtc, boolean passed,
                         String failure, int projectileId, boolean observed, boolean carrierRemoved,
                         boolean postRemovalObserved, boolean terminalObserved, boolean depthWriteObserved,
                         boolean depthWriteViolation, int frameCount,int carrierVisibleFrames,
                         int postCarrierVisibleFrames,int terminalZeroFrames,List<Frame> frames) {}
}
