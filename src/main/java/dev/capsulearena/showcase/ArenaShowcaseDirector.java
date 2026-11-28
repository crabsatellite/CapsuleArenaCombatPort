package dev.capsulearena.showcase;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.SourceAiMatchController;
import dev.capsulearena.battle.SourceRoomUnitBanks;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.test.ArenaKeyboardFixture;
import dev.capsulearena.test.ArenaTestFixtures;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Promotional "live footage" director. NOT a test: it asserts nothing, writes no receipts and is not
 * listed in any regression profile. It reuses the hidden/muted unattended client lane only so the
 * footage is the production renderer, real KeyboardHandler/MouseHandler input, real C2S/S2C combat
 * and the original-game HUD, exactly as a player would see it.
 */
public final class ArenaShowcaseDirector {
    public static final String PREFIX = "showcase_";
    private static final Map<String, Supplier<List<Scene>>> SHOTS = new LinkedHashMap<>();
    private static List<Scene> scenes;
    private static String shotName;
    private static int sceneIndex, phase, ticks, warm;
    private static CompletableFuture<Void> pending;
    private static Ctx ctx;
    private static GameType originalMode;
    private static boolean failed;
    private static final boolean REHEARSE = "1".equals(System.getenv("ARENA_SHOWCASE_REHEARSE"));
    private static boolean rehearsal, sceneRehearsed;

    private ArenaShowcaseDirector() {}

    public static boolean handles(String id) {
        return id != null && id.startsWith(PREFIX) && SHOTS.containsKey(id.substring(PREFIX.length()));
    }

    public static void reset(String id) {
        shotName = id.substring(PREFIX.length());
        scenes = SHOTS.get(shotName).get();
        String filter = System.getenv("ARENA_SHOWCASE_SCENE_FILTER");
        if (filter != null && !filter.isBlank()) {
            var requested = java.util.Arrays.stream(filter.split(",")).map(String::trim)
                    .collect(java.util.stream.Collectors.toSet());
            scenes = scenes.stream().filter(s -> !s.record || requested.contains(shotName + "." + s.label)).toList();
        }
        sceneIndex = phase = ticks = 0; pending = null; ctx = null; failed = false; originalMode = null;
        rehearsal = sceneRehearsed = false;
        BROADCAST = RAIL_CAMERA = null;
    }

