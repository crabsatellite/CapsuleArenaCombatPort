package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Natural stationary->moving and airborne BoostDash firing. No seek/pose/
 * animation-rate/ammo helper, forced air state or synthetic damage. */
public final class ArenaRangedLayerBoundaryClientTest {
    public static final String STATIONARY="runtime_render_ranged_stationary_to_move";
    public static final String AIR_BOOST="runtime_render_ranged_air_boost";
    private static String scenario="";
    private static int stage,ticks,generation,sequence,failures;
    private static boolean done;
    private static Path output;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static java.util.concurrent.CompletableFuture<Integer> archiveDrain;
    private static final java.util.Map<String,BoundedFrameArchive.Frame> ENCODED_FRAMES=
            new java.util.concurrent.ConcurrentHashMap<>();
    private static long captureNanos,captureMaximumNanos,archiveDrainStartedNanos,archiveDrainFinishedNanos;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private static final java.util.Map<String,List<JsonObject>> SCENARIO_ARTIFACTS=new java.util.HashMap<>();
    private static final java.util.Set<Long> FULL_TICKS=new java.util.HashSet<>(),SPLIT_TICKS=new java.util.HashSet<>();
    private static final java.util.Set<Integer> HELD_KEYS=new java.util.HashSet<>();
    private static final List<JsonObject> AUDIO=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> SOUND=e->{
        if(done||!scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        if(e.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance s&&s.sourceEvent()!=null){
            var owner=current();if(owner==null||s.sourceEvent().entityId()!=owner.getId())return;
            var row=new JsonObject();row.addProperty("sound",s.getLocation().toString());row.add("sourceEvent",new GsonBuilder().create().toJsonTree(s.sourceEvent()));AUDIO.add(row);
        }
    };
    private ArenaRangedLayerBoundaryClientTest() { }
    public static boolean handles(String id){return STATIONARY.equals(id)||AIR_BOOST.equals(id);}
    public static void resetForBatch(String id){
        if(!handles(id))throw new IllegalArgumentException("not a ranged boundary scenario "+id);
        cleanup();scenario=id;stage=ticks=generation=sequence=failures=0;done=false;frameFailure="";
        captureNanos=captureMaximumNanos=archiveDrainStartedNanos=archiveDrainFinishedNanos=0;
        SCENARIO_ARTIFACTS.remove(id);
        FRAMES.clear();ARTIFACTS.clear();FULL_TICKS.clear();SPLIT_TICKS.clear();AUDIO.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/ranged-boundary-")+UUID.randomUUID());
        archive=null;archiveDrain=null;ENCODED_FRAMES.clear();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SOUND);
    }
    public static Integer tick(){
        if(archiveDrain!=null){
            if(!archiveDrain.isDone()||!archive.terminated())return null;
            try{archiveDrain.join();}
            catch(Throwable e){failures++;if(frameFailure.isEmpty())frameFailure="frame archive drain: "+e;}
            archiveDrainFinishedNanos=System.nanoTime();archiveDrain=null;
            return writeReceipt();
        }
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>280)throw new IllegalStateException("ranged boundary timeout "+scenario+" stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10058","visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<16||UnitMeshRenderer.lastActionDraw(owner)==null||!owner.onGround())return null;
                if(AIR_BOOST.equals(scenario)){
                    key(mc.options.keyJump.getKey().getValue(),true);key(mc.options.keyLeft.getKey().getValue(),true);next(2);
                }else{ArenaRuntimeTests.pressPrimaryAttack(2);next(4);}
                return null;
            }
            if(stage==2){if(ticks<2)return null;key(mc.options.keyLeft.getKey().getValue(),false);next(3);return null;}
            if(stage==3){
                if(ticks==3)key(mc.options.keyLeft.getKey().getValue(),true);
                if(ticks<4||owner.onGround()||owner.getVisualMovementFsmState()!=MovementState.BOOST_DASH)return null;
                ArenaRuntimeTests.pressPrimaryAttack(2);next(4);return null;
            }
            if(stage==4){
                if(owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK)return null;
                // State/sequence can arrive before the admitted action members.
                // Do not inspect the previous idle carrier as this attack's
                // metadata. A complete but incorrect carrier must still fail.
                if(owner.getCombatAnimationId()==null||"idle".equals(owner.getCombatAnimationToken()))return null;
                ArenaRuntimeTests.releasePrimaryAttack();sequence=owner.getCombatActionSequence();
                if(AIR_BOOST.equals(scenario)){
                    if(owner.isSourceRangedInitGrounded()||owner.getSourceRangedInitMovementState()!=MovementState.BOOST_DASH
                            ||owner.getSourceRangedInitDirection()!=4)throw new IllegalStateException("air boost Init carrier was not naturally admitted");
                    next(6);
                }else{
                    if(!owner.isSourceRangedInitGrounded()||owner.getSourceRangedInitMovementState()!=MovementState.WAIT)
                        throw new IllegalStateException("stationary Init did not retain WAIT");
                    next(5);
                }
                return null;
            }
            if(stage==5){
                if(owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK)throw new IllegalStateException("stationary action ended before the full-pose window");
                if(FULL_TICKS.size()<2)return null;
                key(mc.options.keyLeft.getKey().getValue(),true);next(6);return null;
            }
            if(stage==6){
                if(owner.getCombatActionSequence()!=sequence||owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK){
                    if(SPLIT_TICKS.size()<3)throw new IllegalStateException("missing three natural split-pose render ticks "+scenario);
                    return finish();
                }
            }
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena ranged boundary] {} failed",scenario,e);return finish();}
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<1||stage>6||!scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=360)throw new IllegalStateException("bounded boundary world-frame capture exceeded");
            if(archive==null)archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),
                    LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                            com.mojang.blaze3d.platform.NativeImage::getHeight,
                            com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                    360,360,96L*1024*1024,768L*1024*1024);
            var gson=new GsonBuilder().create();var row=new JsonObject();row.add("draw",gson.toJsonTree(draw));
            row.add("obsQuery",gson.toJsonTree(UnitMeshRenderer.lastObsFrameQuery(owner)));
            row.add("lowerObsQuery",gson.toJsonTree(UnitMeshRenderer.lastSourceMovementObsFrameQuery(owner)));
            row.addProperty("sequence",owner.getCombatActionSequence());row.addProperty("stage",stage);row.addProperty("gameTick",owner.level().getGameTime());
            row.addProperty("initMovement",owner.getSourceRangedInitMovementState().name());row.addProperty("initGrounded",owner.isSourceRangedInitGrounded());
            row.addProperty("initDirection",owner.getSourceRangedInitDirection());row.addProperty("liveMovement",owner.getVisualMovementFsmState().name());
            row.addProperty("liveDirection",owner.getMovementDirection());row.addProperty("grounded",owner.onGround());row.addProperty("coarseMovement",owner.getMovementState());
            row.addProperty("serverActionUpdate",owner.getOwnerAxisActionSourceUpdate());row.add("position",gson.toJsonTree(owner.position()));
            var layers=UnitMeshRenderer.animationLayerProbe(owner);row.add("layers",gson.toJsonTree(layers));
            long captureStarted=System.nanoTime();
            var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            long captureFinished=System.nanoTime(),elapsed=captureFinished-captureStarted;
            captureNanos+=elapsed;captureMaximumNanos=Math.max(captureMaximumNanos,elapsed);
            String name=String.format(java.util.Locale.ROOT,"%05d.png",FRAMES.size());
            row.addProperty("file",name);row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.addProperty("captureStartedNanos",captureStarted);row.addProperty("captureFinishedNanos",captureFinished);
            row.addProperty("captureNanos",elapsed);
            if(!archive.submit(image,(long)image.getWidth()*image.getHeight()*4,
                    frame->ENCODED_FRAMES.put(frame.file(),frame)))
                throw new IllegalStateException("bounded ranged boundary frame archive refused a frame");
            row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
            if(sequence>0&&owner.getCombatActionSequence()==sequence&&draw.state()==AttackState.RANGE_ATTACK){
                if(layers==null)throw new IllegalStateException("actual layer probe absent");
                if(STATIONARY.equals(scenario)){
                    if(!layers.primaryAnimation().equals("22426.ani"))throw new IllegalStateException("stationary attack was reselected on movement");
                    if(stage==5){if(layers.active())throw new IllegalStateException("stationary part0 replaced attack legs with idle");FULL_TICKS.add(draw.renderTick());}
                    if(stage==6&&owner.getVisualMovementFsmState()==MovementState.RUN){
                        if(!layers.active()||!layers.secondaryAnimation().equals("22463.ani"))throw new IllegalStateException("later RUN did not replace only the lower slot");
                        SPLIT_TICKS.add(draw.renderTick());
                    }
                }else if(stage==6){
                    if(!layers.active()||!layers.primaryAnimation().equals("22419.ani")||!layers.secondaryAnimation().equals("22447.ani")
                            ||owner.onGround())throw new IllegalStateException("airborne boost did not retain actual upper/lower directional clips");
                    SPLIT_TICKS.add(draw.renderTick());
                }
            }
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();return archiveDrain==null?writeReceipt():null;}
    /** Only after every accepted NativeImage was encoded, archived and closed. */
    private static Integer writeReceipt(){
        try {
            long encodeNanos=0,encodeMaximumNanos=0,archiveWriteNanos=0,archiveWriteMaximumNanos=0;
            if(archive!=null){
                var state=archive.snapshot();
                if(!state.failure().isBlank()||state.pending()!=0||state.written()!=FRAMES.size()
                        ||state.submitted()!=FRAMES.size()||ENCODED_FRAMES.size()!=FRAMES.size()){
                    failures++;if(frameFailure.isEmpty())frameFailure="incomplete ranged boundary lossless frame archive: "+state;
                }
            }
            for(var row:FRAMES){
                var encoded=ENCODED_FRAMES.get(row.get("file").getAsString());
                if(encoded==null){
                    failures++;if(frameFailure.isEmpty())frameFailure="actual ranged boundary world frame was not archived";
                    row.addProperty("archiveFailure","missing encoded frame");continue;
                }
                long encodedNanos=encoded.pngFinishedNanos()-encoded.pngStartedNanos();
                long writtenNanos=encoded.archiveFinishedNanos()-encoded.archiveStartedNanos();
                encodeNanos+=encodedNanos;encodeMaximumNanos=Math.max(encodeMaximumNanos,encodedNanos);
                archiveWriteNanos+=writtenNanos;archiveWriteMaximumNanos=Math.max(archiveWriteMaximumNanos,writtenNanos);
                row.addProperty("sha256",encoded.sha256());
                row.addProperty("pngStartedNanos",encoded.pngStartedNanos());
                row.addProperty("pngFinishedNanos",encoded.pngFinishedNanos());
                row.addProperty("pngEncodeNanos",encodedNanos);
                row.addProperty("archiveStartedNanos",encoded.archiveStartedNanos());
                row.addProperty("archiveFinishedNanos",encoded.archiveFinishedNanos());
                row.addProperty("archiveWriteNanos",writtenNanos);
                row.addProperty("archiveWorkerThread",encoded.workerThread());
                row.addProperty("encoderQueueWaitNanos",encoded.queueWaitNanos());
                row.addProperty("encoderCpuNanos",encoded.encoderCpuNanos());
                var stages=new JsonObject();encoded.encoderStages().forEach(stages::addProperty);
                row.add("encoderStages",stages);
            }
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();
            r.addProperty("scenario",scenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("passed",failures==0);
            r.addProperty("frameFailure",frameFailure);r.addProperty("actionSequence",sequence);r.addProperty("fullPoseTicks",FULL_TICKS.size());r.addProperty("splitPoseTicks",SPLIT_TICKS.size());
            if(archive!=null)r.add("frameArchive",gson.toJsonTree(archive.snapshot()));
            var profile=new JsonObject();profile.addProperty("frameCount",FRAMES.size());
            profile.addProperty("captureNanos",captureNanos);profile.addProperty("captureMaximumNanos",captureMaximumNanos);
            profile.addProperty("pngEncodeNanos",encodeNanos);profile.addProperty("pngEncodeMaximumNanos",encodeMaximumNanos);
            profile.addProperty("archiveWriteNanos",archiveWriteNanos);
            profile.addProperty("archiveWriteMaximumNanos",archiveWriteMaximumNanos);
            profile.addProperty("drainStartedNanos",archiveDrainStartedNanos);
            profile.addProperty("drainFinishedNanos",archiveDrainFinishedNanos);
            profile.addProperty("drainNanos",archiveDrainFinishedNanos>archiveDrainStartedNanos
                    ?archiveDrainFinishedNanos-archiveDrainStartedNanos:0);
            r.add("captureProfile",profile);
            r.add("frames",gson.toJsonTree(FRAMES));r.add("actualObsAudio",gson.toJsonTree(AUDIO));
            r.addProperty("scope","natural physical primary/left/Space/double-tap, C2S/S2C and actual renderer/framebuffer/audio channels; not all wrapper callers/native JumpFSM membership/PCM/original pixels");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");
            for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
                a.addProperty("kind",file.equals(p)?"ranged-layer-boundary-trace":"ranged-layer-boundary-world-frames");ARTIFACTS.add(a);}
            // The harness is emitted after the entire queue. Retain this case's
            // immutable list rather than returning the last reset's artifacts.
            SCENARIO_ARTIFACTS.put(scenario,List.copyOf(ARTIFACTS));
            CapsuleArena.LOGGER.info("[Arena ranged boundary] {} passed={} fullTicks={} splitTicks={} frames={}",scenario,failures==0,FULL_TICKS.size(),SPLIT_TICKS.size(),FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("ranged boundary evidence failed",e);}return failures;}
    public static void cleanup(){
        ArenaRuntimeTests.releasePrimaryAttack();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND);
        for(int held:List.copyOf(HELD_KEYS))key(held,false);
        if(archive!=null&&!archive.snapshot().admissionClosed()){
            archiveDrainStartedNanos=System.nanoTime();archiveDrain=archive.finish(()->0);
        }
    }
    public static List<JsonObject> artifacts(String id){return SCENARIO_ARTIFACTS.getOrDefault(id,List.of());}
    private static void key(int value,boolean down){ArenaKeyboardFixture.key(value,down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);if(down)HELD_KEYS.add(value);else HELD_KEYS.remove(value);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
