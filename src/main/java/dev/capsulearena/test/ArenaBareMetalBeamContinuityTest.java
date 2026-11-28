package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import net.minecraft.client.Camera;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Physical key-2 trace with actual per-world-frame framebuffer effect isolation. */
public final class ArenaBareMetalBeamContinuityTest {
    public static final String SCENARIO = "runtime_render_unit10001_beam_no_flicker";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MINIMUM_CHANGED_PIXELS = 8;
    private static final int MAXIMUM_CAPTURE_FRAMES = 64;
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int beamEntityId = -1;
    private static int sampledMuzzleEffectId = -1;
    private static int retiredEffectFrame = -1;
    private static int lastRenderFrames;
    private static int sampledTicks;
    private static long lastWorldRenderFrames;
    private static long sampledRenderFrames;
    private static Vec3 stableEndpoint;
    private static NativeImage beforeEffectsImage;
    private static boolean framebufferCaptureInProgress;
    private static volatile String framebufferFailure = "";
    private static String framebufferEvidencePath = "";
    private static int visibleFramebufferFrames;
    private static int terminalZeroFramebufferFrames;
    private static int minimumVisibleChangedPixels;
    private static int strongFramebufferFrames;
    private static int subThresholdFadeFrames;
    private static int minimumStrongChangedPixels;
    private static long firstTerminalZeroWorldFrame = -1;
    private static Path framebufferOutputDirectory;
    private static final List<FramebufferFrame> framebufferFrames = new ArrayList<>();
    private static java.util.concurrent.CompletableFuture<Void> inputModeFence;
    private static volatile net.minecraft.world.level.GameType originalMode;
    private static UUID modeOwner;
    private static volatile boolean modeOwned;
    private static UUID stableMount;
    private static int stableMountTicks;
    private static BoundedFrameArchive<FramePair> frameArchive;
    private static java.util.concurrent.CompletableFuture<Void> frameDrain;
    private static boolean closingFrames;
    private static int submittedFrames;
    private static final List<BoundedFrameArchive.Frame> archivedFrames=new ArrayList<>();

    private ArenaBareMetalBeamContinuityTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        if(closingFrames)return finish();
        stageTicks++;
        if (stageTicks > 240) {
            var actor=currentMachine();
            fail("stage timed out: " + stage + " mode="+minecraft.gameMode.getPlayerMode()
                    +" selected="+minecraft.player.getInventory().selected
                    +" sourceSlot="+(actor==null?-1:actor.getWeaponSlot())+" screen="+minecraft.screen);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                // A reused recording world may be in spectator mode, whose
                // vanilla hotbar is not the mounted gameplay input route.
                if(inputModeFence==null){
                    modeOwner=minecraft.player.getUUID();
                    inputModeFence=new java.util.concurrent.CompletableFuture<>();
                    minecraft.getSingleplayerServer().execute(()->{
                        try{
                            var player=minecraft.getSingleplayerServer().getPlayerList().getPlayer(modeOwner);
                            if(player==null)throw new IllegalStateException("beam fixture pilot unavailable");
                            originalMode=player.gameMode.getGameModeForPlayer();modeOwned=true;
                            CapsuleArena.LOGGER.info("[Arena beam fixture input] originalMode={} arrangedMode=survival",originalMode.getName());
                            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                            inputModeFence.complete(null);
                        }catch(Throwable error){inputModeFence.completeExceptionally(error);}
                    });
                    yield null;
                }
                if(!inputModeFence.isDone())yield null;
                if(inputModeFence.isCompletedExceptionally()){
                    fail("normal gameplay input mode setup failed");yield finish();
                }
                if(minecraft.gameMode.getPlayerMode()!=net.minecraft.world.level.GameType.SURVIVAL)yield null;
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("10001", "beam_rifle"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if(entity==null||!"10001".equals(entity.getUnitId())){
                    stableMount=null;stableMountTicks=0;yield null;
                }
                if(!entity.getUUID().equals(stableMount)){
                    stableMount=entity.getUUID();stableMountTicks=1;
                }else stableMountTicks++;
                if (stableMountTicks>=12) {
                    pressOriginalKey2();
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 1) advance(Stage.ARM_INPUT);
                yield null;
            }
            case ARM_INPUT -> {
                if (stageTicks >= 20) {
                    ArenaRuntimeTests.pressPrimaryAttack();
                    advance(Stage.WAIT_BEAM);
                }
                yield null;
            }
            case WAIT_BEAM -> waitForBeam();
            case SAMPLE -> sampleBeam();
            case WAIT_REMOVAL -> waitForRemoval();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForBeam() {
        List<ArenaProjectileEntity> beams = currentBeams();
        if (!beams.isEmpty()) {
            ArenaProjectileEntity beam = beams.getFirst();
            beamEntityId = beam.getId();
            stableEndpoint = beam.getBeamEnd();
            lastRenderFrames = beam.getClientRenderedFrames();
            if (beam.getSourceWeaponId() != 41002
                    || beam.getHitType() != WeaponHitType.BEAM_ENERGY
                    || beam.getDeliveryKind() != WeaponDeliveryKind.BEAM) {
                fail("beam entity lost source weapon/hit/delivery identity");
                return finish();
            }
            UnitEntity owner = currentMachine();
            if (owner == null || !owner.getLastWeaponSoundId().equals((ContentIdentity.root()+".sfx.0126"))
                    || owner.getWeaponSoundSequence() < 1) {
                return null;
            }
            var muzzle = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                    .getEffect(beam.getClientMuzzleEffectId());
            if (muzzle == null || !muzzle.def.sourcePath.endsWith("0044.zfx")) return null;
            var impact = dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                    .getEffect(beam.getClientImpactEffectId());
            if (impact == null || !impact.def.sourcePath.endsWith("0027.zfx")) return null;
            if (!(Minecraft.getInstance().level.getEntity(beam.getImpactTargetId())
                    instanceof UnitEntity target) || target.getHitReactionSequence() < 1) return null;
            if (target.getLastHitWeaponId() != 41002
                    || target.getLastHitType() != WeaponHitType.BEAM_ENERGY
                    || target.getLastHurtTypeRaw() != 0
                    || target.getLastUnitHurtState() != SourceUnitHurtState.NORMAL
                    || target.getLastStunAppliedRaw() != 0
                    || target.getSyncedAttackFsmState() == AttackState.HURT_FLINCH
                    || target.getSourceReactionSequence() != 0
                    || !target.getLastImpactEffectPath().equals("Fxrs\\0027.zfx")) {
                fail("beam target lost source hit material/hurt/impact reaction fields");
                return finish();
            }
            lastWorldRenderFrames = dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
            sampledMuzzleEffectId=beam.getClientMuzzleEffectId();
            try {
                Path root = projectRoot();
                framebufferOutputDirectory = root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests"))
                        .resolve("beam-framebuffer-" + UUID.randomUUID());
                Files.createDirectories(framebufferOutputDirectory);
            } catch (IOException exception) {
                fail("cannot create framebuffer evidence directory: " + exception);
                return finish();
            }
            advance(Stage.SAMPLE);
        }
        return null;
    }

    private static Integer sampleBeam() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        if (!(minecraft.level.getEntity(beamEntityId) instanceof ArenaProjectileEntity beam)) {
            if (sampledTicks >= 3 && sampledRenderFrames >= 3) {
                // The free-standing 0044 effect owns its own natural tail;
                // removing the projectile is not evidence of effect expiry.
                advance(Stage.WAIT_REMOVAL);
                return null;
            }
            fail("beam disappeared before three actual rendered frames were observed");
            return finish();
        }
        if (beam.getBeamEnd().distanceToSqr(stableEndpoint) > 0.0001) {
            fail("server-authored beam endpoint changed during its visible lifetime");
            return finish();
        }
        int renderFrames = beam.getClientRenderedFrames();
        long worldFrames = dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
        long worldDelta = worldFrames - lastWorldRenderFrames;
        int beamDelta = renderFrames - lastRenderFrames;
        // Minecraft may execute several catch-up ticks without a render between
        // them. Only a real world frame can create a missing-render obligation.
        if (worldDelta > 0 && beamDelta < worldDelta) {
            fail("beam missed actual renderer dispatch: worldFrames=" + worldDelta
                    + " beamFrames=" + beamDelta);
            return finish();
        }
        sampledRenderFrames += worldDelta;
        lastWorldRenderFrames = worldFrames;
        lastRenderFrames = renderFrames;
        sampledTicks++;
        // Retain the check until removal, not just the first three ticks.
        return null;
    }