    /** @return null while running, 0 when the shot finished (the batch then performs its fixture reset). */
    public static Integer tick(String id) {
        var mc = Minecraft.getInstance();
        try {
            if (pending != null) {
                if (!pending.isDone()) return null;
                pending.join(); pending = null;
            }
            if (sceneIndex >= scenes.size()) return finishShot(mc);
            Scene scene = scenes.get(sceneIndex);
            switch (phase) {
                case 0 -> { // arrange on the integrated server
                    ctx = new Ctx(scene);
                    // Flight Recorder metadata/JIT initialization belongs to
                    // the warm-up boundary, not frame zero of a battle take.
                    if (scene.record) {
                        ArenaShowcaseRecorder.prepareCaptureSurface();
                        ArenaShowcaseRecorder.prepareMediaProfile(shotName+"."+scene.label);
                    }
                    pending = server(mc, (p, level) -> {
                        if (originalMode == null) originalMode = p.gameMode.getGameModeForPlayer();
                        scene.setup.arrange(p, level, ArenaShowcaseArena.floor(level), ctx);
                    });
                    phase = 1; ticks = 0;
                }
                case 1 -> { // wait for client entities, mount and chunk render
                    if (++ticks > 400) throw new IllegalStateException("scene arrangement timed out: " + scene.label);
                    if (!ctx.clientReady(mc)) {
                        if(ticks%80==0){
                            var missing=ctx.ids.entrySet().stream().filter(e->mc.level.getEntity(e.getValue())==null)
                                    .map(e->e.getKey()+"="+e.getValue()).toList();
                            CapsuleArena.LOGGER.warn("[Arena showcase ready] scene={} tick={} missingClient={} mountedExpected={} actualVehicle={} player={}",
                                    scene.label,ticks,missing,ctx.mountedId,mc.player.getVehicle()==null?-1:mc.player.getVehicle().getId(),mc.player.position());
                            var probeCtx=ctx;
                            server(mc,(p,level)->{
                                for(var e:probeCtx.ids.entrySet()){
                                    var actor=level.getEntity(e.getValue());
                                    CapsuleArena.LOGGER.warn("[Arena showcase ready server] name={} id={} present={} removed={} pos={} pilotPos={}",
                                            e.getKey(),e.getValue(),actor!=null,actor==null||actor.isRemoved(),actor==null?null:actor.position(),p.position());
                                }
                            });
                        }
                        return null;
                    }
                    if (scene.record && (!REHEARSE || sceneRehearsed))
                        ArenaShowcaseRecorder.prepareShot(shotName + "." + scene.label);
                    if (warm++ < scene.warmTicks) return null;
                    warm = 0; ticks = 0; phase = 2;
                    ArenaShowcaseRecorder.quietCaptureLogging();
                    ArenaMouseInputController.beginDeterministicTest(ctx.mouseProfile);
                    if (scene.hideGui) mc.options.hideGui = true;
                    rehearsal = scene.record && REHEARSE && !sceneRehearsed;
                    if (rehearsal) CapsuleArena.LOGGER.info("[Arena showcase] resource rehearsal {}.{}", shotName, scene.label);
                    else if (scene.record) ArenaShowcaseRecorder.begin(shotName + "." + scene.label);
                }
                case 2 -> { // perform
                    ctx.beforeTick(mc);
                    // Choreography decisions are made on the game tick, while camera motion is
                    // consumed from RenderFrameEvent.Pre. Reset the per-tick command here so a
                    // turn/spin is replayed smoothly across the three 60 Hz render frames.
                    ctx.beginRenderCommand();
                    boolean done = scene.script.run(ctx, ticks++);
                    ctx.afterTick(mc);
                    if (done || ticks > scene.maxTicks) {
                        ArenaShowcaseRecorder.end();
                        BROADCAST = null;
                        RAIL_CAMERA = null;
                        ctx.releaseAll(mc);
                        mc.options.hideGui = false;
                        ArenaMouseInputController.endDeterministicTest();
                        phase = 3;
                        pending = server(mc, (p, level) -> ctx.cleanup(p, level));
                    }
                }
                case 3 -> { // wait for removal on the client, then next scene
                    if (ctx.clientCleared(mc)) {
                        if (rehearsal) sceneRehearsed = true;
                        else { sceneIndex++; sceneRehearsed = false; }
                        phase = 0;
                    }
                }
                default -> throw new IllegalStateException("phase " + phase);
            }
            return null;
        } catch (Throwable error) {
            CapsuleArena.LOGGER.error("[Arena showcase] shot {} failed", shotName, error);
            ArenaShowcaseRecorder.end();
            BROADCAST = RAIL_CAMERA = null;
            if (ctx != null) ctx.releaseAll(mc);
            mc.options.hideGui = false;
            failed = true;
            sceneIndex = scenes.size();
            if (ctx != null) pending = server(mc, (p, level) -> ctx.cleanup(p, level));
            return null;
        }
    }

    /** Apply the current showcase camera command at render cadence, not only at 20 Hz game ticks. */
    public static void renderFrame(float partialTick) {
        if (ctx != null && phase == 2) ctx.renderMotion(partialTick);
    }

    public static UnitEntity reactionTarget() {
        return ctx!=null&&phase==2&&"hit_reactions".equals(shotName)
                &&ctx.e("target") instanceof UnitEntity target?target:null;
    }
    /** Client-side battle telemetry for media QA, not a test acceptance oracle. */
    public static List<UnitEntity> combatActors() {
        if(ctx==null||phase!=2)return List.of();
        return ctx.ids.keySet().stream().sorted().map(ctx::e)
                .filter(e->e instanceof UnitEntity).map(e->(UnitEntity)e).toList();
    }

    private static Integer finishShot(Minecraft mc) {
        if (originalMode != null) {
            var mode = originalMode; originalMode = null;
            pending = server(mc, (p, level) -> p.setGameMode(mode));
            return null;
        }
        if ("teardown".equals(shotName)) ArenaShowcaseRecorder.close();
        return failed ? 1 : 0;
    }

