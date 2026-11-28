package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceWeaponMemberSnapshot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Real slot/LMB, renderer's four exact nodes, normal network codec, every
 * actual world birth and independent damage/confirmation/audio observations.
 * No injected hardpoints, direct damage or forced projectile renderer. */
public final class ArenaAttackMembersClientTest {
    public static final String SCENARIO = "runtime_render_attack_members";
    private record Sample(long tick, AttackState state, int ammo, int sourcePoints,
                          int damageReports, long confirmations, float victimHp) { }
    private static final List<JsonObject> BIRTHS = new CopyOnWriteArrayList<>(), CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> FRAMES = new ArrayList<>(), SAMPLES = new ArrayList<>(), ARTIFACTS = new ArrayList<>();
    private static final Set<Integer> PARTICLE_DRAWS = new HashSet<>();
    private static volatile int ownerId = -1;
    private static volatile boolean done, recording;
    private static int generation, targetId = -1, stage, ticks, failures, initialAmmo, initialReports;
    private static long inputTick;
    private static float initialVictimHp;
    private static boolean drawn, sawAction;
    private static String renderFailure = "";
    private static CompletableFuture<Sample> pending;
    private static Path output;
    private static final Consumer<EntityJoinLevelEvent> BIRTH = event -> {
        if (!recording || done || event.getLevel().isClientSide() || !(event.getEntity() instanceof ArenaProjectileEntity p)
                || !(p.getOwner() instanceof UnitEntity g) || g.getId() != ownerId || p.getSourceAttackMember() < 0) return;
        var gson = new GsonBuilder().create();var row = new JsonObject();
        row.addProperty("uuid", p.getUUID().toString());row.addProperty("member", p.getSourceAttackMember());
        row.addProperty("visualOnly", p.isSourceVisualOnly());row.addProperty("tick", g.level().getGameTime());
        row.addProperty("sourcePoint", g.getWeaponSoundSequence());row.addProperty("sequence", g.getCombatActionSequence());
        row.add("ownerPosition", gson.toJsonTree(g.position()));row.add("start", gson.toJsonTree(p.getSourceTraceStart()));
        row.add("end", gson.toJsonTree(p.getSourceTraceEnd()));
        row.add("networkPose", gson.toJsonTree(g.getSourceWeaponMemberSnapshot(1, p.getSourceAttackMember(), 8)));
        BIRTHS.add(row);
    };
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!recording || done) return;
        var gson = new GsonBuilder().create();var row = new JsonObject();
        if (event.getSound() instanceof SourceObsSoundInstance sound && sound.sourceEvent() != null
                && sound.sourceEvent().entityId() == ownerId && sound.sourceEvent().producer().equals("attack-obs")) {
            row.addProperty("kind", "attack-obs");row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
            row.add("start", gson.toJsonTree(sound.channelStartObservation()));row.addProperty("playing", sound.channelPlayingOnAudioThread());
        } else if (event.getSound() instanceof SourceHitConfirmationSoundInstance sound
                && sound.sourceEvent().contact().ownerId() == ownerId) {
            row.addProperty("kind", "confirmation");row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
            row.add("start", gson.toJsonTree(sound.channelStartObservation()));row.addProperty("playing", sound.channelPlayingOnAudioThread());
            row.addProperty("handle", sound.handle());row.addProperty("slot", sound.sampleSlotIndex());
        } else return;
        row.addProperty("channelStartNanos", System.nanoTime());CHANNELS.add(row);
    };
    private ArenaAttackMembersClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup();ownerId = targetId = -1;generation = stage = ticks = failures = initialAmmo = initialReports = 0;
        done = recording = drawn = sawAction = false;pending = null;renderFailure = "";
        BIRTHS.clear();CHANNELS.clear();FRAMES.clear();SAMPLES.clear();ARTIFACTS.clear();PARTICLE_DRAWS.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/attack-members-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(BIRTH);NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup() {
        recording = false;ArenaRuntimeTests.releasePrimaryAttack();NeoForge.EVENT_BUS.unregister(BIRTH);NeoForge.EVENT_BUS.unregister(AUDIO);
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }
    private static void next(int value) { stage = value;ticks = 0; }
    private static UnitEntity owner() {
        var p = Minecraft.getInstance().player;
        return p != null && p.getVehicle() instanceof UnitEntity g && g.getTestFixtureGeneration() == generation ? g : null;
    }
    public static Integer tick() {
        if (done) return failures;
        try {
            if (!renderFailure.isBlank()) throw new IllegalStateException(renderFailure);
            if (++ticks > 420) throw new IllegalStateException("natural attack members timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("17020", "beam_rifle");generation = request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;
            }
            var g = owner();if (g == null || !g.hasAppliedUnitDefinition()) return null;ownerId = g.getId();
            if (stage == 1) {
                if (ticks < 16 || !"17020".equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId))) return null;
                var mc = Minecraft.getInstance();var targets = mc.level.getEntitiesOfClass(UnitEntity.class, g.getBoundingBox().inflate(50), v -> v != g);
                require(targets.size() == 1, "natural target count differs");targetId = targets.getFirst().getId();
                mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);next(2);return null;
            }
            var sample = poll(g);if (sample == null) return null;
            var row = new JsonObject();row.add("server", new GsonBuilder().create().toJsonTree(sample));SAMPLES.add(row);
            if (stage == 2) {
                if (ticks < 16 || g.getWeaponSlot() != 1 || sample.state() != AttackState.IDLE || !aimAtVictim(g)) return null;
                var nodes = MechVfx.getWeaponMembers(g, 1);
                require(nodes.size() == 4 && nodes.stream().map(SourceWeaponMemberSnapshot::memberIndex).toList().equals(List.of(0,1,2,3)),
                        "actual renderer did not sample all four literal source nodes");
                initialAmmo = sample.ammo();initialReports = sample.damageReports();initialVictimHp = sample.victimHp();inputTick = sample.tick();
                recording = true;ArenaRuntimeTests.pressPrimaryAttack(1);next(3);return null;
            }
            sawAction |= sample.state() == AttackState.RANGE_ATTACK;
            if (!sawAction || sample.state() != AttackState.IDLE || sample.tick() - inputTick < 28) return null;
            require(BIRTHS.size() == 40 && BIRTHS.stream().map(b -> b.get("uuid").getAsString()).distinct().count() == 40,
                    "ten mode8 points must create forty actual, unique world rays");
            for (int i = 0; i < 4; i++) {
                final int index = i;var per = BIRTHS.stream().filter(b -> b.get("member").getAsInt() == index).toList();
                require(per.size() == 10 && per.stream().allMatch(b -> b.get("visualOnly").getAsBoolean() == ((index & 1) != 0)),
                        "mode8 member identity/secondary flag differs");
                for (var birth : per) {
                    require(birth.has("networkPose") && birth.get("networkPose").isJsonObject(), "network-delivered exact node absent at actual birth");
                    var pose = birth.getAsJsonObject("networkPose");var position = birth.getAsJsonObject("ownerPosition");var start = birth.getAsJsonObject("start");
                    for (String axis : List.of("x", "y", "z")) require(Math.abs(start.get(axis).getAsDouble()
                            - position.get(axis).getAsDouble() - pose.get(axis).getAsDouble()) < 1e-4, "birth ignored its own renderer/network node: " + axis);
                }
            }
            require(initialAmmo - sample.ammo() == 10 && sample.sourcePoints() == 10, "native per-point cost became per-barrel cost");
            require(sample.damageReports() - initialReports == 20 && sample.confirmations() == 20 && sample.victimHp() < initialVictimHp,
                    "secondary visuals caused extra damage/confirmation or real primary contacts are absent");
            long firing = CHANNELS.stream().filter(c -> c.get("kind").getAsString().equals("attack-obs")).count();
            long confirmations = CHANNELS.stream().filter(c -> c.get("kind").getAsString().equals("confirmation")).count();
            require(firing == 10 && confirmations == 20, "actual firing/contact channels differ from the native producers: " + firing + "/" + confirmations);
            require(FRAMES.size() >= 12, "actual completed-world animation capture missing");
            save(true, "");cleanup();done = true;return 0;
        } catch (Throwable error) { failures++;save(false, error.toString());cleanup();done = true;return failures; }
    }
    private static Sample poll(UnitEntity g) {
        if (pending != null) { if (!pending.isDone()) return null;var value = pending.join();pending = null;return value; }
        pending = new CompletableFuture<>();var future = pending;UUID uuid = g.getUUID();int victimId = targetId;
        var server = Minecraft.getInstance().getSingleplayerServer();server.execute(() -> {
            try {
                var entity = (UnitEntity) server.overworld().getEntity(uuid);var attack = entity.getAttackFSM();
                var victim = (UnitEntity) server.overworld().getEntity(victimId);
                future.complete(new Sample(entity.level().getGameTime(), attack.getCurrentState(), attack.getWeaponSlot(1).getAmmoCurrent(),
                        entity.getWeaponSoundSequence(),entity.getSourceSpReportedPacketSequence(),entity.getSourceHitConfirmationSoundSequence(),victim.getHealth()));
            } catch (Throwable error) { future.completeExceptionally(error); }
        });return null;
    }
    private static boolean aimAtVictim(UnitEntity g) {
        var mc = Minecraft.getInstance();if (!(mc.level.getEntity(targetId) instanceof UnitEntity victim)) return false;
        var profile = victim.getUnitDefinition().getSourceMovementProfile();
        var sphere = dev.capsulearena.combat.SourceMeleeCollision.resolveTargetUnitSphere(victim.position(),
                profile.unitScaleRaw25B(),profile.unitExtentRaw31E(),profile.unitCollisionCenterYRaw322());
        var camera = mc.gameRenderer.getMainCamera();var delta = sphere.center().subtract(camera.getPosition());
        var forward = new Vec3(camera.getLookVector());double along = delta.dot(forward);
        if (along > 0 && delta.subtract(forward.scale(along)).length() < sphere.radiusBlocks() * .25) return true;
        double desired = -Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)));var mouse = dev.capsulearena.client.camera.SourceMouseProfile.load();
        int dy = (int) Math.round(Math.toRadians(desired - camera.getXRot()) * g.getSourceCameraInputScale()
                * (mouse.mouseSettingRaw208() * 30.0 + 150.0) * .75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) mc.mouseHandler).capsulearena$injectMouseMotion(0,dy,1.0/60.0);return false;
    }
    private static boolean active() { return recording && !done && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "")); }
    public static void beforeWorldFrame() { if (active()) { drawn = false;PARTICLE_DRAWS.clear(); } }
    public static void observeDraw(UnitEntity g) { if (active() && g.getId() == ownerId) drawn = true; }
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect) { if (active()) PARTICLE_DRAWS.add(effect.effectId); }
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!active() || !drawn) return;var g = owner();if (g == null) return;
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var dir = output.getParent().resolve(output.getFileName().toString().replace(".json", ""));Files.createDirectories(dir);
            var file = dir.resolve(String.format(Locale.ROOT,"frame-%04d.png",FRAMES.size()));image.writeToFile(file);
            var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("frame",FRAMES.size());row.addProperty("owner",ownerId);
            row.addProperty("actualBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));var dispatch = UnitMeshRenderer.lastObsDispatch(g);
            row.addProperty("action",dispatch == null ? "" : dispatch.action());row.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));
            row.add("rendererMembers",gson.toJsonTree(MechVfx.getWeaponMembers(g,1)));row.add("camera",gson.toJsonTree(camera.getPosition()));
            var rays = new com.google.gson.JsonArray();
            for (var p : Minecraft.getInstance().level.getEntitiesOfClass(ArenaProjectileEntity.class,g.getBoundingBox().inflate(180),
                    p -> p.getOwner() == g && p.getSourceAttackMember() >= 0)) {
                var ray = new JsonObject();ray.addProperty("uuid",p.getUUID().toString());ray.addProperty("member",p.getSourceAttackMember());
                ray.addProperty("visualOnly",p.isSourceVisualOnly());ray.addProperty("traceEffect",p.getClientMuzzleEffectId());
                ray.addProperty("impactEffect",p.getClientImpactEffectId());ray.addProperty("actualTraceParticleDraw",PARTICLE_DRAWS.contains(p.getClientMuzzleEffectId()));
                rays.add(ray);
            }
            row.add("clientRays",rays);
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));FRAMES.add(row);artifact(file,"actual-attack-members-world-frame");
        } catch (Exception error) { renderFailure = "attack members completed-world capture: " + error; }
    }
    private static void save(boolean passed,String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create();var row = new JsonObject();row.addProperty("scenario",SCENARIO);
            row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
            row.addProperty("passed",passed);row.addProperty("error",error);row.addProperty("renderFailure",renderFailure);row.addProperty("initialAmmo",initialAmmo);
            row.addProperty("initialReports",initialReports);row.addProperty("initialVictimHp",initialVictimHp);row.addProperty("inputTick",inputTick);
            row.add("births",gson.toJsonTree(BIRTHS));row.add("samples",gson.toJsonTree(SAMPLES));row.add("worldFrames",gson.toJsonTree(FRAMES));row.add("actualChannels",gson.toJsonTree(CHANNELS));
            row.addProperty("scope","natural four exact renderer nodes/network/rays, ten point costs and twenty primary contacts/channels; native original scene, spread/script/moving branches remain open");
            Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"natural-attack-members-trace");
        } catch (Exception errorWriting) { throw new IllegalStateException("attack members evidence persistence",errorWriting); }
    }
    private static void artifact(Path file,String kind) throws Exception {
        var row = new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(file).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.add(row);
    }
    private static void require(boolean value,String text) { if (!value) throw new IllegalStateException(text); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath(); }
}