    private static Integer waitForRemoval() {
        if(ArenaEffectManager.getInstance().getEffect(sampledMuzzleEffectId)==null){
            if(retiredEffectFrame<0)retiredEffectFrame=submittedFrames;
            if(submittedFrames>=retiredEffectFrame+3)advance(Stage.COMPLETE);
        }
        if(submittedFrames>=MAXIMUM_CAPTURE_FRAMES&&stage!=Stage.COMPLETE){
            fail("source effect tail exceeded the bounded complete framebuffer window");return finish();
        }
        return null;
    }

    /** Called after pre-effect world buffers are flushed at AFTER_PARTICLES. */
    public static void beforeWorldEffectsRender() {
        if (!isActive() || (stage != Stage.SAMPLE && stage != Stage.WAIT_REMOVAL) || closingFrames || framebufferCaptureInProgress
                || beforeEffectsImage != null
                || submittedFrames >= MAXIMUM_CAPTURE_FRAMES) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        framebufferCaptureInProgress = true;
        beforeEffectsImage = Screenshot.takeScreenshot(minecraft.getMainRenderTarget());
    }

    /** Draw only this projectile's source 0044 muzzle effect for framebuffer evidence. */
    public static void renderIsolatedBeam(Camera camera, float partialTick) {
        if (!isActive() || (stage != Stage.SAMPLE && stage != Stage.WAIT_REMOVAL) || closingFrames) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(
                sampledMuzzleEffectId);
        if (effect != null && effect.def.sourcePath.endsWith("0044.zfx")) {
            ArenaEffectRenderer.render(List.of(effect), camera, partialTick);
        }
    }

    /** Called immediately after original effects are rendered and flushed in the same world frame. */
    public static void afterWorldEffectsRender() {
        NativeImage before = beforeEffectsImage;
        if (!isActive() || !framebufferCaptureInProgress || before == null) return;
        beforeEffectsImage = null;
        Minecraft minecraft = Minecraft.getInstance();
        NativeImage after=null;
        boolean transferred=false;
        try {
            after=Screenshot.takeScreenshot(minecraft.getMainRenderTarget());
            if (framebufferOutputDirectory == null) {
                framebufferFailure = "framebuffer output directory was not initialized";
                return;
            }
            if (before.getWidth() != after.getWidth()
                    || before.getHeight() != after.getHeight()) {
                framebufferFailure = "framebuffer dimensions changed inside one world frame";
                return;
            }
            int beamRenderFrame = minecraft.level != null
                    && minecraft.level.getEntity(beamEntityId) instanceof ArenaProjectileEntity beam
                    ? beam.getClientRenderedFrames() : -1;
            long worldFrame = dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
            if(frameArchive==null)frameArchive=new BoundedFrameArchive<>(
                    framebufferOutputDirectory.resolve("after-frames.zip"),
                    ArenaBareMetalBeamContinuityTest::encodeFramePair,
                    MAXIMUM_CAPTURE_FRAMES,64,224L*1024*1024,128L*1024*1024);
            var pair=new FramePair(submittedFrames++,worldFrame,beamRenderFrame,before,after);
            transferred=true; // submit owns both images even when refused.
            if(!frameArchive.submit(pair,(long)after.getWidth()*after.getHeight()*8,archivedFrames::add))
                framebufferFailure="bounded framebuffer archive refused a real frame";
        } catch (Throwable throwable) {
            framebufferFailure = "framebuffer sequence capture failed: "
                    + throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        } finally {
            if(!transferred){before.close();if(after!=null)after.close();}
            framebufferCaptureInProgress = false;
        }
    }