    interface ServerAction { void run(ServerPlayer p, ServerLevel level) throws Exception; }
    interface Arrange { void arrange(ServerPlayer p, ServerLevel level, int floor, Ctx ctx) throws Exception; }
    interface Script { boolean run(Ctx ctx, int t); }

    static CompletableFuture<Void> server(Minecraft mc, ServerAction action) {
        var future = new CompletableFuture<Void>();
        var id = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var p = mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                action.run(p, p.serverLevel());
                future.complete(null);
            } catch (Throwable e) { future.completeExceptionally(e); }
        });
        return future;
    }

    // ------------------------------------------------------------------ scenes
    static final class Scene {
        final String label; final Arrange setup; final Script script;
        int warmTicks = 30, maxTicks = 2400; boolean record = true, hideGui;
        Scene(String label, Arrange setup, Script script) { this.label = label; this.setup = setup; this.script = script; }
        Scene warm(int t) { warmTicks = t; return this; }
        Scene noRecord() { record = false; return this; }
        Scene hideGui() { hideGui = true; return this; }
    }

    /** Shared per-scene state and input helpers (real keyboard/mouse paths). */
    static final class Ctx {
        final Scene scene;
        final Map<String, Integer> ids = new HashMap<>();
        final List<UUID> owned = new ArrayList<>();
        final Map<String, Object> data = new HashMap<>();
        Integer mountedId;
        SourceAiMatchController match;
        private CompletableFuture<Void> continuousStart,continuousPause;
        boolean attackHeld;
        double ax, ay, az; // arena centre
        private final Map<KeyMapping, Boolean> held = new LinkedHashMap<>();
        private double renderGain, renderSpin;
        // A scene uses one frozen imported profile. Re-opening/parsing its
        // classpath JSON on every render is unnecessary I/O in media capture.
        private final SourceMouseProfile mouseProfile=SourceMouseProfile.load();
        private String renderCameraTarget;
        private double renderTargetYawOffset;
        private Vec3 cameraPos, cameraLook, previousCameraPos, previousCameraLook;
        private boolean renderCamera;
        Ctx(Scene scene) { this.scene = scene; }

        // ---- server side
        UnitEntity spawn(ServerLevel level, String name, String unit, double dx, double dz, float yaw) {
            var g = ModEntities.UNIT_ENTITY.get().create(level);
            if (g == null) throw new IllegalStateException("mech construction failed");
            g.setUnitId(unit);
            g.moveTo(ax + dx, ay, az + dz, yaw, 0);
            g.setYHeadRot(yaw); g.yBodyRot = yaw;
            g.addTag(ArenaTestFixtures.TAG); g.setPersistenceRequired();
            if (!level.addFreshEntity(g)) throw new IllegalStateException("mech admission failed " + unit);
            register(name, g);
            return g;
        }
        void register(String name, Entity e) { e.addTag(ArenaTestFixtures.TAG); owned.add(e.getUUID()); ids.put(name, e.getId()); }
        void centre(int floor) { ax = ArenaShowcaseArena.AX + 0.5; ay = floor; az = ArenaShowcaseArena.AZ + 0.5; }
        void mount(ServerPlayer p, UnitEntity g) {
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(g.getX(), g.getY(), g.getZ());
            p.setYRot(g.getYRot()); p.setXRot(0);
            if (!p.startRiding(g, true)) throw new IllegalStateException("mount rejected");
            mountedId = g.getId();
        }
        void cleanup(ServerPlayer p, ServerLevel level) {
            p.stopRiding();
            if (match != null) { match.close(); match = null; }
            for (var uuid : owned) { var e = level.getEntity(uuid); if (e != null) e.discard(); }
            var stray = new ArrayList<Entity>();
            for (var e : level.getAllEntities()) if (e != null && ArenaTestFixtures.owns(e)) stray.add(e);
            stray.forEach(Entity::discard);
        }

        // ---- client side
        boolean clientReady(Minecraft mc) {
            for (int id : ids.values()) if (mc.level.getEntity(id) == null) return false;
            if (mountedId != null) return mc.player.getVehicle() != null && mc.player.getVehicle().getId() == mountedId;
            return true;
        }
        boolean clientCleared(Minecraft mc) {
            if (mc.player.getVehicle() != null) return false;
            for (int id : ids.values()) if (mc.level.getEntity(id) != null) return false;
            return true;
        }
        Entity e(String name) { var id = ids.get(name); return id == null ? null : Minecraft.getInstance().level.getEntity(id); }
        UnitEntity mech() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }

        void beforeTick(Minecraft mc) { }
        boolean startContinuousMatch() {
            if(continuousStart==null)continuousStart=server(
                    Minecraft.getInstance(),(p,level)->{
                        if(match==null||!match.start())throw new IllegalStateException("continuous match start rejected");
                    });
            if(!continuousStart.isDone())return false;
            continuousStart.join();return true;
        }
        boolean finishContinuous(int t) {
            if(t<1260)return false;
            releaseAll(Minecraft.getInstance());
            if(continuousPause==null)continuousPause=server(
                    Minecraft.getInstance(),(p,level)->match.pausePracticeDecisions());
            if(!continuousPause.isDone())return false;
            continuousPause.join();
            boolean quiet=combatActors().size()==ids.size()&&combatActors().stream().allMatch(g->
                    !g.isSourceRespawning()&&g.getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.IDLE
                            &&g.getSourceScriptPostSequenceTicksRemaining()==0);
            int count=quiet?(int)data.getOrDefault("quiet-ticks",0)+1:0;
            data.put("quiet-ticks",count);
            if(t>1800&&!quiet)throw new IllegalStateException("continuous fight lacks a natural ending fence");
            return t>=1400&&count>=10;
        }
        void afterTick(Minecraft mc) {
            // Keep held mappings down (the hidden window never polls the physical devices).
            for (var e : held.entrySet()) if (e.getValue()) e.getKey().setDown(true);
            mc.options.keyAttack.setDown(attackHeld);
        }
        void press(KeyMapping k) {
            if(Boolean.TRUE.equals(held.get(k)))return;
            ArenaKeyboardFixture.key(k.getKey().getValue(), GLFW.GLFW_PRESS); held.put(k, true);
        }
        void release(KeyMapping k) {
            if(Boolean.TRUE.equals(held.get(k)))ArenaKeyboardFixture.key(k.getKey().getValue(), GLFW.GLFW_RELEASE);
            held.put(k, false); k.setDown(false);
        }
        void tap(KeyMapping k) { ArenaKeyboardFixture.key(k.getKey().getValue(), GLFW.GLFW_PRESS); ArenaKeyboardFixture.key(k.getKey().getValue(), GLFW.GLFW_RELEASE); }
        void slot(int s) { ArenaKeyboardFixture.tapSlot(s); }
        void lock() { KeyMapping.click(Minecraft.getInstance().options.keyPickItem.getKey()); }
        void attack(boolean down) {
            var key = Minecraft.getInstance().options.keyAttack;
            if (down && !attackHeld) { key.setDown(true); KeyMapping.click(key.getKey()); }
            if (!down) key.setDown(false);
            attackHeld = down;
        }
        void guard(boolean down) { var k = Minecraft.getInstance().options.keyUse; k.setDown(down); held.put(k, down); }
        void releaseAll(Minecraft mc) {
            for (var k : new ArrayList<>(held.keySet())) if (held.get(k)) {
                if (k == mc.options.keyUse) { k.setDown(false); held.put(k, false); } else release(k);
            }
            attack(false);
        }
        /** Showcase-only side "broadcast" camera framing the pilot and a target (the pilot still flies with real inputs). */
        void broadcast(String a, String b, double side, double height) { BROADCAST = new Object[]{this, a, b, side, height}; }
        void pilotCamera() { BROADCAST = null; }
        /** Double-tap a movement key and keep holding it (source boost dash input). */
        void dash(KeyMapping k, int t, int start) {
            // Directional input is polled by the entity, not latched by the
            // key callback. A same-callback press/release has no sampled edge.
            if (t == start) press(k);
            if (t == start + 2) release(k);
            if (t == start + 4) press(k);
        }

        /** Inject real MouseHandler motion toward an entity (yaw + pitch), like a player tracking a target. */
        void aim(String name, double gain, double yawOffset) {
            // Use the existing camera-driven helper, not the pilot eye as an
            // invented camera origin. Preserve the script's timing/gain and
            // explicit look-away yaw (e.g. its original 170-degree whip).
            renderCameraTarget = name; renderGain = gain; renderTargetYawOffset = yawOffset;
        }
        void beginRenderCommand() {
            if (renderCamera) {
                previousCameraPos = cameraPos;
                previousCameraLook = cameraLook;
            }
            renderGain = 0; renderSpin = 0; renderCamera = false;
            renderCameraTarget = null; renderTargetYawOffset = 0;
            ArenaShowcaseDirector.RAIL_CAMERA = null;
        }
        void camera(double x, double y, double z, double lx, double ly, double lz) {
            cameraPos = new Vec3(x, y, z);
            cameraLook = new Vec3(lx, ly, lz);
            if (previousCameraPos == null) {
                previousCameraPos = cameraPos;
                previousCameraLook = cameraLook;
            }
            renderCamera = true;
            ArenaShowcaseDirector.RAIL_CAMERA = new Object[]{this};
        }
        void renderMotion(float partialTick) {
            if (renderCameraTarget != null) {
                var target = e(renderCameraTarget); var mc = Minecraft.getInstance(); var g = mech();
                if (target != null && g != null) {
                    var camera = mc.gameRenderer.getMainCamera();
                    Vec3 d = target.getBoundingBox().getCenter().subtract(camera.getPosition());
                    double yaw = Math.toDegrees(Math.atan2(-d.x, d.z)) + renderTargetYawOffset;
                    double pitch = -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
                    double den = g.getSourceCameraInputScale() * (mouseProfile.mouseSettingRaw208() * 30.0 + 150.0);
                    injectMouse(Math.toRadians(Mth.wrapDegrees(yaw - camera.getYRot())) * den * renderGain / 3.0,
                            Math.toRadians(pitch - camera.getXRot()) * den * renderGain / 3.0);
                }
            }
            if (renderSpin != 0) injectMouse(renderSpin, 0);
        }
        void aimThroughCamera(String target, double gain) { aim(target, gain, 0); }
        void turn(float yaw, float pitch, double gain) {
            var mc = Minecraft.getInstance(); var g = mech(); if (g == null) return;
            var profile = mouseProfile;
            double den = g.getSourceCameraInputScale() * (profile.mouseSettingRaw208() * 30.0 + 150.0);
            double ey = Mth.wrapDegrees(yaw - mc.player.getYRot()), ep = pitch - mc.player.getXRot();
            double dx = Math.toRadians(ey) * den * gain, dy = Math.toRadians(ep) * den * gain;
            if (Math.abs(dx) < 0.5 && Math.abs(dy) < 0.5) return;
            injectMouse(dx, dy);
        }
        void spin(double dxPerTick) {
            // The script is evaluated at 20 Hz. Split the requested per-tick motion across
            // the three render frames instead of making one visible jump per game tick.
            renderSpin += dxPerTick / 3.0;
        }
        private void injectMouse(double dx, double dy) {
            var mc = Minecraft.getInstance();
            ((SourceMouseTestAccess) (Object) mc.mouseHandler).capsulearena$injectMouseMotion(dx, dy, 1.0 / 60.0);
        }
        void serverAsync(ServerAction a) { server(Minecraft.getInstance(), a); }
        /** Showcase only: keep a sparring target alive between hits so long takes are not cut short. */
        void topUp(int t, String... names) {
            if (t % 20 != 0) return;
            serverAsync((p, level) -> {
                for (var n : names) {
                    var id = ids.get(n); if (id == null) continue;
                    if (level.getEntity(id) instanceof UnitEntity g && g.isAlive() && g.getHealth() < g.getMaxHealth() * 0.45f)
                        g.setHealth(g.getMaxHealth());
                }
            });
        }
        void fullSp() {
            serverAsync((p, level) -> { if (p.getVehicle() instanceof UnitEntity g) g.setSourceSpForTest(30000); });
        }
    }

    // ------------------------------------------------------------------ broadcast camera
    static volatile Object[] BROADCAST;
    static volatile Object[] RAIL_CAMERA;
    private static Vec3 smoothPos, smoothLook;

    public record CameraView(Vec3 position, float yaw, float pitch) {}

    /** Expected capture identity declared by the arranged source weapon. */
    static int homingEvidenceWeapon(){
        return ctx!=null&&ctx.data.get("homingWeapon") instanceof Integer weapon?weapon:-1;
    }

    /** Called at Camera.setup TAIL, after vanilla and the production camera have positioned the eye. */
    public static CameraView cameraView(float partialTick) {
        if (!ArenaShowcaseRecorder.available() || ctx == null || phase != 2) return null;
        var rail = RAIL_CAMERA;
        if (rail != null) {
            var c = (Ctx) rail[0];
            if (c.cameraPos == null || c.cameraLook == null) return null;
            double a = Mth.clamp(partialTick, 0.0f, 1.0f);
            Vec3 pos = c.previousCameraPos.lerp(c.cameraPos, a);
            Vec3 look = c.previousCameraLook.lerp(c.cameraLook, a);
            return lookAt(pos, look);
        }
        var b = BROADCAST;
        // Mounted shots retain the production input/aim camera. A spectator
        // framing override must not invalidate the real cursor ray used by a weapon.
        if (Minecraft.getInstance().player != null && Minecraft.getInstance().player.getVehicle() != null) return null;
        if (b == null) { smoothPos = smoothLook = null; return null; }
        var c = (Ctx) b[0];
        var mc = Minecraft.getInstance();
        Entity me = mc.player.getVehicle() != null ? mc.player.getVehicle() : c.e((String) b[1]);
        Entity other = c.e((String) b[2]);
        if (me == null) return null;
        float pt = partialTick;
        Vec3 pa = me.getPosition(pt).add(0, 1.4, 0);
        Vec3 pb = other == null ? pa.add(Vec3.directionFromRotation(0, me.getYRot()).scale(8)) : other.getPosition(pt).add(0, 1.4, 0);
        Vec3 mid = pa.add(pb).scale(0.5), axis = pb.subtract(pa);
        double d = Math.max(4, axis.horizontalDistance());
        Vec3 dir = new Vec3(axis.x, 0, axis.z).normalize(), side = new Vec3(-dir.z, 0, dir.x).scale((double) b[3]);
        Vec3 pos = mid.add(side.scale(d * 0.62 + 5)).add(dir.scale(-d * 0.18)).add(0, (double) b[4], 0);
        Vec3 look = mid.add(0, -0.2, 0);
        smoothPos = smoothPos == null ? pos : smoothPos.lerp(pos, 0.12);
        smoothLook = smoothLook == null ? look : smoothLook.lerp(look, 0.2);
        return lookAt(smoothPos, smoothLook);
    }

    private static CameraView lookAt(Vec3 position, Vec3 look) {
        Vec3 v = look.subtract(position);
        return new CameraView(position, (float) Math.toDegrees(Math.atan2(-v.x, v.z)),
                (float) -Math.toDegrees(Math.atan2(v.y, v.horizontalDistance())));
    }

    // ------------------------------------------------------------------ shot catalogue
    private static Scene sparring(String label, String unit, String target, double distance, Script script) {
        return new Scene(label, (p, level, floor, c) -> {
            c.centre(floor);
            var me = c.spawn(level, "me", unit, 0, -distance / 2, 0);
            c.spawn(level, "target", target, 0, distance / 2, 180);
            c.mount(p, me);
        }, script);
    }

    /** Fire a selected slot at a parked target: aim, lock, select, press. */
    private static Script fire(int slot, int holdTicks, int shots, int spacing, int end) {
        return (c, t) -> {
            c.aim("target", 0.6, 0);
            c.topUp(t, "target");
            if (t == 12) c.lock();
            if (t == 16) c.slot(slot);
            for (int i = 0; i < shots; i++) {
                int s = 32 + i * spacing;
                if (t == s) c.attack(true);
                if (t == s + holdTicks) c.attack(false);
            }
            return t >= end;
        };
    }

    static {
        SHOTS.put("setup", () -> List.of(new Scene("arena", (p, level, floor, c) -> {
            ArenaShowcaseArena.build(level);
        }, (c, t) -> true).noRecord().warm(0)));
        SHOTS.put("teardown", () -> List.of(new Scene("arena", (p, level, floor, c) -> {
            ArenaShowcaseArena.teardown(level);
        }, (c, t) -> true).noRecord().warm(0)));
        SHOTS.put("lineup", ArenaShowcaseShots::lineup);
        SHOTS.put("movement", ArenaShowcaseShots::movement);
        SHOTS.put("health", ArenaShowcaseShots::health);
        SHOTS.put("homing", ArenaShowcaseShots::homing);
        SHOTS.put("unit15017_homing",ArenaShowcaseShots::unit15017Homing);
        SHOTS.put("unit15017_homing_warmup",()->ArenaShowcaseShots.unit15017Homing().stream().map(Scene::noRecord).toList());
        // A media-only prelude uses the exact same real-input scenes without
        // recording. Let ordinary JIT/material paths settle before a take;
        // neither game/source clocks nor any quality threshold is changed.
        SHOTS.put("homing_warmup", () -> ArenaShowcaseShots.homing().stream().map(Scene::noRecord).toList());
        SHOTS.put("stealth", ArenaShowcaseShots::ownerStealth);
        SHOTS.put("stealth_warmup", () -> ArenaShowcaseShots.ownerStealth().stream().map(Scene::noRecord).toList());
        for(String role:List.of("owner","reject","target","observer"))
            SHOTS.put("funnel_audio_"+role,()->ArenaShowcaseShots.funnelAudio(role));
        SHOTS.put("funnel_audio_warmup",()->java.util.stream.Stream.of("owner","reject","target","observer")
                .flatMap(role->ArenaShowcaseShots.funnelAudio(role).stream()).map(Scene::noRecord).toList());
        SHOTS.put("funnel_tail",ArenaShowcaseShots::funnelTailOcclusion);
        SHOTS.put("fang_placement",ArenaShowcaseShots::fangPlacement);
        SHOTS.put("fang_placement_warmup",()->ArenaShowcaseShots.fangPlacement().stream().map(Scene::noRecord).toList());
        SHOTS.put("vulcan_cycle",ArenaShowcaseShots::vulcanCycle);
        SHOTS.put("vulcan_cycle_warmup",()->ArenaShowcaseShots.vulcanCycle().stream().map(Scene::noRecord).toList());
        SHOTS.put("beam_cycle",ArenaShowcaseShots::beamCycle);
        SHOTS.put("hit_reactions", ArenaShowcaseShots::reactions);
        SHOTS.put("beam", ArenaShowcaseShots::beam);
        SHOTS.put("arsenal", ArenaShowcaseShots::arsenal);
        SHOTS.put("saber", ArenaShowcaseShots::saber);
        SHOTS.put("remote", ArenaShowcaseShots::remote);
        SHOTS.put("transform", ArenaShowcaseShots::transform);
        SHOTS.put("specials", ArenaShowcaseShots::specials);
        SHOTS.put("builtin_units", ArenaShowcaseShots::builtinUnits);
        SHOTS.put("duel", ArenaShowcaseShots::duel);
        SHOTS.put("battle", ArenaShowcaseShots::battle);
        SHOTS.put("continuous", ArenaShowcaseShots::continuous);
    }

    static Scene scene(String label, Arrange a, Script s) { return new Scene(label, a, s); }
    static Scene spar(String label, String unit, String target, double distance, Script script) { return sparring(label, unit, target, distance, script); }
    static Script shoot(int slot, int hold, int shots, int spacing, int end) { return fire(slot, hold, shots, spacing, end); }
    static String bank(String id) { return SourceRoomUnitBanks.bank(id) == null ? null : id; }
}
