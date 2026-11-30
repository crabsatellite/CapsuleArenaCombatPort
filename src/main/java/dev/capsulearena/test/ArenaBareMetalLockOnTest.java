package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.hud.ArenaTargetReticleRenderer;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
import dev.capsulearena.hud.ArenaTargetReticlePlan;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Physical lock/aim/release/reacquire, an unlocked off-axis miss, then an aligned hit. */
public final class ArenaBareMetalLockOnTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static boolean projectileObserved;
    private static int missAmmoBefore, missAmmoMinimum;
    private static boolean missedProjectileObserved, offAxisMissPassed;
    private static double missEndpointTargetDistance;
    private static int generation;
    private static final AtomicInteger AUDIO_STARTS = new AtomicInteger();
    private static final java.util.List<JsonObject> ACQUIRED_CHANNELS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final Consumer<PlaySoundSourceEvent> AUDIO_LISTENER = event -> {
        if (event.getSound().getLocation().toString().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.0010"))) {
            AUDIO_STARTS.incrementAndGet();
            var row = new JsonObject();
            row.addProperty("sourceVoice", event.getSound() instanceof dev.capsulearena.client.audio.SourceAcquiredSoundInstance);
            if (event.getSound() instanceof dev.capsulearena.client.audio.SourceAcquiredSoundInstance cue) {
                row.add("sourceEvent", new GsonBuilder().create().toJsonTree(cue.sourceEvent()));
                row.addProperty("handle", cue.handle()); row.addProperty("sampleSlot", cue.sampleSlotIndex());
                row.addProperty("source", cue.getSource().name()); row.addProperty("relative", cue.isRelative());
                row.addProperty("attenuation", cue.getAttenuation().name());
                row.add("channelStart", new GsonBuilder().create().toJsonTree(cue.channelStartObservation()));
            }
            ACQUIRED_CHANNELS.add(row);
        }
    };
    private static boolean listening, finished;
    private static SourceMouseProfile mouseProfile;
    private static final JsonArray CAPTURES = new JsonArray();
    private static String captureLabel;
    private static NativeImage beforeImage;
    private static int acquiredAudio;
    private static final JsonArray SIGHT_OBSERVATIONS = new JsonArray();
    private static JsonObject longSightFrame;
    private static long sightRequestTick;
    private static RenderState baselineRenderState;
    private static JsonObject callerRenderState;
    private static JsonObject drawPolicy;
    private static JsonObject pendingHudPreview;

    private ArenaBareMetalLockOnTest() {}

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 240) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                if (ArenaTargetReticleRenderer.soundRequests() != 0) {
                    fail("previous scenario retained target acquisition cue requests");
                    yield finish();
                }
                AUDIO_STARTS.set(0);
                ACQUIRED_CHANNELS.clear();
                NeoForge.EVENT_BUS.addListener(AUDIO_LISTENER);
                listening = true;
                mouseProfile = SourceMouseProfile.load();
                ArenaMouseInputController.beginDeterministicTest(mouseProfile);
                var fixture = new BareMetalCombatFixturePayload("10001", "homing_missile");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case SELECT_MELEE_BEFORE_LOCK -> selectMeleeBeforeLock();
            case WAIT_LOCK -> waitForLock();
            case SELECT_RIFLE -> selectRifle();
            case AIM, REACQUIRE -> aim();
            case TURN_AWAY -> turnAway();
            case WAIT_OFF_AXIS_MISS -> waitForOffAxisMiss();
            case FIRE_LOCKED -> fireLocked();
            case WAIT_DAMAGE -> waitForDamage();
            case WAIT_CLEAR -> waitForClear();
            case LONG_SIGHT_PREPARE -> prepareLongSight();
            case LONG_SIGHT_WAIT -> waitForLongSight();
            case LONG_SIGHT_BASE -> observeBaseSight();
            case LONG_SIGHT_LOADOUT -> waitForLongSightLoadout();
            case LONG_SIGHT_LOCK -> observeLongSightLock();
            case LONG_SIGHT_RESTORE -> restoreLongSight();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity owner = currentMachine();
        if (owner == null || !"10001".equals(owner.getUnitId())
                || owner.getTestFixtureGeneration() != generation) return null;
        LivingEntity target = owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(128.0),
                        entity -> entity instanceof UnitEntity && entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
        if (target == null) return null;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.player.setYRot(0.0f);
        minecraft.player.setXRot(0.0f);
        owner.setYRot(0.0f);
        owner.setXRot(0.0f);
        if (minecraft.options.keyUse.getKey().getType() != InputConstants.Type.MOUSE
                || minecraft.options.keyUse.getKey().getValue()
                != GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            fail("Minecraft use mapping is not the source held-lock button");
            return finish();
        }
        // The persistent bare-metal world may still be receiving removal of a
        // previous fixture on the client. Do not predict which visible entity
        // the authoritative source lock query will select; consume the synced
        // server result in WAIT_LOCK.
        targetId = -1;
        // A single-scenario saved world may retain the prior rifle selection.
        // Drive physical key 1 and wait for the ordinary server selection path;
        // merely forcing the fixture entity's slot races the rider's hotbar.
        if (minecraft.options.keyHotbarSlots[0].getKey().getValue() != GLFW.GLFW_KEY_1) {
            fail("source melee selection lost physical key 1");
            return finish();
        }
        KeyMapping.click(minecraft.options.keyHotbarSlots[0].getKey());
        advance(Stage.SELECT_MELEE_BEFORE_LOCK);
        return null;
    }

    private static Integer selectMeleeBeforeLock() {
        var minecraft = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || owner.getWeaponSlot() != 0
                || minecraft.player.getInventory().selected != 0 || stageTicks < 10) return null;
        minecraft.options.keyUse.setDown(true);
        advance(Stage.WAIT_LOCK);
        return null;
    }

    private static Integer waitForLock() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getLockedTargetId() < 0
                || !(owner.level().getEntity(owner.getLockedTargetId())
                instanceof LivingEntity target) || !target.isAlive()) return null;
        targetId = target.getId();
        targetHealthBefore = target.getHealth();
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalLockOnTest] authoritative lock owner={} target={}",
                owner.getId(), targetId);
        if (ArenaTargetReticleRenderer.lastDraw() != null) {
            fail("player unit drew unallocated 3D target bracket: " + ArenaTargetReticleRenderer.lastDraw());
            return finish();
        }
        if (owner.getLockedTargetId() == targetId && stageTicks >= 4) {
            if (!captured("tracked")) {
                captureLabel = "tracked";
                return null;
            }
            advance(Stage.SELECT_RIFLE);
        }
        return null;
    }

    private static Integer selectRifle() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key2 = minecraft.options.keyHotbarSlots[1];
        if (key2.getKey().getValue() != GLFW.GLFW_KEY_2) {
            fail("source rifle selection lost physical key 2");
            return finish();
        }
        KeyMapping.click(key2.getKey());
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 1) {
            advance(Stage.AIM);
        }
        return null;
    }

    private static Integer aim() {
        Minecraft mc = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner == null || !(mc.level.getEntity(targetId) instanceof LivingEntity target)) return null;
        if (ArenaTargetReticleRenderer.lastDraw() != null) {
            fail("player unit drew unallocated 3D target bracket during aim: " + ArenaTargetReticleRenderer.lastDraw());
            return finish();
        }
        String label = stage == Stage.AIM ? "acquired" : "reacquired";
        if (owner.getLockedTargetId() == targetId && ArenaWeaponCursorRenderer.lastAcquired()) {
            if (AUDIO_STARTS.get() < (stage == Stage.AIM ? 1 : acquiredAudio + 1)) return null;
            if (!captured(label)) {
                captureLabel = label;
                return null;
            }
            if (stage == Stage.AIM) {
                acquiredAudio = AUDIO_STARTS.get();
                mc.options.keyUse.setDown(false);
                advance(Stage.TURN_AWAY);
            } else {
                // Keep the actual acquired renderer camera; do not force yaw
                // and rely on the old guaranteed-hit lock shortcut.
                advance(Stage.FIRE_LOCKED);
            }
            return null;
        }
        // Closed-loop raw MouseHandler input uses the actual rendered camera,
        // not a forced preview return or a direct reticle mode setter.
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 delta = target.getBoundingBox().getCenter().subtract(camera.getPosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        double denominator = owner.getSourceCameraInputScale() * (mouseProfile.mouseSettingRaw208() * 30.0 + 150.0);
        int dx = (int) Math.round(Math.toRadians(Mth.wrapDegrees(yaw - camera.getYRot())) * denominator * .75);
        int dy = (int) Math.round(Math.toRadians(pitch - camera.getXRot()) * denominator * .75);
        inject(dx, mouseProfile.invertMouseY() ? -dy : dy);
        return null;
    }

    private static Integer turnAway() {
        var owner = currentMachine();
        var draw = ArenaTargetReticleRenderer.lastDraw();
        if (owner == null || owner.getLockedTargetId() >= 0 || draw != null) {
            inject(0, 0);
            return null;
        }
        if (AUDIO_STARTS.get() != acquiredAudio) {
            fail("release/repeated rendering replayed the acquisition cue");
            return finish();
        }
        if (stageTicks < 10) return null;
        var mc = Minecraft.getInstance();
        var target = mc.level.getEntity(targetId) instanceof LivingEntity living ? living : null;
        if (target == null) return null;
        var camera = mc.gameRenderer.getMainCamera();
        var toward = target.getBoundingBox().getCenter().subtract(camera.getPosition()).normalize();
        if (new Vec3(camera.getLookVector()).dot(toward) > .7) {
            // A comfortably off-axis negative sample, driven by actual raw
            // mouse input; a marginal cursor release can reacquire on recoil.
            inject(60, 0);
            return null;
        }
        if (ArenaWeaponCursorRenderer.lastAcquired()) return null;
        ArenaEvidenceCapture.still("reticle-cleared-on-release");
        missAmmoBefore = owner.getSyncedWeaponHudAmmoCurrent(1);
        missAmmoMinimum = missAmmoBefore;
        ArenaRuntimeTests.pressPrimaryAttack(1);
        advance(Stage.WAIT_OFF_AXIS_MISS);
        return null;
    }

    private static Integer waitForOffAxisMiss() {
        var mc = Minecraft.getInstance();
        var owner = currentMachine();
        var target = mc.level.getEntity(targetId) instanceof LivingEntity living ? living : null;
        if (owner == null || target == null) return null;
        inject(0, 0);
        missAmmoMinimum = Math.min(missAmmoMinimum, owner.getSyncedWeaponHudAmmoCurrent(1));
        for (var projectile : owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                owner.getBoundingBox().inflate(40), p -> p.getSourceWeaponId() == 41002)) {
            missedProjectileObserved = true;
            missEndpointTargetDistance = projectile.getBeamEnd().distanceTo(target.getBoundingBox().getCenter());
            if (projectile.getImpactTargetId() == targetId) {
                fail("locked off-axis ray snapped its actual impact to the tracked victim");
                return finish();
            }
        }
        if (target.getHealth() != targetHealthBefore) {
            fail("locked off-axis ray damaged a victim outside the actual camera/muzzle query");
            return finish();
        }
        // Literal weapon release plus transport/reaction fence, not a fake hit
        // delay. The following positive shot uses this same unchanged fixture.
        int release = owner.getAttackFSM().getWeaponSlot(1).getSourceReleaseTicks("range_fire");
        if (stageTicks < Math.max(20, release + 8)) return null;
        if (!missedProjectileObserved || missAmmoBefore - missAmmoMinimum != 1
                || missEndpointTargetDistance <= 2 || owner.getLockedTargetId() >= 0) {
            fail("off-axis miss requires one shot, a missed endpoint and a cleared lock");
            return finish();
        }
        offAxisMissPassed = true;
        mc.options.keyUse.setDown(true);
        advance(Stage.REACQUIRE);
        return null;
    }

    private static void inject(int dx, int dy) {
        ((SourceMouseTestAccess) (Object) Minecraft.getInstance().mouseHandler)
                .capsulearena$injectMouseMotion(dx, dy, 1.0f / 60.0f);
    }

    private static Integer fireLocked() {
        if (stageTicks < 10) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_DAMAGE);
        return null;
    }

    private static Integer waitForDamage() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        LivingEntity target = minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
        if (owner != null) {
            projectileObserved |= !owner.level().getEntitiesOfClass(
                    ArenaProjectileEntity.class, owner.getBoundingBox().inflate(40.0),
                    projectile -> projectile.getSourceWeaponId() == 41002).isEmpty();
        }
        if (owner != null && target != null && projectileObserved
                && target.getHealth() < targetHealthBefore) {
            minecraft.options.keyUse.setDown(false);
            advance(Stage.WAIT_CLEAR);
        }
        return null;
    }

    private static Integer waitForClear() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getLockedTargetId() == -1) advance(Stage.LONG_SIGHT_PREPARE);
        return null;
    }

    private static Integer prepareLongSight() {
        ArenaMouseInputController.endDeterministicTest();
        var fixture = new BareMetalCombatFixturePayload("11020", "long_sight");
        generation = fixture.generation();
        PacketDistributor.sendToServer(fixture);
        advance(Stage.LONG_SIGHT_WAIT);
        return null;
    }

    private static Integer waitForLongSight() {
        var mc = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || !"11020".equals(owner.getUnitId())
                || owner.getTestFixtureGeneration() != generation) return null;
        var target = owner.level().getEntitiesOfClass(UnitEntity.class,
                        owner.getBoundingBox().inflate(150),
                        candidate -> candidate != owner && "10001".equals(candidate.getUnitId())
                                && candidate.isAlive() && candidate.distanceTo(owner) > 128)
                .stream().findFirst().orElse(null);
        if (target == null || stageTicks < 15) return null;
        targetId = target.getId();
        if (owner.getUnitDefinition().getSourceSightRaw() != 5000
                || !owner.getSourceCustomMovementSkillIds().isEmpty()
                || owner.hasLineOfSight(target)) {
            fail("long-sight fixture must retain Sight5000, empty loadout and vanilla AI rejection");
            return finish();
        }
        mc.player.setYRot(0);
        mc.player.setXRot(0);
        mc.options.keyUse.setDown(true);
        sightRequestTick = mc.level.getGameTime();
        advance(Stage.LONG_SIGHT_BASE);
        return null;
    }

    private static Integer observeBaseSight() {
        var mc = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || mc.level.getGameTime() - sightRequestTick < 10) return null;
        if (owner.getLockedTargetId() != -1) {
            fail("base Sight125 incorrectly acquired the 132-block target");
            return finish();
        }
        recordSight("base-rejected", owner);
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("30370"));
        advance(Stage.LONG_SIGHT_LOADOUT);
        return null;
    }

    private static Integer waitForLongSightLoadout() {
        var mc = Minecraft.getInstance();
        var owner = currentMachine();
        if (owner == null || !owner.getSourceCustomMovementSkillIds().equals(java.util.List.of(30370))) return null;
        if (owner.getSourceSightRangeAdditionRaw() != 700) {
            fail("synced long-sight loadout lost its literal +700 option");
            return finish();
        }
        sightRequestTick = mc.level.getGameTime();
        advance(Stage.LONG_SIGHT_LOCK);
        return null;
    }

    private static Integer observeLongSightLock() {
        var owner = currentMachine();
        if (ArenaTargetReticleRenderer.lastDraw() != null) {
            fail("player long-sight lock drew unallocated 3D target bracket: " + ArenaTargetReticleRenderer.lastDraw());
            return finish();
        }
        if (owner == null || owner.getLockedTargetId() != targetId || stageTicks < 4) return null;
        if (longSightFrame == null) {
            captureLabel = "long-sight";
            return null;
        }
        recordSight("extended-acquired", owner);
        Minecraft.getInstance().options.keyUse.setDown(false);
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(""));
        advance(Stage.LONG_SIGHT_RESTORE);
        return null;
    }

    private static Integer restoreLongSight() {
        var owner = currentMachine();
        if (owner == null || owner.getLockedTargetId() != -1
                || !owner.getSourceCustomMovementSkillIds().isEmpty()) return null;
        recordSight("restored", owner);
        advance(Stage.COMPLETE);
        return null;
    }

    private static void recordSight(String label, UnitEntity owner) {
        var target = owner.level().getEntity(targetId);
        JsonObject row = new JsonObject();
        row.addProperty("label", label);
        row.addProperty("ownerId", owner.getId());
        row.addProperty("targetId", targetId);
        row.addProperty("unitId", owner.getUnitId());
        row.addProperty("sightRaw", owner.getUnitDefinition().getSourceSightRaw());
        row.addProperty("sightAdditionRaw", owner.getSourceSightRangeAdditionRaw());
        row.addProperty("distanceBlocks", target == null ? -1 : owner.distanceTo(target));
        row.addProperty("vanillaVisibility", target != null && owner.hasLineOfSight(target));
        row.addProperty("lockedTargetId", owner.getLockedTargetId());
        row.addProperty("sourceReticleDraw", ArenaTargetReticleRenderer.lastDraw() != null);
        SIGHT_OBSERVATIONS.add(row);
        CapsuleArena.LOGGER.info("[Arena long sight observation] {}", row);
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalLockOnTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalLockOnTest] {}", message);
    }

    private static Integer finish() {
        if (finished) return failures;
        finished = true;
        if (failures == 0 && (CAPTURES.size() != 3 || AUDIO_STARTS.get() != 2
                || ArenaTargetReticleRenderer.soundRequests() != 2
                || SIGHT_OBSERVATIONS.size() != 3 || longSightFrame == null || !offAxisMissPassed))
            fail("incomplete reticle window or extra acquisition cue request/channel");
        if (listening) NeoForge.EVENT_BUS.unregister(AUDIO_LISTENER);
        listening = false;
        ArenaMouseInputController.endDeterministicTest();
        if (beforeImage != null) { beforeImage.close(); beforeImage = null; }
        captureLabel = null;
        ArenaRuntimeTests.releasePrimaryAttack();
        Minecraft.getInstance().options.keyUse.setDown(false);
        try {
            JsonObject receipt = new JsonObject();
            receipt.addProperty("scenario", "runtime_input_lock_on");
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("audioChannelStarts", AUDIO_STARTS.get());
            receipt.addProperty("audioRequests", ArenaTargetReticleRenderer.soundRequests());
            receipt.add("acquiredChannels", new GsonBuilder().create().toJsonTree(ACQUIRED_CHANNELS));
            receipt.addProperty("scope", "live input/query/mode/cue/draw, unlocked off-axis miss and aligned hit; not original-client pixel parity");
            receipt.addProperty("unlockedOffAxisMissPassed", offAxisMissPassed);
            receipt.addProperty("offAxisMissAmmoConsumed", missAmmoBefore - missAmmoMinimum);
            receipt.addProperty("offAxisMissProjectileObserved", missedProjectileObserved);
            receipt.addProperty("offAxisMissEndpointTargetDistance", missEndpointTargetDistance);
            receipt.add("captures", CAPTURES.deepCopy());
            receipt.add("longSight", SIGHT_OBSERVATIONS.deepCopy());
            receipt.add("longSightFrame", longSightFrame);
            var directory = Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("target-reticle-" + UUID.randomUUID() + ".json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            CapsuleArena.LOGGER.info("[Arena target reticle evidence] {}", receipt);
        } catch (Exception error) { fail("cannot persist reticle evidence: " + error); }
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalLockOnTest] PASS held right-mouse lock, live aim/release/reacquire, unlocked off-axis miss and aligned rifle damage");
        }
        return failures;
    }

    public static void observeSuppressedPlayerReticle(UnitEntity owner, ArenaTargetReticlePlan.Mode mode) {
        if (captureLabel == null || finished) return;
        String label = captureLabel;
        captureLabel = null;
        JsonObject row = recordNoBoxFrame(label, mode, owner);
        if ("long-sight".equals(label)) longSightFrame = row;
        else CAPTURES.add(row);
        CapsuleArena.LOGGER.info("[Arena target reticle frame] {}", row);
    }

    private static JsonObject recordNoBoxFrame(String label, ArenaTargetReticlePlan.Mode mode, UnitEntity owner) {
        JsonObject row = new JsonObject();
        row.addProperty("label", label);
        row.addProperty("mode", mode.name());
        row.addProperty("sourceReticleDraw", ArenaTargetReticleRenderer.lastDraw() != null);
        row.addProperty("cueStarts", AUDIO_STARTS.get());
        row.addProperty("cueRequests", ArenaTargetReticleRenderer.soundRequests());
        try (var frame = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var directory = Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            var framePath = directory.resolve("target-reticle-" + label + "-" + UUID.randomUUID() + ".png");
            frame.writeToFile(framePath);
            row.addProperty("frame", framePath.getFileName().toString());
            row.addProperty("frameSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(framePath))));
            if (!"tracked".equals(label) && !"long-sight".equals(label) && ArenaWeaponCursorRenderer.lastPreview() != null)
                row.add("aimPreview", observeDrawnMuzzlePreview());
        } catch (Exception error) { fail("reticle frame capture: " + error); }
        return row;
    }

    private static boolean captured(String label) {
        for (var row : CAPTURES)
            if (row.getAsJsonObject().get("label").getAsString().equals(label)) return true;
        return false;
    }

    public static void beforeReticleRender(ArenaTargetReticlePlan.Plan plan) {
        if (captureLabel == null || beforeImage != null || finished) return;
        beforeImage = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        baselineRenderState = RenderState.capture();
        // A prior world effect may leave its own tint/render policy behind. The
        // source white-vertex reticle must draw independently, then return every
        // caller state. Alpha zero makes inheritance an actual zero-pixel failure.
        RenderSystem.setShaderColor(.25f, .5f, .75f, 0);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_DST_ALPHA, GL11.GL_SRC_ALPHA);
        GL20.glBlendEquationSeparate(GL14.GL_FUNC_SUBTRACT, GL14.GL_FUNC_REVERSE_SUBTRACT);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderTexture(2, 0);
        // Any vanilla fog-enabled shader becomes fully magenta here. Native
        // target brackets disable scene fog, even beyond the terrain fog end.
        RenderSystem.setShaderFogStart(0);
        RenderSystem.setShaderFogEnd(1);
        RenderSystem.setShaderFogColor(.75f, .1f, .8f, 1);
        ArenaShaders.targetReticleShader().getUniform("AlphaRef").set(.8f);
        callerRenderState = RenderState.capture().json();
    }

    public static void observeReticleDrawPolicy() {
        if (beforeImage == null) return;
        ShaderInstance shader = RenderSystem.getShader();
        boolean noFog = shader != null && shader.getUniform("FogEnd") == null;
        float reference = shader == null || shader.getUniform("AlphaRef") == null
                ? Float.NaN : shader.getUniform("AlphaRef").getFloatBuffer().get(0);
        drawPolicy = new JsonObject();
        drawPolicy.addProperty("shader", shader == null ? "null" : shader.getName());
        drawPolicy.addProperty("fogUniformAbsent", noFog);
        boolean noLightmap = shader != null && GL20.glGetUniformLocation(shader.getId(), "Sampler2") < 0;
        drawPolicy.addProperty("lightmapSamplerAbsent", noLightmap);
        drawPolicy.addProperty("alphaRef", reference);
        drawPolicy.addProperty("ambientFogStart", RenderSystem.getShaderFogStart());
        drawPolicy.addProperty("ambientFogEnd", RenderSystem.getShaderFogEnd());
        if (shader != ArenaShaders.targetReticleShader() || !noFog || !noLightmap
                || Math.abs(reference - 8.0f / 255.0f) > .000001f)
            fail("reticle did not consume native no-fog/alpha>8 draw policy: " + drawPolicy);
    }

    public static void afterReticleRender(ArenaTargetReticlePlan.Plan plan) {
        if (beforeImage == null) return;
        try (var after = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            JsonObject returned = RenderState.capture().json();
            boolean restored = callerRenderState.equals(returned);
            if (!restored) fail("production reticle leaked caller render state: " + captureLabel
                    + " caller=" + callerRenderState + " returned=" + returned);
            int changed = 0;
            for (int y = 0; y < after.getHeight(); y++)
                for (int x = 0; x < after.getWidth(); x++)
                    if ((after.getPixelRGBA(x, y) & 0xFFFFFF) != (beforeImage.getPixelRGBA(x, y) & 0xFFFFFF))
                        changed++;
            if (changed == 0) { fail("production reticle draw changed no framebuffer pixels: " + captureLabel); }
            var directory = Minecraft.getInstance().gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            String name = "target-reticle-" + captureLabel + "-" + UUID.randomUUID();
            var beforePath = directory.resolve(name + "-before.png");
            var afterPath = directory.resolve(name + "-after.png");
            beforeImage.writeToFile(beforePath);
            after.writeToFile(afterPath);
            JsonObject row = new JsonObject();
            row.addProperty("label", captureLabel);
            row.addProperty("mode", plan.mode().name());
            row.addProperty("scale", plan.scale());
            row.addProperty("changedPixels", changed);
            row.add("callerRenderState", callerRenderState.deepCopy());
            row.add("returnedRenderState", returned);
            row.add("drawPolicy", drawPolicy);
            row.addProperty("callerRenderStateRestored", restored);
            row.addProperty("cueStarts", AUDIO_STARTS.get());
            row.addProperty("cueRequests", ArenaTargetReticleRenderer.soundRequests());
            row.addProperty("before", beforePath.getFileName().toString());
            row.addProperty("after", afterPath.getFileName().toString());
            row.addProperty("beforeSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(beforePath))));
            row.addProperty("afterSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(afterPath))));
            row.add("plan", new GsonBuilder().create().toJsonTree(plan));
            if (!"tracked".equals(captureLabel) && !"long-sight".equals(captureLabel))
                row.add("aimPreview", observeDrawnMuzzlePreview());
            if ("long-sight".equals(captureLabel)) longSightFrame = row;
            else CAPTURES.add(row);
            CapsuleArena.LOGGER.info("[Arena target reticle frame] {}", row);
        } catch (Exception error) { fail("reticle framebuffer capture: " + error); }
        finally {
            if (baselineRenderState != null) baselineRenderState.restore();
            baselineRenderState = null; callerRenderState = null; drawPolicy = null;
            beforeImage.close(); beforeImage = null; captureLabel = null;
        }
    }

    private static JsonObject observeDrawnMuzzlePreview() {
        var mc = Minecraft.getInstance();var owner = currentMachine();
        var preview = ArenaWeaponCursorRenderer.lastPreview();
        var sample = owner == null ? null : dev.capsulearena.client.MechVfx.getWeaponSample(owner, owner.getWeaponSlot());
        if (owner == null || preview == null || sample == null || preview.renderedMuzzle() == null)
            throw new IllegalStateException("live rifle preview has no renderer-sampled muzzle");
        var camera = mc.gameRenderer.getMainCamera();
        double muzzleError = preview.renderedMuzzle().distanceTo(sample.worldPosition());
        double cameraError = preview.cameraPosition().distanceTo(camera.getPosition());
        double directionError = preview.cameraDirection().distanceTo(new Vec3(camera.getLookVector()));
        if (preview.entityId() != owner.getId() || !preview.formId().equals(owner.getUnitId())
                || preview.slot() != owner.getWeaponSlot() || preview.slot() != 1
                || preview.weapon() != owner.getSyncedWeaponHudSourceWeaponId(1)
                || preview.frame() != dev.capsulearena.client.camera.ArenaCameraController.appliedFrames()
                || muzzleError > 1e-9 || cameraError > 1e-9 || directionError > 1e-9)
            throw new IllegalStateException("reticle/HUD did not share current frame's exact drawn muzzle/camera: " + preview);
        JsonObject row = new JsonObject();
        row.addProperty("entityId", preview.entityId());row.addProperty("formId", preview.formId());
        row.addProperty("slot", preview.slot());row.addProperty("weapon", preview.weapon());
        row.addProperty("frame", preview.frame());row.addProperty("querySequence", preview.sequence());
        row.addProperty("capturedTick", sample.capturedTick());row.addProperty("observedTick", owner.tickCount);
        row.addProperty("muzzleError", muzzleError);row.addProperty("cameraError", cameraError);
        row.addProperty("directionError", directionError);row.addProperty("acquired", preview.acquired());
        row.addProperty("sharedQueryReused", false);
        row.add("renderedMuzzle", new GsonBuilder().create().toJsonTree(sample.worldPosition()));
        row.add("queriedMuzzle", new GsonBuilder().create().toJsonTree(preview.renderedMuzzle()));
        pendingHudPreview = row;
        return row;
    }

    /** Called after the actual HUD cursor's query, not by an extra fixture query. */
    public static void observeHudPreview(UnitEntity owner) {
        if (pendingHudPreview == null || finished) return;
        var preview = ArenaWeaponCursorRenderer.lastPreview();
        if (preview == null || preview.entityId() != owner.getId()
                || preview.frame() != pendingHudPreview.get("frame").getAsLong()
                || preview.sequence() != pendingHudPreview.get("querySequence").getAsLong()
                || preview.acquired() != pendingHudPreview.get("acquired").getAsBoolean()) {
            fail("actual HUD did not reuse the reticle's same-frame muzzle query");
        } else pendingHudPreview.addProperty("sharedQueryReused", true);
        pendingHudPreview = null;
    }

    /** Test-side independent GL queries; never infer success from production flags. */
    private record RenderState(boolean blend, boolean depthTest, boolean depthWrite, boolean cull,
                               int sourceRgb, int destinationRgb, int sourceAlpha, int destinationAlpha,
                               int equationRgb, int equationAlpha,
                               float[] color, ShaderInstance shader, int texture0, int texture2,
                               float fogStart, float fogEnd, float[] fogColor, float sourceAlphaRef) {
        static RenderState capture() {
            return new RenderState(GL11.glIsEnabled(GL11.GL_BLEND), GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                    RenderSystem.getShaderColor().clone(), RenderSystem.getShader(),
                    RenderSystem.getShaderTexture(0), RenderSystem.getShaderTexture(2),
                    RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(),
                    RenderSystem.getShaderFogColor().clone(),
                    ArenaShaders.targetReticleShader().getUniform("AlphaRef").getFloatBuffer().get(0));
        }
        JsonObject json() {
            JsonObject row = new JsonObject();
            row.addProperty("blend", blend); row.addProperty("depthTest", depthTest);
            row.addProperty("depthWrite", depthWrite); row.addProperty("cull", cull);
            row.addProperty("sourceRgb", sourceRgb); row.addProperty("destinationRgb", destinationRgb);
            row.addProperty("sourceAlpha", sourceAlpha); row.addProperty("destinationAlpha", destinationAlpha);
            row.addProperty("equationRgb", equationRgb); row.addProperty("equationAlpha", equationAlpha);
            JsonArray rgba = new JsonArray(); for (float value : color) rgba.add(value);
            row.add("color", rgba); row.addProperty("shader", shader == null ? "null" : shader.getName());
            row.addProperty("texture0", texture0); row.addProperty("texture2", texture2);
            row.addProperty("fogStart", fogStart); row.addProperty("fogEnd", fogEnd);
            JsonArray fog = new JsonArray(); for (float value : fogColor) fog.add(value);
            row.add("fogColor", fog); row.addProperty("sourceAlphaRef", sourceAlphaRef);
            return row;
        }
        void restore() {
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.blendFuncSeparate(sourceRgb, destinationRgb, sourceAlpha, destinationAlpha);
            GL20.glBlendEquationSeparate(equationRgb, equationAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthWrite);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture0); RenderSystem.setShaderTexture(2, texture2);
            RenderSystem.setShaderFogStart(fogStart); RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogColor(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
            ArenaShaders.targetReticleShader().getUniform("AlphaRef").set(sourceAlphaRef);
        }
    }

    public static void resetForBatch() {
        if (listening) NeoForge.EVENT_BUS.unregister(AUDIO_LISTENER);
        if (beforeImage != null) beforeImage.close();
        if (baselineRenderState != null) baselineRenderState.restore();
        baselineRenderState = null; callerRenderState = null; drawPolicy = null;
        pendingHudPreview = null;
        listening = finished = false;
        beforeImage = null;
        captureLabel = null;
        while (!CAPTURES.isEmpty()) CAPTURES.remove(CAPTURES.size() - 1);
        while (!SIGHT_OBSERVATIONS.isEmpty()) SIGHT_OBSERVATIONS.remove(SIGHT_OBSERVATIONS.size() - 1);
        longSightFrame = null;
        sightRequestTick = 0;
        stage = Stage.PREPARE;
        stageTicks = failures = acquiredAudio = generation = 0;
        targetId = -1;
        projectileObserved = false;
        offAxisMissPassed = missedProjectileObserved = false;
        missAmmoBefore = missAmmoMinimum = 0;
        missEndpointTargetDistance = 0;
        AUDIO_STARTS.set(0);
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, SELECT_MELEE_BEFORE_LOCK, WAIT_LOCK, SELECT_RIFLE,
        AIM, TURN_AWAY, WAIT_OFF_AXIS_MISS, REACQUIRE,
        FIRE_LOCKED, WAIT_DAMAGE, WAIT_CLEAR,
        LONG_SIGHT_PREPARE, LONG_SIGHT_WAIT, LONG_SIGHT_BASE, LONG_SIGHT_LOADOUT,
        LONG_SIGHT_LOCK, LONG_SIGHT_RESTORE, COMPLETE
    }
}