    /** Existing bounded worker owns all pixel comparison, encoding and disk IO.
     * Before/after GPU readback remains on the actual render thread. */
    private static byte[] encodeFramePair(FramePair pair) throws Exception {
        int width=pair.after().getWidth(),height=pair.after().getHeight();
        int[] before=pair.before().getPixelsRGBA(),after=pair.after().getPixelsRGBA(),diff=new int[before.length];
        int changed=0,minX=width,minY=height,maxX=-1,maxY=-1;
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            int i=y*width+x;boolean different=before[i]!=after[i];diff[i]=different?0xFFFFFFFF:0xFF000000;
            if(different){changed++;minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);}
        }
        String stem=String.format(java.util.Locale.ROOT,"frame-%03d",pair.index());
        Path beforePath=framebufferOutputDirectory.resolve(stem+"-before.png"),
                afterPath=framebufferOutputDirectory.resolve(stem+"-after.png"),
                diffPath=framebufferOutputDirectory.resolve(stem+"-diff.png");
        byte[] beforePng=LosslessFastPng.encodeRgba(width,height,before),
                afterPng=LosslessFastPng.encodeRgba(width,height,after),
                diffPng=LosslessFastPng.encodeRgba(width,height,diff);
        Files.write(beforePath,beforePng);Files.write(afterPath,afterPng);Files.write(diffPath,diffPng);
        framebufferFrames.add(new FramebufferFrame(pair.index(),pair.worldFrame(),pair.beamFrame(),width,height,changed,
                changed==0?0:minX,changed==0?0:minY,changed==0?0:maxX-minX+1,changed==0?0:maxY-minY+1,
                relative(projectRoot(),beforePath),sha256(beforePath),relative(projectRoot(),afterPath),sha256(afterPath),
                relative(projectRoot(),diffPath),sha256(diffPath)));
        return afterPng;
    }

    private static void persistFramebufferSequence() {
        if (!framebufferEvidencePath.isBlank()) return;
        if (beforeEffectsImage != null) {
            beforeEffectsImage.close();
            beforeEffectsImage = null;
        }
        if (framebufferFrames.size() < 3 && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three actual effect framebuffer frames";
        }
        long previousWorldFrame = -1;
        for (FramebufferFrame frame : framebufferFrames) {
            if (frame.worldFrame() <= previousWorldFrame && framebufferFailure.isBlank()) {
                framebufferFailure = "world framebuffer frame sequence is not strictly increasing";
            }
            previousWorldFrame = frame.worldFrame();
        }
        boolean terminalZeroSuffixStarted = false;
        minimumVisibleChangedPixels = Integer.MAX_VALUE;
        minimumStrongChangedPixels = Integer.MAX_VALUE;
        for (FramebufferFrame frame : framebufferFrames) {
            if (frame.changedPixels() == 0) {
                if (!terminalZeroSuffixStarted) {
                    terminalZeroSuffixStarted = true;
                    firstTerminalZeroWorldFrame = frame.worldFrame();
                }
                terminalZeroFramebufferFrames++;
                continue;
            }
            if (terminalZeroSuffixStarted && framebufferFailure.isBlank()) {
                framebufferFailure = "source effect reappeared after terminal disappearance"
                        + " at captured world frame " + frame.worldFrame();
            }
            if (frame.changedPixels() < MINIMUM_CHANGED_PIXELS) {
                if (strongFramebufferFrames < 3 && framebufferFailure.isBlank())
                    framebufferFailure = "source effect underdraw before three strong frames";
                subThresholdFadeFrames++;
            } else {
                strongFramebufferFrames++;
                minimumStrongChangedPixels = Math.min(minimumStrongChangedPixels, frame.changedPixels());
            }
            visibleFramebufferFrames++;
            minimumVisibleChangedPixels = Math.min(
                    minimumVisibleChangedPixels, frame.changedPixels());
        }
        if (strongFramebufferFrames < 3 && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three strong source-effect framebuffer frames";
        }
        if (terminalZeroFramebufferFrames < 1 && framebufferFailure.isBlank()) {
            framebufferFailure = "did not capture the source-effect terminal disappearance suffix";
        }
        if (minimumVisibleChangedPixels == Integer.MAX_VALUE) {
            minimumVisibleChangedPixels = 0;
        }
        if (minimumStrongChangedPixels == Integer.MAX_VALUE) minimumStrongChangedPixels = 0;
        try {
            Path root = projectRoot();
            Path resultPath = framebufferOutputDirectory.resolve("sequence.json");
            JsonObject json = new JsonObject();
            json.addProperty("schemaVersion", 3);
            json.addProperty("scenario", SCENARIO);
            json.addProperty("capturedAtUtc", Instant.now().toString());
            json.addProperty("unitId", "10001");
            json.addProperty("sourceWeaponId", 41002);
            json.addProperty("beamEntityId", beamEntityId);
            json.addProperty("capturedMuzzleEffectId", sampledMuzzleEffectId);
            json.addProperty("retiredEffectFrame", retiredEffectFrame);
            json.addProperty("muzzleEffectPath", "Fxrs\\0044.zfx");
            json.addProperty("impactEffectPath", "Fxrs\\0027.zfx");
            json.addProperty("captureScope",
                    "isolated-projectile-muzzle-effect-id-0044-excludes-impact-and-global-zfx");
            json.addProperty("minimumChangedPixelsPerFrame", MINIMUM_CHANGED_PIXELS);
            json.addProperty("frameCount", framebufferFrames.size());
            json.addProperty("pixelAnalysisAndPngOnRenderThread", false);
            json.add("archive",GSON.toJsonTree(frameArchive==null?null:frameArchive.snapshot()));
            json.add("archiveFrames",GSON.toJsonTree(archivedFrames));
            json.addProperty("visibleFrameCount", visibleFramebufferFrames);
            json.addProperty("strongFrameCount", strongFramebufferFrames);
            json.addProperty("subThresholdFadeFrameCount", subThresholdFadeFrames);
            json.addProperty("minimumStrongChangedPixels", minimumStrongChangedPixels);
            json.addProperty("terminalZeroFrameCount", terminalZeroFramebufferFrames);
            json.addProperty("minimumVisibleChangedPixels", minimumVisibleChangedPixels);
            json.addProperty("firstTerminalZeroWorldFrame", firstTerminalZeroWorldFrame);
            JsonArray frames = new JsonArray();
            for (FramebufferFrame frame : framebufferFrames) {
                JsonObject item = new JsonObject();
                item.addProperty("captureIndex", frame.captureIndex());
                item.addProperty("worldRenderFrame", frame.worldFrame());
                item.addProperty("beamRenderFrame", frame.beamRenderFrame());
                item.addProperty("framebufferWidth", frame.width());
                item.addProperty("framebufferHeight", frame.height());
                item.addProperty("changedPixels", frame.changedPixels());
                item.addProperty("changedBoundsX", frame.boundsX());
                item.addProperty("changedBoundsY", frame.boundsY());
                item.addProperty("changedBoundsWidth", frame.boundsWidth());
                item.addProperty("changedBoundsHeight", frame.boundsHeight());
                item.addProperty("beforePath", frame.beforePath());
                item.addProperty("beforeSha256", frame.beforeSha256());
                item.addProperty("afterPath", frame.afterPath());
                item.addProperty("afterSha256", frame.afterSha256());
                item.addProperty("diffPath", frame.diffPath());
                item.addProperty("diffSha256", frame.diffSha256());
                frames.add(item);
            }
            json.add("frames", frames);
            json.addProperty("claimStatus",
                    "actual-client-framebuffer-source-zfx-visible-prefix-and-terminal-lifecycle-verified-original-client-pixel-differential-open");
            json.addProperty("passed", framebufferFailure.isBlank());
            json.addProperty("failure", framebufferFailure);
            Files.writeString(resultPath, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            Path currentPath = root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"beam-framebuffer-continuity.json"));
            Files.writeString(currentPath, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            framebufferEvidencePath = relative(root, resultPath);
            if (!framebufferFailure.isBlank()) fail(framebufferFailure);
        } catch (IOException exception) {
            fail("could not persist framebuffer sequence: " + exception);
        }
    }

    private static Path projectRoot() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static String relative(Path root, Path path) {
        return root.relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(path)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static List<ArenaProjectileEntity> currentBeams() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity entity = currentMachine();
        if (minecraft.level == null || entity == null) return List.of();
        return minecraft.level.getEntitiesOfClass(
                ArenaProjectileEntity.class,
                entity.getBoundingBox().inflate(40.0),
                projectile -> projectile.getSourceWeaponId() == 41002);
    }

    private static void pressOriginalKey2() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key2 = minecraft.options.keyHotbarSlots[1];
        if (key2.getKey().getValue() != GLFW.GLFW_KEY_2) {
            fail("registered hotbar slot 2 is not physical key 2");
            return;
        }
        ArenaKeyboardFixture.tapSlot(1);
    }

    /** Batch reset also restores after timeout/exception, not only success. */
    public static void restoreOwnedPlayerMode(net.minecraft.server.level.ServerPlayer player){
        if(modeOwned&&originalMode!=null&&player.getUUID().equals(modeOwner))player.setGameMode(originalMode);
    }
    public static String playerModeCleanupLeak(Minecraft mc){
        if(!modeOwned)return "";
        if(mc.player==null||!mc.player.getUUID().equals(modeOwner)||mc.gameMode==null
                ||mc.gameMode.getPlayerMode()!=originalMode)return "beam fixture retained changed player mode";
        modeOwned=false;return "";
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static boolean isActive() {
        return SCENARIO.equals(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalBeamContinuityTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalBeamContinuityTest] {}", message);
    }

    private static Integer finish() {
        if(!closingFrames){
            closingFrames=true;ArenaRuntimeTests.releasePrimaryAttack();
            if(frameArchive!=null)frameDrain=frameArchive.finish(()->null);
        }
        if(frameDrain!=null){
            if(!frameDrain.isDone()||!frameArchive.terminated())return null;
            if(frameDrain.isCompletedExceptionally()&&framebufferFailure.isBlank())framebufferFailure="frame archive drain failed";
            if(!frameArchive.snapshot().failure().isBlank()&&framebufferFailure.isBlank())
                framebufferFailure=frameArchive.snapshot().failure();
        }
        if (framebufferOutputDirectory!=null && framebufferEvidencePath.isBlank()) {
            persistFramebufferSequence();
        }
        if (failures == 0 && framebufferFrames.size() >= 3
                && framebufferFailure.isBlank()) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalBeamContinuityTest] PASS actual framebuffer visibleFrames={} terminalZeroFrames={} minVisibleChangedPixels={} dispatchFrames={} ticks={} evidence={} scope=source-zfx-visible-phase-continuity-not-original-client-pixel-parity",
                    visibleFramebufferFrames, terminalZeroFramebufferFrames,
                    minimumVisibleChangedPixels, sampledRenderFrames, sampledTicks,
                    framebufferEvidencePath);
        }
        return failures;
    }

    private enum Stage { PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT, WAIT_BEAM, SAMPLE, WAIT_REMOVAL, COMPLETE }

    private record FramePair(int index,long worldFrame,int beamFrame,NativeImage before,NativeImage after) implements AutoCloseable {
        @Override public void close(){try{before.close();}finally{after.close();}}
    }

    private record FramebufferFrame(
            int captureIndex, long worldFrame, int beamRenderFrame,
            int width, int height, int changedPixels,
            int boundsX, int boundsY, int boundsWidth, int boundsHeight,
            String beforePath, String beforeSha256,
            String afterPath, String afterSha256,
            String diffPath, String diffSha256) {}
}
