package dev.capsulearena.showcase;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.test.UnattendedClientTestMode;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.system.MemoryUtil;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Promotional footage recorder. NOT a test, gate or receipt producer.
 *
 * <p>Only active inside the hidden, muted, input-isolated unattended client lane AND when the
 * launcher sets {@code ARENA_SHOWCASE_DIR}. It copies the production framebuffer (world, VFX and
 * HUD exactly as rendered) through a bounded pipe to compressed H.264 and logs played sounds with their
 * position, so the muted session's audio can be rebuilt afterwards from the mod's own OGG files.
 * Frames are stamped with the shot's game clock (client ticks + partial tick), so encoding
 * reproduces in-game timing even if capture briefly slows rendering.
 */
@EventBusSubscriber(modid = CapsuleArena.MODID, value = Dist.CLIENT)
public final class ArenaShowcaseRecorder {
    public static final int WIDTH = 1920, HEIGHT = 1080;
    // Capture a stable 30 Hz production stream. Camera rails and player input
    // are still updated at render cadence; this avoids forcing a 60 Hz readback
    // through heavy model/VFX frames and then filling the gaps with duplicates.
    private static final int CAPTURE_FPS = Integer.parseInt(System.getenv().getOrDefault("ARENA_SHOWCASE_CAPTURE_FPS", "30"));
    private static final double FRAME_STEP = 1.0 / CAPTURE_FPS;
    private static final String DIR = System.getenv("ARENA_SHOWCASE_DIR");
    private static final String ENCODER = System.getenv("ARENA_SHOWCASE_FFMPEG");
    private static jdk.jfr.Recording mediaProfile;
    private static String profileShot;
    @jdk.jfr.Name("capsulearena.RenderSpan")
    @jdk.jfr.Label("actual render section")
    @jdk.jfr.StackTrace(false)
    public static final class RenderSpan extends jdk.jfr.Event {
        public String section, shot;
        public int entityId;
        public double gameSeconds;
    }
    private static RenderSpan frameSpan;
    public static RenderSpan beginRenderSpan(String section, int entityId) {
        if (mediaProfile == null || !available()) return null;
        var event = new RenderSpan();
        event.section = section; event.entityId = entityId;
        event.shot = profileShot; event.gameSeconds = shot == null ? -1 : shotSeconds();
        event.begin();
        return event;
    }
    public static void endRenderSpan(RenderSpan event) {
        if (event != null) { event.end(); if (event.shouldCommit()) event.commit(); }
    }
    private static void beginMediaProfile(String name) throws IOException {
        if (!"1".equals(System.getenv("ARENA_SHOWCASE_PROFILE"))) return;
        if (mediaProfile != null) throw new IllegalStateException("media profile overlap");
        mediaProfile=new jdk.jfr.Recording();profileShot=name;
        jdk.jfr.FlightRecorder.register(RenderSpan.class);
        mediaProfile.enable(RenderSpan.class).withThreshold(java.time.Duration.ofMillis(2)).withoutStackTrace();
        mediaProfile.setMaxSize(32L*1024*1024);mediaProfile.setName("media "+name);
        for (String event : List.of("jdk.GarbageCollection","jdk.GCPhasePause","jdk.Compilation",
                "jdk.ThreadPark","jdk.FileRead","jdk.FileWrite","jdk.JavaMonitorEnter"))
            mediaProfile.enable(event).withThreshold(java.time.Duration.ofMillis(10));
        mediaProfile.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(50));
        mediaProfile.enable("jdk.NativeMethodSample").withPeriod(java.time.Duration.ofMillis(50));
        mediaProfile.start();
    }
    public static void prepareMediaProfile(String name) {
        if (!available() || !"1".equals(System.getenv("ARENA_SHOWCASE_PROFILE"))) return;
        try {open();beginMediaProfile(name);}
        catch(IOException error){throw new IllegalStateException("prepare media profile",error);}
    }
    private static void endMediaProfile() {
        if (mediaProfile==null) return;
        try {
            // Preserve the no-readback rehearsal baseline; recording must not
            // overwrite the observation that separates draw cost from capture.
            mediaProfile.stop();mediaProfile.dump(Path.of(DIR).resolve(profileShot+(shot==null?".rehearsal":"")+".jfr"));
        }catch(IOException error){throw new IllegalStateException("media profile dump",error);}
        finally{mediaProfile.close();mediaProfile=null;profileShot=null;}
    }
    private static final Map<String,org.apache.logging.log4j.Level> savedCaptureLogLevels = new java.util.LinkedHashMap<>();
    /** Media-process-only logging policy. Does not change source events,
     * played-sound observers, renderer timings, runtime limits or test gates. */
    public static void quietCaptureLogging() {
        if (!available() || !savedCaptureLogLevels.isEmpty()) return;
        for (String name : List.of("dev.capsulearena.client.MechVfx",
                "dev.capsulearena.animation.obs.ObsEventProcessor","dev.capsulearena.animation.obs.ObsDataStore",
                "dev.capsulearena.client.animation.AnimationBinding","dev.capsulearena.vfx.ZfxParser",
                "dev.capsulearena.vfx.ArenaEffectManager","dev.capsulearena.vfx.ArenaEffectRenderer")) {
            var logger=org.apache.logging.log4j.LogManager.getLogger(name);
            savedCaptureLogLevels.put(name,logger.getLevel());
            org.apache.logging.log4j.core.config.Configurator.setLevel(name,org.apache.logging.log4j.Level.WARN);
        }
    }
    private static final Map<String, List<double[]>> WINDOWS = loadWindows();
    private static final long MAX_BYTES = Long.parseLong(System.getenv().getOrDefault("ARENA_SHOWCASE_MAX_MIB", "1024")) * 1024L * 1024L;
    private static long completedBytes, mediaFrames;
    private static List<double[]> activeWindows = List.of();
    private static volatile String shot;
    private static volatile dev.capsulearena.network.FunnelInitializationSoundPayload lastFunnelInitialization;
    public static dev.capsulearena.network.FunnelInitializationSoundPayload lastFunnelInitialization(){return lastFunnelInitialization;}
    public static void observeFunnelReplay(dev.capsulearena.network.FunnelInitializationSoundPayload payload){
        if(shot==null)return;
        var row=new JsonObject();row.addProperty("event","funnel-original-notification-replayed");
        row.addProperty("shot",shot);row.addProperty("t",shotTicks/20.0);row.add("payload",SOUND_GSON.toJsonTree(payload));
        log(combatLog,row.toString());
    }
    private static int shotTicks;
    private static double lastCaptured = -1;
    private static long frames;
    private static Writer writer;
    private static String preparedShot;
    private static long skippedDesktopSwaps;
    private static BufferedWriter frameIndex, soundLog;
    private static BufferedWriter reactionLog;
    private static BufferedWriter combatLog;
    private static long lastCombatTick=Long.MIN_VALUE;
    private static final com.google.gson.Gson SOUND_GSON=new com.google.gson.GsonBuilder().serializeNulls().create();
    private static final PlaybackLifecycleLedger<com.mojang.blaze3d.audio.Channel,net.minecraft.client.resources.sounds.SoundInstance>
            SOUND_LIFECYCLE=new PlaybackLifecycleLedger<>(512);
    private static final Map<Long,SoundCaptureSink> SOUND_OWNERS=new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile SoundCaptureSink currentSoundSink;
    private static AutoCloseable soundSubscription;
    private static long soundClockTicks;
    private static volatile double soundClockSeconds;
    private static void publishSoundClock(){
        var mc=Minecraft.getInstance();
        soundClockSeconds=Math.max(soundClockSeconds,(soundClockTicks+mc.getTimer().getGameTimeDeltaPartialTick(true))/20.0);
    }
    private static final class SoundCaptureSink {
        final String shot;final double origin;final java.util.function.Consumer<JsonObject> output;
        final Map<Long,Double> starts=new java.util.LinkedHashMap<>();boolean closed;
        SoundCaptureSink(String shot,java.util.function.Consumer<JsonObject> output){this.shot=shot;this.output=output;origin=soundClockTicks/20.0;}
        synchronized void play(PlaybackLifecycleLedger.Event<com.mojang.blaze3d.audio.Channel,net.minecraft.client.resources.sounds.SoundInstance> event){
            if(closed)return;long id=event.playback().id();double t=Math.max(0,soundClockSeconds-origin);
            starts.put(id,t);SOUND_OWNERS.put(id,this);
            output.accept(soundPlayRow(event.playback().sound(),id,shot,t,event.observedNanos()));
        }
        synchronized void stop(long id,String reason,long nanos){
            Double start=starts.remove(id);if(start==null)return;
            var row=new JsonObject();row.addProperty("event","stop");row.addProperty("id",id);row.addProperty("shot",shot);
            row.addProperty("t",Math.max(start,soundClockSeconds-origin));row.addProperty("reason",reason);row.addProperty("observedNanos",nanos);output.accept(row);
        }
        synchronized double boundary(){
            closed=true;double t=Math.max(0,soundClockSeconds-origin);
            for(double start:starts.values())t=Math.max(t,start);
            for(long id:List.copyOf(starts.keySet())){
                var row=new JsonObject();row.addProperty("event","stop");row.addProperty("id",id);row.addProperty("shot",shot);
                row.addProperty("t",t);row.addProperty("reason","capture-boundary");row.addProperty("observedNanos",System.nanoTime());output.accept(row);SOUND_OWNERS.remove(id,this);
            }
            starts.clear();var end=new JsonObject();end.addProperty("event","lifecycle-end");end.addProperty("shot",shot);end.addProperty("t",t);
            end.addProperty("observedNanos",System.nanoTime());output.accept(end);return t;
        }
    }
    private static void beginSoundObservation(String name,java.util.function.Consumer<JsonObject> output){
        if(currentSoundSink!=null||soundSubscription!=null)throw new IllegalStateException("sound recording scope overlap");
        SOUND_LIFECYCLE.clearFailure();soundClockSeconds=(soundClockTicks+Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true))/20.0;
        currentSoundSink=new SoundCaptureSink(name,output);
        var begin=new JsonObject();begin.addProperty("event","lifecycle-begin");begin.addProperty("shot",name);begin.addProperty("t",0);
        // A preparation/landing channel can precede this observer. Preserve an
        // absolute bound; never require it to have played inside this capture.
        begin.addProperty("observedNanos",System.nanoTime());
        begin.addProperty("schemaVersion",2);begin.addProperty("scope","source callbacks and actual host channel terminals within this capture scope");output.accept(begin);
        soundSubscription=SOUND_LIFECYCLE.listen(event->{
            if(event.event().equals("play")){var sink=currentSoundSink;if(sink!=null)sink.play(event);}
            else{var sink=SOUND_OWNERS.remove(event.playback().id());if(sink!=null)sink.stop(event.playback().id(),event.reason(),event.observedNanos());}
        });
    }
    private static double endSoundObservation(){
        publishSoundClock();var sink=currentSoundSink;currentSoundSink=null;
        double t=sink==null?shotSeconds():sink.boundary();
        if(soundSubscription!=null)try{soundSubscription.close();}catch(Exception error){throw new IllegalStateException(error);}finally{soundSubscription=null;}
        if(!SOUND_LIFECYCLE.failure().isEmpty())throw new IllegalStateException("sound lifecycle observer failed: "+SOUND_LIFECYCLE.failure());
        return t;
    }
    /** Passive test observer for this exact recorder path. It neither starts
     * audio/video capture nor changes gameplay, sound, gain or desktop input. */
    public static AutoCloseable beginSoundLifecycleAudit(String name,java.util.function.Consumer<JsonObject> output){
        if(!Boolean.getBoolean("capsulearena.tests.unattended")||shot!=null||available())
            throw new IllegalStateException("sound audit requires isolated non-media unattended client");
        beginSoundObservation(name,output);return ()->endSoundObservation();
    }
    public static String soundLifecycleFailure(){return SOUND_LIFECYCLE.failure();}
    public static boolean soundLifecycleObserving(){return SOUND_LIFECYCLE.observing();}
    public static void onSoundChannelTerminal(com.mojang.blaze3d.audio.Channel channel,String reason){
        SOUND_LIFECYCLE.stopped(channel,reason,System.nanoTime());
    }

    private ArenaShowcaseRecorder() {}

    private static Map<String, List<double[]>> loadWindows() {
        var result = new HashMap<String, List<double[]>>();
        if (DIR == null || DIR.isBlank()) return result;
        String plan = System.getenv("ARENA_SHOWCASE_CAPTURE_PLAN");
        if (plan == null || plan.isBlank()) throw new IllegalStateException("showcase requires an explicit capture plan");
        try {
            var root = JsonParser.parseString(Files.readString(Path.of(plan))).getAsJsonObject();
            for (var element : root.getAsJsonArray("items")) {
                var item = element.getAsJsonObject();
                if (!item.has("shot")) continue;
                // Small edit handles only; the rest of the choreography is performed without capture.
                double from = Math.max(0, item.get("in").getAsDouble() - 0.2);
                double to = item.get("out").getAsDouble() + 0.2;
                result.computeIfAbsent(item.get("shot").getAsString(), k -> new ArrayList<>()).add(new double[]{from, to});
            }
        } catch (IOException e) { throw new IllegalStateException("cannot read showcase capture plan", e); }
        return result;
    }

    public static boolean available() {
        return DIR != null && !DIR.isBlank() && UnattendedClientTestMode.enabled();
    }
    /** Never skip a real player's presentation or weaken desktop isolation. */
    public static boolean skipDesktopPresentation(long window) {
        if (!available()) return false;
        if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) != GLFW.GLFW_FALSE
                || GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) != GLFW.GLFW_FALSE)
            throw new IllegalStateException("Offscreen media context became visible or focused");
        skippedDesktopSwaps++;
        return true;
    }
    public static String shot() { return shot; }
    public static double shotSeconds() { return shotTicks / 20.0; }
    private static final java.util.Set<String> reticleCaptures=new java.util.HashSet<>();
    private static final java.util.Set<Integer> observedMapEffects=new java.util.LinkedHashSet<>();
    private static com.mojang.blaze3d.platform.NativeImage reticleBefore;
    private static JsonObject reticleObservation;
    /** Passive before/after readback of this one production pass in the existing
     * reported saber scene. No render-state sentinels,mode/target setters or
     * alternate renderer;each settled mode/action phase is captured only once. */
    public static void beforeTargetReticleRender(dev.capsulearena.entity.UnitEntity owner,
            dev.capsulearena.hud.ArenaTargetReticlePlan.Plan plan,
            net.minecraft.world.phys.Vec3 worldCenter,net.minecraft.client.Camera camera){
        if(!available()||!"saber.combo".equals(shot)||plan.scale()!=1.0f)return;
        String phase=plan.mode().name()+"-"+owner.getSyncedAttackFsmState().name();
        if(reticleCaptures.contains(phase))return;
        if(reticleBefore!=null)throw new IllegalStateException("reticle observation overlap");
        var row=new JsonObject();row.addProperty("event","target-reticle-pass");row.addProperty("shot",shot);
        row.addProperty("phase",phase);row.addProperty("t",shotSeconds());row.addProperty("tick",owner.level().getGameTime());
        row.addProperty("owner",owner.getId());row.addProperty("target",plan.targetEntityId());
        row.add("plan",SOUND_GSON.toJsonTree(plan));row.add("worldCenter",SOUND_GSON.toJsonTree(worldCenter));
        var target=owner.level().getEntity(plan.targetEntityId());
        if(target instanceof dev.capsulearena.entity.UnitEntity targetUnit){
            row.addProperty("targetUnit",targetUnit.getUnitId());
            row.addProperty("targetSceneScaleRaw",targetUnit.getSourceModelBaseScaleRaw());
            row.add("targetPosition",SOUND_GSON.toJsonTree(targetUnit.position()));
            var resource=dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedModel(targetUnit.getId());
            if(resource!=null){
                row.addProperty("targetRenderedModel",resource.toString());
                var model=dev.capsulearena.client.model.ArenaModelManager.getModel(resource);
                if(model!=null)row.add("targetCommonBounds",SOUND_GSON.toJsonTree(model.getSourceCommonBounds()));
            }
        }
        row.add("cameraPosition",SOUND_GSON.toJsonTree(camera.getPosition()));
        row.addProperty("cameraYaw",camera.getYRot());row.addProperty("cameraPitch",camera.getXRot());
        row.add("cameraRotation",SOUND_GSON.toJsonTree(new float[]{camera.rotation().x(),camera.rotation().y(),camera.rotation().z(),camera.rotation().w()}));
        row.add("projection",SOUND_GSON.toJsonTree(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix().get(new float[16])));
        row.add("modelView",SOUND_GSON.toJsonTree(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix().get(new float[16])));
        row.addProperty("framebufferWidth",Minecraft.getInstance().getMainRenderTarget().width);
        row.addProperty("framebufferHeight",Minecraft.getInstance().getMainRenderTarget().height);
        row.addProperty("passive",true);row.addProperty("renderStateInjected",false);
        reticleObservation=row;
        reticleBefore=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    public static void observeTargetReticleDrawPolicy(){
        if(reticleBefore==null)return;
        var shader=com.mojang.blaze3d.systems.RenderSystem.getShader();var policy=new JsonObject();
        policy.addProperty("shader",shader==null?"null":shader.getName());
        policy.addProperty("texture0",com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(0));
        policy.addProperty("alphaRef",shader==null||shader.getUniform("AlphaRef")==null?-1:shader.getUniform("AlphaRef").getFloatBuffer().get(0));
        policy.addProperty("depthTest",GL11.glIsEnabled(GL11.GL_DEPTH_TEST));policy.addProperty("depthWrite",GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK));
        policy.addProperty("blend",GL11.glIsEnabled(GL11.GL_BLEND));policy.addProperty("cull",GL11.glIsEnabled(GL11.GL_CULL_FACE));
        policy.addProperty("stripCount",reticleObservation.getAsJsonObject("plan").getAsJsonArray("strips").size());
        reticleObservation.add("actualDrawPolicy",policy);
    }
    public static void afterTargetReticleRender(){
        if(reticleBefore==null)return;
        try(var after=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            String phase=reticleObservation.get("phase").getAsString();
            Path beforePath=Path.of(DIR).resolve("reticle-"+phase+"-before.png"),afterPath=Path.of(DIR).resolve("reticle-"+phase+"-after.png");
            int changed=0;for(int y=0;y<after.getHeight();y++)for(int x=0;x<after.getWidth();x++)
                if((after.getPixelRGBA(x,y)&0xffffff)!=(reticleBefore.getPixelRGBA(x,y)&0xffffff))changed++;
            reticleBefore.writeToFile(beforePath);after.writeToFile(afterPath);
            reticleObservation.addProperty("changedPixels",changed);
            reticleObservation.addProperty("before",beforePath.getFileName().toString());reticleObservation.addProperty("after",afterPath.getFileName().toString());
            reticleObservation.addProperty("beforeSha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(beforePath))));
            reticleObservation.addProperty("afterSha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(afterPath))));
            log(combatLog,reticleObservation.toString());reticleCaptures.add(phase);
        }catch(Exception error){throw new IllegalStateException("passive target-reticle capture failed",error);}
        finally{reticleBefore.close();reticleBefore=null;reticleObservation=null;}
    }
    public static void observeFunnelTailCamera(String phase,int actorId){
        if(shot==null||!shot.startsWith("funnel_tail."))return;
        var row=new JsonObject();row.addProperty("event","funnel-tail-camera-phase");row.addProperty("phase",phase);
        row.addProperty("shot",shot);row.addProperty("t",shotSeconds());row.addProperty("actor",actorId);log(combatLog,row.toString());
    }
    /** Passive attribution at a fixed one-in-twelve world-frame stride,not a
     * renderer toggle or a search for visually preferable frames. */
    public static boolean traceRenderSubmissions(){
        return available()&&"1".equals(System.getenv("ARENA_SHOWCASE_TRACE_SUBMISSIONS"))
                &&shot!=null&&(shot.startsWith("funnel_audio_owner.")||shot.startsWith("funnel_tail.")||shot.equals("specials.unit15001-map"))
                &&dev.capsulearena.client.renderer.UnitMeshRenderer.latestWorldModelFrameSerial()%12==0;
    }

    /** Resize the hidden target and allocate readback buffers at the fixture
     * boundary, not while a battle is already advancing. No frame is captured. */
    public static void prepareCaptureSurface() {
        if(!available())return;
        ensureWindowSize();
        ensurePbos();
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER,0);
    }

    /** Encoder process creation/direct allocation belongs to idle fixture
     * warm-up, not a live attack's first tick (JFR observed ProcessImpl.create). */
    public static void prepareShot(String name) {
        if (!available()) return;
        if (name.equals(preparedShot)) return;
        if (writer != null || shot != null) throw new IllegalStateException("showcase encoder overlap");
        try {
            open();
            ensureWindowSize();
            if (WINDOWS.getOrDefault(name, List.of()).isEmpty())
                throw new IllegalStateException("shot absent from capture plan: " + name);
            if (ENCODER == null || ENCODER.isBlank()) throw new IllegalStateException("showcase encoder path missing");
            if (!name.matches("[a-z0-9._-]+")) throw new IllegalStateException("invalid showcase shot name");
            writer = new Writer(Path.of(DIR).resolve(name + ".capture.mp4"));
            preparedShot = name;
        } catch (IOException error) { throw new IllegalStateException("showcase encoder prepare failed", error); }
    }

    /** Start recording a named shot (each shot starts its own clock). */
    public static void begin(String name) {
        if (!available()) return;
        prepareShot(name);
        try {
            activeWindows = WINDOWS.get(name);
            preparedShot = null;
            if (mediaProfile==null) beginMediaProfile(name);
            CapsuleArena.LOGGER.info("[Arena media JVM] gc={} heapMaxMiB={} processors={} captureFps={}",
                    java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream()
                            .map(java.lang.management.GarbageCollectorMXBean::getName).toList(),
                    Runtime.getRuntime().maxMemory()/(1024*1024),Runtime.getRuntime().availableProcessors(),CAPTURE_FPS);
            mediaFrames = 0;
            shot = name; shotTicks = 0; lastCaptured = -1; lastFunnelInitialization=null;
            reticleCaptures.clear();observedMapEffects.clear();
            beginSoundObservation(name,row->log(soundLog,row.toString()));
            log(frameIndex, "{\"event\":\"begin\",\"shot\":\"" + name + "\",\"frame\":" + frames + ",\"format\":\"h264\",\"origin\":0,\"fps\":" + CAPTURE_FPS + "}");
            CapsuleArena.LOGGER.info("[Arena showcase] recording shot {}", name);
        } catch (IOException e) {
            throw new IllegalStateException("showcase recorder open failed", e);
        }
    }

    public static void end() {
        if(reticleBefore!=null){reticleBefore.close();reticleBefore=null;reticleObservation=null;throw new IllegalStateException("reticle capture did not reach its after-pass fence");}
        reticleCaptures.clear();observedMapEffects.clear();
        endMediaProfile();
        if (shot == null) {
            if (writer != null) writer.abortPrepared();
            writer = null; preparedShot = null;
            return;
        }
        double soundBoundary=endSoundObservation();
        log(frameIndex, "{\"event\":\"end\",\"shot\":\"" + shot + "\",\"frame\":" + frames + ",\"t\":" + soundBoundary + "}");
        drainPbos();
        try {
            writer.close();
            completedBytes += Files.size(writer.file);
            writer = null;
        } catch (IOException e) { throw new IllegalStateException("showcase encoder finalization failed", e); }
        CapsuleArena.LOGGER.info("[Arena showcase] finished shot {} at {}s, total frames {}, fps {}", shot, shotSeconds(), frames, Minecraft.getInstance().getFps());
        shot = null;
        flush();
    }

    /** Free-form markers (e.g. "special-start") for the editor. */
    public static void mark(String label) {
        if (shot == null) return;
        log(frameIndex, "{\"event\":\"mark\",\"shot\":\"" + shot + "\",\"label\":\"" + label + "\",\"t\":" + shotSeconds() + "}");
    }

    public static void close() {
        end();
        if (available()) CapsuleArena.LOGGER.info("[Arena media presentation] skippedDesktopSwaps={} scope=hidden-offscreen-framebuffer-only", skippedDesktopSwaps);
        savedCaptureLogLevels.forEach(org.apache.logging.log4j.core.config.Configurator::setLevel);
        savedCaptureLogLevels.clear();
        try {
            if (writer != null) writer.close();
            if (frameIndex != null) frameIndex.close();
            if (soundLog != null) soundLog.close();
            if (reactionLog != null) reactionLog.close();
            if (combatLog != null) combatLog.close();
        } catch (IOException e) {
            CapsuleArena.LOGGER.warn("[Arena showcase] close failed", e);
        }
        writer = null; frameIndex = soundLog = reactionLog = null;
        combatLog=null;
    }

    private static void open() throws IOException {
        if (frameIndex != null) return;
        Path dir = Path.of(DIR);
        Files.createDirectories(dir);
        frameIndex = Files.newBufferedWriter(dir.resolve("frames.jsonl"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        soundLog = Files.newBufferedWriter(dir.resolve("sounds.jsonl"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        reactionLog = Files.newBufferedWriter(dir.resolve("reactions.jsonl"), StandardCharsets.UTF_8,
                  StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        combatLog=Files.newBufferedWriter(dir.resolve("combat.jsonl"),StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }

    /** The hidden test window is resized to 1080p; it stays hidden and unfocused. */
    private static void ensureWindowSize() {
        var window = Minecraft.getInstance().getWindow();
        if (window.getWidth() != WIDTH || window.getHeight() != HEIGHT)
            GLFW.glfwSetWindowSize(window.getWindow(), WIDTH, HEIGHT);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if(available()||currentSoundSink!=null){if(mc.level!=null&&!mc.isPaused())soundClockTicks++;publishSoundClock();}
        if (shot == null) return;
        if (mc.level != null && !mc.isPaused()) shotTicks++;
        ensureWindowSize();
    }

    /** Passive birth observation, before the first server movement update.
     * Captures the actual configured velocity/target; never supplies either. */
    private static boolean homingEvidenceShot(String name){
        return name!=null&&(name.startsWith("homing.")||name.startsWith("unit15017_homing."));
    }
    private static boolean ordinaryBurstEvidenceShot(String name){
        return name!=null&&(name.startsWith("vulcan_cycle.")||name.equals("hit_reactions.burst")||name.equals("beam_cycle.click"));
    }
    private static boolean rushEvidenceShot(String name){
        return name!=null&&name.startsWith("specials.unit15018-rush");
    }
    private static void appendRushObservation(JsonObject row,dev.capsulearena.entity.UnitEntity actor){
        row.addProperty("uuid",actor.getUUID().toString());
        row.addProperty("profile",actor.getActiveCombatProfileId());
        var slot=actor.getAttackFSM().getWeaponSlot(3);
        row.addProperty("weapon",slot==null?-1:slot.getSourceWeaponId());
        row.addProperty("claim",slot==null?"":slot.getSourceProfile().claimStatus());
        row.addProperty("rushPhase",actor.getRushPhase().name());
        row.addProperty("rushTarget",actor.getRushTargetId());
        row.addProperty("rushSourceUpdate",actor.getObservedRushSourceUpdate());
        row.addProperty("rushMotionFrame",actor.getObservedRushSourceMotionFrame());
        row.add("position",SOUND_GSON.toJsonTree(actor.position()));
        row.add("velocity",SOUND_GSON.toJsonTree(actor.getDeltaMovement()));
        row.addProperty("yaw",actor.getYRot());
        row.addProperty("clientCombatTravels",actor.getClientCombatTravelCount());
        row.addProperty("playbackAnimation",actor.getCombatPlaybackAnimationId());
        row.addProperty("playbackAction",actor.getCombatPlaybackSourceAction());
    }
    @SubscribeEvent
    public static void onRushTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        String selected=shot;
        if(!rushEvidenceShot(selected)||event.getEntity().level().isClientSide
                ||!(event.getEntity() instanceof dev.capsulearena.entity.UnitEntity actor)
                ||!actor.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG))return;
        var row=new JsonObject();row.addProperty("event","server-rush-tick");
        row.addProperty("shot",selected);row.addProperty("tick",actor.level().getGameTime());
        row.addProperty("observedNanos",System.nanoTime());
        row.addProperty("id",actor.getId());row.addProperty("unit",actor.getUnitId());
        row.addProperty("state",actor.getAttackFSM().getCurrentState().name());
        row.addProperty("sequence",actor.getCombatActionSequence());
        appendRushObservation(row,actor);log(combatLog,row.toString());
    }
    @SubscribeEvent
    public static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        String selected=shot;
        if(selected==null||!(homingEvidenceShot(selected)||selected.startsWith("stealth.")||selected.startsWith("funnel_audio_")||selected.startsWith("fang_placement.")||ordinaryBurstEvidenceShot(selected))||event.getLevel().isClientSide()
                ||!(event.getEntity() instanceof dev.capsulearena.entity.ArenaProjectileEntity projectile)
                ||!(projectile.getOwner() instanceof dev.capsulearena.entity.UnitEntity owner)
                ||!owner.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG))return;
        var row=new JsonObject();row.addProperty("event","server-projectile-birth");
        row.addProperty("shot",selected);row.addProperty("t",shotTicks/20.0);
        row.addProperty("tick",event.getLevel().getGameTime());
        row.addProperty("id",projectile.getId());row.addProperty("uuid",projectile.getUUID().toString());
        row.addProperty("owner",owner.getId());row.addProperty("weapon",projectile.getSourceWeaponId());
        if(ordinaryBurstEvidenceShot(selected)){
            row.addProperty("impactOnly",projectile.isImpactOnly());
            row.addProperty("ownerMotionGeneration",owner.getOwnerAxisMotionGeneration());
            row.addProperty("sourceUpdate",owner.getOwnerAxisActionSourceUpdate());
            row.addProperty("sourcePrimary",owner.getAttackFSM().usesSourcePrimaryMessages());
            row.addProperty("sourcePointCount",owner.getAttackFSM().getSourcePrimaryMessageCount());
            row.addProperty("member",projectile.getSourceAttackMember());
            row.addProperty("visualOnly",projectile.isSourceVisualOnly());
            row.addProperty("state",owner.getAttackFSM().getCurrentState().name());
            row.addProperty("actionSequence",owner.getCombatActionSequence());
            row.addProperty("playbackSequence",owner.getCombatPlaybackSequence());
            row.addProperty("playbackRateBits",Float.floatToRawIntBits(owner.getSourceCombatPlaybackRate()));
            row.addProperty("playbackEntryRateBits",Float.floatToRawIntBits(owner.getSourceCombatPlaybackEntryRate()));
            row.addProperty("selectedSlot",owner.getWeaponSlot());
            row.add("shotKey",SOUND_GSON.toJsonTree(projectile.getOrdinaryShotKey()));
        }
        if(homingEvidenceShot(selected)){
            row.addProperty("declaredWeapon",ArenaShowcaseDirector.homingEvidenceWeapon());
            row.addProperty("ownerLockedTarget",owner.getLockedTargetId());
            row.addProperty("impactOnly",projectile.isImpactOnly());
            row.addProperty("delivery",projectile.getDeliveryKind().name());
        }
        if(selected.startsWith("funnel_audio_")){
            row.addProperty("observedNanos",System.nanoTime());row.addProperty("ownerUuid",owner.getUUID().toString());
            row.addProperty("ownerUnit",owner.getUnitId());
            row.addProperty("delivery",projectile.getDeliveryKind().name());
            row.addProperty("impactOnly",projectile.isImpactOnly());
        }
        row.addProperty("target",projectile.getSourceFunnelTargetId());
        if(selected.startsWith("stealth."))row.add("ownerStatusIds",SOUND_GSON.toJsonTree(owner.getSourceCombatItemStatusIds()));
        row.add("position",SOUND_GSON.toJsonTree(projectile.position()));
        row.add("velocity",SOUND_GSON.toJsonTree(projectile.getDeltaMovement()));
        if(selected.startsWith("fang_placement."))appendFangObservation(row,projectile,true);
        var target=event.getLevel().getEntity(projectile.getSourceFunnelTargetId());
        if(target!=null)row.add("targetPosition",SOUND_GSON.toJsonTree(target.getBoundingBox().getCenter()));
        log(combatLog,row.toString());
    }

    private static boolean placementActor(net.minecraft.world.entity.Entity entity){
        return shot!=null&&shot.startsWith("fang_placement.")
                &&entity instanceof dev.capsulearena.entity.ArenaProjectileEntity actor
                &&(actor.getSourceWeaponId()==42957||actor.getSourceWeaponId()==45419)
                &&!actor.isImpactOnly()&&actor.getOwner() instanceof dev.capsulearena.entity.UnitEntity owner
                &&owner.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG);
    }
    private static void appendFangObservation(JsonObject row,dev.capsulearena.entity.ArenaProjectileEntity actor,boolean server){
        row.addProperty("fangId",actor.getSourceFangId());row.addProperty("state",actor.getSourceFangState().name());
        row.addProperty("model",actor.getProjectileModelPath());row.addProperty("attacks",actor.getSourceFangAttackCount());
        row.addProperty("contacts",actor.getSourceFangContactCount());
        row.add("forward",SOUND_GSON.toJsonTree(actor.getSourceModelForward()));
        row.add("secondary",SOUND_GSON.toJsonTree(actor.getSourceModelSecondary()));
        // Waypoint/delay fields are server-owned,not synchronized client views.
        if(server){row.addProperty("waypointIndex",actor.getFangWaypointIndex());
            row.addProperty("primaryDelay",actor.getFangDelayPrimaryRemainingRaw());
            row.addProperty("secondaryDelay",actor.getFangDelaySecondaryRemainingRaw());}
    }
    @SubscribeEvent
    public static void onFangTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event){
        var entity=event.getEntity();if(entity.level().isClientSide||!placementActor(entity))return;
        observeServerFang((dev.capsulearena.entity.ArenaProjectileEntity)entity,"server-fang-tick");
    }
    @SubscribeEvent
    public static void onFangLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event){
        if(event.getLevel().isClientSide()||!placementActor(event.getEntity()))return;
        observeServerFang((dev.capsulearena.entity.ArenaProjectileEntity)event.getEntity(),"server-fang-leave");
    }
    private static void observeServerFang(dev.capsulearena.entity.ArenaProjectileEntity actor,String event){
        var row=new JsonObject();row.addProperty("event",event);row.addProperty("shot",shot);
        row.addProperty("t",shotTicks/20.0);row.addProperty("tick",actor.level().getGameTime());
        row.addProperty("id",actor.getId());row.addProperty("uuid",actor.getUUID().toString());
        row.addProperty("weapon",actor.getSourceWeaponId());row.addProperty("target",actor.getSourceFunnelTargetId());
        row.addProperty("removal",String.valueOf(actor.getRemovalReason()));
        row.add("position",SOUND_GSON.toJsonTree(actor.position()));row.add("velocity",SOUND_GSON.toJsonTree(actor.getDeltaMovement()));
        appendFangObservation(row,actor,true);log(combatLog,row.toString());
    }

    @SubscribeEvent
    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if(available()||currentSoundSink!=null)publishSoundClock();
        frameSpan = beginRenderSpan("frame", -1);
        if (available()) ArenaShowcaseDirector.renderFrame(
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Post event) {
        try { captureRenderFrame(event); }
        finally { endRenderSpan(frameSpan); frameSpan = null; }
    }

    private static void captureRenderFrame(RenderFrameEvent.Post event) {
        if (shot == null || writer == null) return;
        var mc = Minecraft.getInstance();
        var target = mc.getMainRenderTarget();
        if (target.width != WIDTH || target.height != HEIGHT) return;
        double t = (shotTicks + event.getPartialTick().getGameTimeDeltaPartialTick(true)) / 20.0;
        if (activeWindows.stream().noneMatch(w -> t >= w[0] && t <= w[1])) return;
        if (mediaFrames % 30 == 0) writer.checkBudget();
        // Fixed 30 Hz grid on the game clock (half-render-frame tolerance).
        if (lastCaptured >= 0 && t < lastCaptured + FRAME_STEP - 0.45 / 60.0) return;
        lastCaptured = lastCaptured < 0 ? t : Math.max(lastCaptured + FRAME_STEP, t - FRAME_STEP);
        readback(target.getColorTextureId());
        var camera = mc.gameRenderer.getMainCamera();
        var p = camera.getPosition();
        // JFR sampled DecimalFormat initialization on the render thread in a
        // rejected take. Keep the same precision/fields without a per-frame
        // Locale/Formatter/DecimalFormatSymbols construction.
        log(frameIndex,"{\"event\":\"frame\",\"shot\":\""+shot+"\",\"frame\":"+frames
                +",\"media_frame\":"+mediaFrames+",\"t\":"+rounded(t,100000)
                +",\"epoch_ms\":"+System.currentTimeMillis()+",\"cam\":["+rounded(p.x,1000)
                +","+rounded(p.y,1000)+","+rounded(p.z,1000)+"],\"yaw\":"+rounded(camera.getYRot(),100)
                +",\"pitch\":"+rounded(camera.getXRot(),100)+"}");
        frames++;
        mediaFrames++;
        if(traceRenderSubmissions()){
            var attribution=new JsonObject();attribution.addProperty("event","actual-render-submissions");
            attribution.addProperty("shot",shot);attribution.addProperty("t",t);
            attribution.addProperty("mediaFrame",mediaFrames-1);
            attribution.addProperty("worldFrame",dev.capsulearena.client.renderer.UnitMeshRenderer.latestWorldModelFrameSerial());
            attribution.add("draws",dev.capsulearena.test.ArenaStreakSubmissionTrace.frame());
            attribution.add("retention",dev.capsulearena.test.ArenaStreakSubmissionTrace.retention());
            log(combatLog,attribution.toString());
        }
        if(mc.level.getGameTime()!=lastCombatTick) {
            lastCombatTick=mc.level.getGameTime();var row=new JsonObject();
            row.addProperty("shot",shot);row.addProperty("t",t);row.addProperty("tick",lastCombatTick);
            if(shot.startsWith("funnel_tail.")){
                row.addProperty("worldFrame",dev.capsulearena.client.renderer.UnitMeshRenderer.latestWorldModelFrameSerial());
                row.addProperty("cameraFrames",dev.capsulearena.client.camera.ArenaCameraController.appliedFrames());
            }
            if(shot.startsWith("funnel_audio_"))row.addProperty("observedNanos",System.nanoTime());
            row.addProperty("retainedEffects",dev.capsulearena.vfx.ArenaEffectManager.getInstance().activeEffectCount());
            row.addProperty("liveParticles",dev.capsulearena.vfx.ArenaEffectManager.getInstance().totalParticleCount());
            var actors=new com.google.gson.JsonArray();
            for(var actor:ArenaShowcaseDirector.combatActors()) {
                var a=new JsonObject();a.addProperty("id",actor.getId());a.addProperty("unit",actor.getUnitId());
                a.addProperty("hp",actor.getHealth());a.addProperty("state",actor.getSyncedAttackFsmState().name());
                a.addProperty("lastHitWeapon",actor.getLastHitWeaponId());
                a.addProperty("slot",actor.getWeaponSlot());a.addProperty("action",actor.getCombatAnimationToken());
                a.addProperty("sequence",actor.getCombatActionSequence());a.addProperty("hitSequence",actor.getHitReactionSequence());
                a.addProperty("respawning",actor.isSourceRespawning());a.addProperty("respawnSequence",actor.getSourceRespawnSequence());
                a.addProperty("sp",actor.getSourceSp());a.addProperty("tailTicks",actor.getSourceScriptPostSequenceTicksRemaining());
                if(rushEvidenceShot(shot)){
                    appendRushObservation(a,actor);
                    a.addProperty("riddenByViewer",mc.player.getVehicle()==actor);
                    a.addProperty("attackHeld",mc.options.keyAttack.isDown());
                    a.addProperty("replicatedSourceUpdate",actor.getReplicatedCombatAnimationSourceUpdates());
                    row.add("cameraPosition",SOUND_GSON.toJsonTree(camera.getPosition()));
                }
                if(ordinaryBurstEvidenceShot(shot)||shot.equals("specials.unit15001-map")){
                    a.addProperty("riddenByViewer",mc.player.getVehicle()==actor);
                    a.addProperty("attackHeld",mc.options.keyAttack.isDown());
                    a.addProperty("ownerMotionGeneration",actor.getOwnerAxisMotionGeneration());
                    a.addProperty("playbackSequence",actor.getCombatPlaybackSequence());
                    a.addProperty("ownerMotionSourceUpdate",actor.getOwnerAxisActionSourceUpdate());
                    a.addProperty("replicatedSourceUpdate",actor.getReplicatedCombatAnimationSourceUpdates());
                    a.addProperty("movementState",actor.getMovementState());
                    a.addProperty("rangedInitMovement",actor.getSourceRangedInitMovementState().name());
                    a.add("position",SOUND_GSON.toJsonTree(actor.position()));
                    a.addProperty("playbackAnimation",actor.getCombatPlaybackAnimationId());
                    a.addProperty("playbackAction",actor.getCombatPlaybackSourceAction());
                    a.addProperty("rangedCommand",actor.getSourceRangedInitCommandType());
                    a.addProperty("rangedDisposition",actor.getSourceRangedInitDisposition());
                    int observedSlot=shot.equals("specials.unit15001-map")?3:shot.startsWith("vulcan_cycle.")?2:0;
                    a.addProperty("ammo",actor.getSyncedWeaponHudAmmoCurrent(observedSlot));
                    a.addProperty("playbackRateBits",Float.floatToRawIntBits(actor.getSourceCombatPlaybackRate()));
                    a.addProperty("playbackEntryRateBits",Float.floatToRawIntBits(actor.getSourceCombatPlaybackEntryRate()));
                    a.addProperty("rawClockOwned",actor.isSourceRawActionClockOwned());
                    a.add("muzzleSample",SOUND_GSON.toJsonTree(dev.capsulearena.client.MechVfx.getWeaponSample(actor,observedSlot)));
                    a.add("muzzleMembers",SOUND_GSON.toJsonTree(dev.capsulearena.client.MechVfx.getWeaponMembers(actor,observedSlot)));
                    var probe=dev.capsulearena.client.renderer.UnitMeshRenderer.modelMutationProbe(actor);
                    if(probe!=null){
                        a.addProperty("drawEpoch",probe.epoch());a.addProperty("drawObsEpoch",probe.obsEpoch());
                        a.addProperty("drawFrameBits",probe.mainFrameBits());a.addProperty("drawAnimation",probe.animation());
                        a.addProperty("drawSlot",probe.slot());a.addProperty("drawNeedsInit",probe.needsInit());
                        // This existing counter is OBS absolute-rate writes,
                        // not a claimed native Play/ChangeAni command count.
                        a.addProperty("obsRateWrites",probe.playbackCommands());
                    }
                    var advance=dev.capsulearena.client.renderer.UnitMeshRenderer.lastPlaybackAdvance(actor);
                    if(advance!=null){
                        a.addProperty("advanceEpoch",advance.epoch());
                        a.addProperty("previousFrameBits",Float.floatToRawIntBits(advance.previousFrame()));
                        a.addProperty("currentFrameBits",Float.floatToRawIntBits(advance.currentFrame()));
                        a.addProperty("terminalFrame",advance.terminalFrame());a.addProperty("looping",advance.looping());
                        a.addProperty("scheduled",advance.scheduled());a.addProperty("wasFinished",advance.wasFinished());
                    }
                    if(shot.equals("specials.unit15001-map")){
                        a.addProperty("mapTraceEntity",actor.getSourceMapTraceEntityId());
                        a.addProperty("mapAttackPoints",actor.getSourceMapAttackPointCount());
                        a.addProperty("mapStopMessage",actor.hasSourceMapStopMessage());
                    }
                }
                if(shot.startsWith("funnel_audio_")){
                    a.addProperty("riddenByViewer",mc.player.getVehicle()==actor);
                    a.addProperty("funnelRequest",actor.getSourceFunnelRequestSequence());
                    a.addProperty("funnelAccepted",actor.wasSourceFunnelRequestAccepted());
                    a.addProperty("funnelAmmo",actor.getSyncedWeaponHudAmmoCurrent(2));
                    a.addProperty("funnelCount",actor.getActiveFunnelCount());
                    a.addProperty("attackHeld",mc.options.keyAttack.isDown());
                    a.addProperty("cursorAcquired",dev.capsulearena.client.hud.ArenaWeaponCursorRenderer.lastAcquired());
                }
                if(shot.startsWith("stealth.")) {
                    a.add("position",SOUND_GSON.toJsonTree(actor.position()));
                    a.add("statuses",SOUND_GSON.toJsonTree(actor.getSourceCombatItemStatusIds()));
                    a.addProperty("statusTicks",actor.getSourceCombatItemStatusTicks());
                    a.addProperty("stealth",actor.isSourceStealthActive());
                    a.addProperty("stealthProducer",actor.getSourceStealthState().producer().name());
                    a.addProperty("riddenByViewer",mc.player.getVehicle()==actor);
                    a.addProperty("moveState",actor.getMovementFSM().getCurrentState().name());
                    a.addProperty("attackHeld",mc.options.keyAttack.isDown());
                    float alpha=dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedStealthAlpha(actor.getId());
                    float targetAlpha=dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedStealthTargetAlpha(actor.getId());
                    if(Float.isFinite(alpha))a.addProperty("renderAlpha",alpha);
                    if(Float.isFinite(targetAlpha))a.addProperty("renderTargetAlpha",targetAlpha);
                    var draw=dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(actor);
                    if(draw!=null)a.addProperty("modelDraws",draw.draws());
                }
                if(homingEvidenceShot(shot)) {
                    a.add("position",SOUND_GSON.toJsonTree(actor.position()));
                    a.addProperty("lockedTarget",actor.getLockedTargetId());
                    a.addProperty("yaw",actor.getYRot());a.addProperty("pitch",actor.getXRot());
                    a.addProperty("attackHeld",mc.options.keyAttack.isDown());
                    a.add("cameraDirection",SOUND_GSON.toJsonTree(mc.gameRenderer.getMainCamera().getLookVector()));
                }
                if (shot.startsWith("movement.unit10001")) {
                    // Read-only evidence: never substitute camera travel for
                    // the rendered actor's movement or manufacture its input.
                    a.add("position",SOUND_GSON.toJsonTree(actor.position()));
                    a.add("velocity",SOUND_GSON.toJsonTree(actor.getDeltaMovement()));
                    a.addProperty("moveState",actor.getMovementFSM().getCurrentState().name());
                    a.addProperty("serverMoveState",actor.getServerSyncedMovementFsmState().name());
                    a.addProperty("onGround",actor.onGround());
                    a.addProperty("horizontalCollision",actor.horizontalCollision);
                    a.add("predictedJump",SOUND_GSON.toJsonTree(actor.getPredictedSourceJumpActionSnapshot()));
                    a.addProperty("boostEndJump48",actor.getMovementFSM().getBoostEndJump48Membership().name());
                    a.addProperty("boostEndNoNewAnimation",actor.isSourceBoostEndNoNewAnimation());
                    a.add("requestedDisplacement",SOUND_GSON.toJsonTree(actor.getMovementFSM().getTickDisplacement()));
                    a.addProperty("boost",actor.getBoostGauge());
                    a.addProperty("forwardHeld",mc.options.keyUp.isDown());
                    a.addProperty("jumpHeld",mc.options.keyJump.isDown());
                    var directional=actor.getClientDirectionalInputSample();
                    a.addProperty("sourceCommand",directional.command());
                    a.addProperty("sourceDirection",directional.direction());
                    a.addProperty("sourceTapAge",directional.tapAge());
                }
                actors.add(a);
            }
            row.add("actors",actors);
            if(homingEvidenceShot(shot)||shot.startsWith("funnel_audio_")||shot.startsWith("funnel_tail.")||shot.startsWith("fang_placement.")||ordinaryBurstEvidenceShot(shot)||shot.equals("specials.unit15001-map")) {
                var projectiles=new com.google.gson.JsonArray();
                for(var entity:mc.level.entitiesForRendering()) {
                    if(!(entity instanceof dev.capsulearena.entity.ArenaProjectileEntity projectile)
                            ||(shot.equals("specials.unit15001-map")?projectile.getSourceWeaponId()!=43003:ordinaryBurstEvidenceShot(shot)
                            ?projectile.getSourceWeaponId()!=(shot.startsWith("vulcan_cycle.")?41003:45132)
                            :shot.startsWith("fang_placement.")
                            ?projectile.getSourceWeaponId()!=42957&&projectile.getSourceWeaponId()!=45419
                            :projectile.getSourceWeaponId()!=(homingEvidenceShot(shot)?ArenaShowcaseDirector.homingEvidenceWeapon():42072)))continue;
                    var sample=new JsonObject();sample.addProperty("id",projectile.getId());
                    sample.addProperty("uuid",projectile.getUUID().toString());
                    sample.addProperty("target",projectile.getSourceFunnelTargetId());
                    sample.add("position",SOUND_GSON.toJsonTree(projectile.position()));
                    sample.add("velocity",SOUND_GSON.toJsonTree(projectile.getDeltaMovement()));
                    sample.addProperty("impactTarget",projectile.getImpactTargetId());
                    sample.addProperty("model",projectile.getProjectileModelPath());
                    sample.addProperty("modelDraws",projectile.getClientSourceModelDrawCount());
                    if(ordinaryBurstEvidenceShot(shot)){
                        sample.addProperty("weapon",projectile.getSourceWeaponId());
                        sample.addProperty("renderedFrames",projectile.getClientRenderedFrames());
                        sample.addProperty("visualOnly",projectile.isSourceVisualOnly());
                        sample.addProperty("impactOnly",projectile.isImpactOnly());
                        sample.add("shotKey",SOUND_GSON.toJsonTree(projectile.getOrdinaryShotKey()));
                    }
                    if(shot.equals("specials.unit15001-map")){
                        sample.addProperty("mapTrace",projectile.isSourceMapTrace());
                        sample.addProperty("effectId",projectile.getClientMuzzleEffectId());
                        sample.addProperty("effectCreateCount",projectile.getClientMapTraceCreateCount());
                        sample.addProperty("traceSequence",projectile.getSourceTraceSequence());
                        sample.add("traceStart",SOUND_GSON.toJsonTree(projectile.getSourceTraceStart()));
                        sample.add("traceEnd",SOUND_GSON.toJsonTree(projectile.getSourceTraceEnd()));
                        var effect=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(projectile.getClientMuzzleEffectId());
                        if(effect!=null){
                            observedMapEffects.add(effect.effectId);
                            sample.addProperty("effectPath",effect.def.sourcePath);
                            sample.addProperty("effectPersistent",effect.isSourceControllerPersistent());
                            sample.addProperty("effectStopped",effect.isStopped());
                            sample.add("attachmentScale",SOUND_GSON.toJsonTree(effect.getSourceAttachmentScale()));
                            sample.add("effectWorld",SOUND_GSON.toJsonTree(effect.sourceParticleFrame().world()));
                        }
                    }
                    if(shot.startsWith("fang_placement."))appendFangObservation(sample,projectile,false);
                    if("1".equals(System.getenv("ARENA_SHOWCASE_TRACE_SUBMISSIONS"))||"1".equals(System.getenv("ARENA_SHOWCASE_TAIL_TELEMETRY"))){
                        sample.addProperty("sourceFunnelState",projectile.getSourceFunnelRuntimeState().name());
                        sample.addProperty("modelVisible",projectile.isSourceFunnelModelVisible());
                        sample.addProperty("tailPlaying",projectile.isSourceFunnelSwordLightPlaying());
                        sample.add("tailControls",SOUND_GSON.toJsonTree(projectile.getSourceFunnelSwordLightControls()));
                        sample.add("tailProfile",SOUND_GSON.toJsonTree(projectile.getSourceFunnelSwordLightProfile()));
                        sample.add("trails",SOUND_GSON.toJsonTree(dev.capsulearena.vfx.ArenaSwordLightRuntime.inspectTrails(projectile.getId())));
                        sample.add("globalEffects",SOUND_GSON.toJsonTree(dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceGlobalEffects(projectile.getId())));
                        sample.addProperty("constructorEffect",dev.capsulearena.client.renderer.ArenaProjectileRenderer.sourceConstructorEffectId(projectile.getId()));
                    }
                    projectiles.add(sample);
                }
                row.add("projectiles",projectiles);
            }
            if(shot.equals("specials.unit15001-map")){
                var observations=new com.google.gson.JsonArray();
                for(int effectId:observedMapEffects){
                    var observation=new JsonObject();observation.addProperty("effectId",effectId);
                    var effect=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(effectId);
                    observation.addProperty("present",effect!=null);
                    if(effect!=null){observation.addProperty("path",effect.def.sourcePath);observation.addProperty("stopped",effect.isStopped());}
                    observations.add(observation);
                }
                row.add("observedMapEffects",observations);
            }
            log(combatLog,row.toString());
            if(shot.startsWith("health.")) {
                var displayRow=new JsonObject();displayRow.addProperty("shot",shot);
                displayRow.addProperty("t",t);displayRow.addProperty("tick",lastCombatTick);
                displayRow.add("actualHealthDraws",SOUND_GSON.toJsonTree(
                        dev.capsulearena.client.hud.ArenaUnitHealthRenderer.lastDraws()));
                log(combatLog,displayRow.toString());
            }
        }
        var victim=ArenaShowcaseDirector.reactionTarget();
        if(victim!=null){
            var r=new JsonObject();r.addProperty("t",t);r.addProperty("target",victim.getId());
            r.addProperty("hitSequence",victim.getHitReactionSequence());r.addProperty("actionSequence",victim.getCombatActionSequence());
            r.addProperty("state",victim.getSyncedAttackFsmState().name());
            r.addProperty("hp",victim.getHealth());r.addProperty("stun",victim.getLastStunAppliedRaw());
            r.addProperty("frame",dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimationFrame(victim.getId()));
            log(reactionLog,r.toString());
        }
    }

    // Asynchronous PBO ring: the GPU copies frame N while the CPU drains frame N-2.
    private static final int PBO_COUNT = 3;
    private static int[] pbos;
    private static int pboHead, pboPending;
    private static double rounded(double value,int factor){return Math.round(value*factor)/(double)factor;}

    private static void ensurePbos() {
        if (pbos == null) {
            pbos = new int[PBO_COUNT];
            for (int i = 0; i < PBO_COUNT; i++) {
                pbos[i] = GL15.glGenBuffers();
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[i]);
                GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) WIDTH * HEIGHT * 4, GL15.GL_STREAM_READ);
            }
        }
    }

    private static void readback(int texture) {
        var span = beginRenderSpan("framebuffer-readback", -1);
        try { readbackInternal(texture); }
        finally { endRenderSpan(span); }
    }

    private static void readbackInternal(int texture) {
        ensurePbos();
        if (pboPending == PBO_COUNT) drainOne();
        int slot = (pboHead + pboPending) % PBO_COUNT;
        com.mojang.blaze3d.systems.RenderSystem.bindTexture(texture);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[slot]);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        pboPending++;
    }

    private static void drainOne() {
        var encoderWait = beginRenderSpan("encoder-buffer-wait", -1);
        ByteBuffer buffer;
        try { buffer = writer.borrow(); }
        finally { endRenderSpan(encoderWait); }
        // Never retain a GPU mapping while waiting for the other process to
        // release a CPU buffer. Original frame order/count is unchanged.
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbos[pboHead]);
        try {
            var gpuMap = beginRenderSpan("gpu-map-copy", -1);
            try {
                ByteBuffer mapped = GL15.glMapBuffer(GL21.GL_PIXEL_PACK_BUFFER, GL15.GL_READ_ONLY, (long) WIDTH * HEIGHT * 4, null);
                if (mapped == null) throw new IllegalStateException("showcase GPU frame mapping failed");
                try { mapped.position(0).limit(WIDTH * HEIGHT * 4); buffer.put(mapped); }
                finally { GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER); }
            } finally { endRenderSpan(gpuMap); }
        } finally { GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0); }
        writer.submit(buffer);
        pboHead = (pboHead + 1) % PBO_COUNT;
        pboPending--;
    }

    private static void drainPbos() {
        if (writer == null) return;
        while (pboPending > 0) drainOne();
    }

    @SubscribeEvent
    public static void onSound(PlaySoundSourceEvent event) {
        observeStartedSound(event.getSound(),event.getChannel());
    }
    @SubscribeEvent
    public static void onStreamingSound(net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent event){
        observeStartedSound(event.getSound(),event.getChannel());
    }
    private static void observeStartedSound(net.minecraft.client.resources.sounds.SoundInstance sound,com.mojang.blaze3d.audio.Channel channel){
        if(!SOUND_LIFECYCLE.observing())return;
        long now=System.nanoTime();boolean playing=channel.playing();
        SOUND_LIFECYCLE.started(channel,sound,playing,now);
        String current=shot;
        if(current!=null&&current.startsWith("funnel_audio_")
                &&sound instanceof dev.capsulearena.client.audio.SourceAcquiredSoundInstance source
                &&source.sourceEvent().funnelInitialization()!=null){
            var row=new JsonObject();row.addProperty("event","funnel-channel-start");
            row.addProperty("shot",current);row.addProperty("t",shotTicks/20.0);row.addProperty("observedNanos",now);
            row.addProperty("playing",playing);row.add("sourceEvent",SOUND_GSON.toJsonTree(source.sourceEvent()));
            log(soundLog,row.toString());
        }
    }
    private static JsonObject soundPlayRow(net.minecraft.client.resources.sounds.SoundInstance s,long id,String shot,double t,long nanos){
        var sound = s.getSound();
        var row = new JsonObject();
        row.addProperty("event", "play");
        row.addProperty("id", id);
        row.addProperty("shot", shot);
        row.addProperty("t",t);row.addProperty("observedNanos",nanos);row.addProperty("lifecycleManaged",true);
        row.addProperty("sound", s.getLocation().toString());
        row.addProperty("file", sound == null ? "" : sound.getLocation().toString());
        row.addProperty("x", s.getX()); row.addProperty("y", s.getY()); row.addProperty("z", s.getZ());
        row.addProperty("volume", s.getVolume()); row.addProperty("pitch", s.getPitch());
        row.addProperty("relative", s.isRelative());
        row.addProperty("attenuation", s.getAttenuation().name());
        if(s instanceof dev.capsulearena.client.audio.SourceObsSoundInstance source){
            row.addProperty("producer","source-OBS-3D");row.add("sourceEvent",SOUND_GSON.toJsonTree(source.sourceEvent()));
            row.add("resourceIdentity",SOUND_GSON.toJsonTree(source.resourceIdentity()));row.addProperty("sampleSlot",source.sampleSlotIndex());
            if(source.sourceEvent()!=null)row.addProperty("actionSequence",source.sourceEvent().actionSequence());
            row.addProperty("spatialProducer","OBS-source-sample-parameters/linear-host-gain");
            row.addProperty("nearRaw",source.spatialParameters().nearRaw());row.addProperty("farRaw",source.spatialParameters().farRaw());
        }else if(s instanceof dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance source){
            row.addProperty("producer","source-contact-2D");row.add("sourceEvent",SOUND_GSON.toJsonTree(source.sourceEvent()));
            row.addProperty("sourceHandle",source.handle());row.addProperty("sampleSlot",source.sampleSlotIndex());
        }else if(s instanceof dev.capsulearena.client.audio.SourceAcquiredSoundInstance source){
            if(source.sourceEvent().funnelInitialization()!=null)lastFunnelInitialization=source.sourceEvent().funnelInitialization();
            row.addProperty("producer",source.sourceEvent().producer());row.add("sourceEvent",SOUND_GSON.toJsonTree(source.sourceEvent()));
            row.addProperty("sourceHandle",source.handle());row.addProperty("sampleSlot",source.sampleSlotIndex());
        }else{
            row.addProperty("producer","host-sound-instance");
        }
        row.addProperty("looping", s.isLooping());
        row.addProperty("category", s.getSource().name());
        return row;
    }

    private static synchronized void log(BufferedWriter out, String line) {
        if (out == null) return;
        try { out.write(line); out.newLine(); } catch (IOException e) { throw new IllegalStateException(e); }
    }
    private static synchronized void flush() {
        try { if (frameIndex != null) frameIndex.flush(); if (soundLog != null) soundLog.flush(); if(reactionLog!=null)reactionLog.flush(); if(combatLog!=null)combatLog.flush(); }
        catch (IOException e) { throw new IllegalStateException(e); }
    }

    /** Bounded in-memory frame pipe. No raw framebuffer bytes are ever written to disk. */
    private static final class Writer implements AutoCloseable {
        // Absorb a bounded encoder scheduling burst without blocking the
        // production renderer. 16 RGBA frames = 126.6 MiB, never raw disk or
        // an unbounded queue. No frames are dropped/synthesized on pressure.
        private static final int BUFFER_COUNT = 16;
        private final BlockingQueue<ByteBuffer> free = new ArrayBlockingQueue<>(BUFFER_COUNT);
        private final BlockingQueue<ByteBuffer> full = new ArrayBlockingQueue<>(BUFFER_COUNT);
        private final List<ByteBuffer> allocated = new ArrayList<>();
        private final Path file, partial;
        private final Process encoder;
        private final OutputStream pipe;
        private final Thread thread;
        private volatile boolean closing;
        private volatile IOException failure;
        private long borrowWaitNanos;
        private int borrowStalls;

        Writer(Path file) throws IOException {
            this.file = file;
            partial = file.resolveSibling(file.getFileName().toString().replace(".mp4", ".partial.mp4"));
            encoder = new ProcessBuilder(ENCODER, "-y", "-hide_banner", "-loglevel", "error",
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-s", WIDTH + "x" + HEIGHT, "-r", Integer.toString(CAPTURE_FPS),
                    "-probesize", "32", "-analyzeduration", "0", "-i", "pipe:0",
                    // NVENC accepts RGBA directly. Keep source row reversal,
                    // but avoid a CPU RGBA->YUV pass on the shared-desktop lane.
                    // The encoder still writes ordinary Main/yuv420p H.264.
                    "-filter_threads", "2", "-vf", "vflip", "-pix_fmt", "rgba", "-an", "-c:v", "h264_nvenc",
                    "-preset", "p1", "-rc", "vbr", "-cq", "18", "-b:v", "8M", "-maxrate", "16M", "-bufsize", "16M",
                    "-tune", "ull", "-zerolatency", "1", "-rc-lookahead", "0", "-bf", "0", "-surfaces", "8", "-delay", "0",
                    "-threads", "2", "-movflags", "+faststart", partial.toString())
                    .redirectError(file.resolveSibling(file.getFileName() + ".encoder.log").toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            pipe = encoder.getOutputStream();
            for (int i = 0; i < BUFFER_COUNT; i++) {
                var b = MemoryUtil.memAlloc(WIDTH * HEIGHT * 4); allocated.add(b); free.add(b);
            }
            thread = new Thread(this::run, "arena-showcase-writer");
            thread.setDaemon(true);
            thread.start();
        }
        ByteBuffer borrow() {
            long started = System.nanoTime();
            try {
                for (;;) {
                    if (failure != null || !encoder.isAlive()) throw new IllegalStateException("showcase encoder stopped", failure);
                    var b = free.poll(1, java.util.concurrent.TimeUnit.SECONDS);
                    if (b != null) {
                        long elapsed = System.nanoTime() - started;
                        borrowWaitNanos = Math.max(borrowWaitNanos, elapsed);
                        if (elapsed >= 20_000_000L) borrowStalls++;
                        b.clear(); return b;
                    }
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        }
        void checkBudget() {
            try {
                if (completedBytes + (Files.exists(partial) ? Files.size(partial) : 0) > MAX_BYTES)
                    throw new IllegalStateException("showcase compressed capture budget exceeded");
            } catch (IOException e) { throw new IllegalStateException(e); }
        }
        void submit(ByteBuffer b) {
            b.position(0).limit(WIDTH * HEIGHT * 4);
            try { full.put(b); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        private void run() {
            byte[] chunk = new byte[256 * 1024];
            try {
                while (!closing || !full.isEmpty()) {
                    var b = full.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (b == null) continue;
                    while (b.hasRemaining()) {
                        int n = Math.min(b.remaining(), chunk.length); b.get(chunk, 0, n); pipe.write(chunk, 0, n);
                    }
                    free.add(b);
                }
            } catch (IOException e) {
                failure = e;
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); failure = new IOException(e); }
            finally { try { pipe.close(); } catch (IOException e) { failure = e; } }
        }
        void abortPrepared() {
            closing = true;
            encoder.destroyForcibly();
            thread.interrupt();
            try { thread.join(5_000); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            if (thread.isAlive()) throw new IllegalStateException("prepared media encoder did not stop");
            allocated.forEach(MemoryUtil::memFree);
        }
        @Override public void close() throws IOException {
            closing = true;
            try {
                thread.join(30_000);
                if (thread.isAlive()) { encoder.destroyForcibly(); throw new IOException("showcase encoder pipe timed out"); }
                if (!encoder.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) { encoder.destroyForcibly(); throw new IOException("showcase encoder timed out"); }
                if (failure != null) throw failure;
                if (encoder.exitValue() != 0) throw new IOException("showcase encoder exited " + encoder.exitValue());
                checkBudget();
                Files.move(partial, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                CapsuleArena.LOGGER.info("[Arena media pipe] buffers={} maxBorrowWaitMs={} stallsOver20ms={}",
                        BUFFER_COUNT, borrowWaitNanos / 1_000_000.0, borrowStalls);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); encoder.destroyForcibly(); throw new IOException(e); }
            finally { if (!thread.isAlive()) allocated.forEach(MemoryUtil::memFree); }
        }
    }
}
