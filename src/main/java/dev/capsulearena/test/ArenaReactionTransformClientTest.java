package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.SourceReactionTimeline;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Synthetic authoritative hit/SP events, actual S2C/FSM/renderer/framebuffer.
 * Not a natural-input battle or an original-client pixel/latency oracle. Each
 * phase is a separate case of the existing same-world reset/cleanup queue. */
public final class ArenaReactionTransformClientTest {
    public static final String HURT="runtime_render_reaction_transform_hurt";
    public static final String HURT_SPECIAL="runtime_render_reaction_transform_hurt_special";
    public static final String FALLING="runtime_render_reaction_transform_falling";
    public static final String HELD="runtime_render_reaction_transform_held";
    public static final String GETUP="runtime_render_reaction_transform_getup";
    public static final String WATCHDOG_FALLING="runtime_render_reaction_transform_watchdog_falling";
    public static final String WATCHDOG_HELD="runtime_render_reaction_transform_watchdog_held";
    private static final List<JsonObject> SERVER=new CopyOnWriteArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private record Pending(Path path,com.mojang.blaze3d.platform.NativeImage image){}
    private static final List<Pending> IMAGES=new ArrayList<>();
    private static int stage,ticks,total,generation,ownerId=-1;
    private static volatile UUID ownerUuid;
    private static volatile boolean arranged,triggered,preDrawn;
    private static volatile String failure="";
    private static boolean registered,done;
    private static String scenario,phase;
    private static boolean watchdog,rawThree;
    private static CameraType oldCamera;
    private static Path output;
    private static long lastTick=-1;
    private static final Consumer<ServerTickEvent.Post> OBSERVER=event->{
        if(ownerUuid==null)return;
        if(!(event.getServer().overworld().getEntity(ownerUuid) instanceof UnitEntity g)||!arranged)return;
        try {
            var clock=g.getMovementFSM().getReactionClock();
            if(!triggered&&preDrawn){
                require(clock!=null&&matches(clock.sample().stage()),"source phase expired before notification: "+g.getSourceReactionStage());
                if(phase.equals("getup"))require(g.getMovementFSM().getCurrentState()==dev.capsulearena.movement.MovementState.KNOCK_UP,"source getup owner missing");
                g.setSourceSpForTest(20000);triggered=true;
            }
            var row=new JsonObject();row.addProperty("tick",g.level().getGameTime());row.addProperty("triggered",triggered);
            row.addProperty("unit",g.getUnitId());row.addProperty("movement",g.getMovementFSM().getCurrentState().name());
            row.addProperty("status",g.getCurrentSourceUnitStatus().name());row.addProperty("reactionStage",g.getSourceReactionStage().name());
            row.addProperty("locked",g.isSourceReactionMovementLocked());row.addProperty("counter",g.getSourceReactionOpacityCounter());
            row.addProperty("reactionFrame",g.getSourceReactionFrame());row.addProperty("tail",clock==null?-2:clock.sample().tailUpdates());
            row.addProperty("action",g.getTransformAnimationAction());row.addProperty("updates",g.getTransformSourceUpdates());
            row.addProperty("sequence",g.getSourceAutoFormSequence());
            row.addProperty("sinceSeconds",g.getSourceServerHurtSinceSeconds());row.addProperty("nowSeconds",g.getSourceServerHurtNowSeconds());
            row.addProperty("recoverySequence",g.getSourceServerHurtRecoverySequence());
            require(SERVER.size()<500,"bounded reaction observation overflow");SERVER.add(row);
        }catch(Throwable e){failure=e.toString();}
    };
    private ArenaReactionTransformClientTest(){}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    private static boolean matches(SourceReactionTimeline.Stage value){return value.name().equalsIgnoreCase(phase);}
    public static void cleanup(){
        ownerUuid=null;arranged=false;
        if(registered){NeoForge.EVENT_BUS.unregister(OBSERVER);registered=false;}
        for(var p:IMAGES)p.image().close();IMAGES.clear();
        if(oldCamera!=null){Minecraft.getInstance().options.setCameraType(oldCamera);oldCamera=null;}
    }
    public static void resetForBatch(){
        cleanup();stage=ticks=total=generation=0;ownerId=-1;lastTick=-1;done=triggered=preDrawn=false;failure="";
        SERVER.clear();FRAMES.clear();ARTIFACTS.clear();
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");phase=scenario.substring(scenario.lastIndexOf('_')+1);
        rawThree=HURT_SPECIAL.equals(scenario);
        if(rawThree)phase="hurt";
        watchdog=scenario.contains("_watchdog_");
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/reaction-transform-")+phase+"-"+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        try {
            require(++total<360,"reaction transform timeout phase="+phase+" stage="+stage);ticks++;
            require(failure.isEmpty(),failure);
            var mc=Minecraft.getInstance();
            if(stage==0){var p=new BareMetalCombatFixturePayload("17017","visual_melee_no_target");generation=p.generation();PacketDistributor.sendToServer(p);stage=1;ticks=0;return null;}
            if(!(mc.player.getVehicle() instanceof UnitEntity g)||g.getTestFixtureGeneration()!=generation||!g.hasAppliedUnitDefinition())return null;
            ownerId=g.getId();
            if(stage==1&&ticks>=18){
                oldCamera=mc.options.getCameraType();mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
                ownerUuid=g.getUUID();NeoForge.EVENT_BUS.addListener(OBSERVER);registered=true;
                var uuid=ownerUuid;mc.getSingleplayerServer().execute(()->{try{
                    var source=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(uuid);
                    require(source!=null,"missing source setup actor");source.setHealth(source.getMaxHealth());source.setSourceSpForTest(0);source.setHealth(source.getMaxHealth()*.4f);
                    if(!phase.equals("hurt"))source.setSourceServerHurtRecordForGameTest(2,source.getSourceServerHurtNowSeconds());
                    source.getAttackFSM().handleHit(1,new Vec3(0,0,1),0,WeaponHitType.UNKNOWN,99,
                            rawThree?SourceUnitHurtState.SPECIAL:phase.equals("hurt")?SourceUnitHurtState.NORMAL:SourceUnitHurtState.KNOCKDOWN);
                    // Explicit command0C raw3 fixture. It does not assert a
                    // recovered natural producer or install unit-status3.
                    // Getup fixture uses the same source handle's recovery input;
                    // no direct stage/frame/rate/transform writes.
                    if(phase.equals("getup")){
                        var movement=source.getMovementFSM();
                        // Explicit phase setup: the authored damage request is
                        // pending, not an already-entered reaction clock.
                        movement.tick(dev.capsulearena.movement.InputState.NEUTRAL,source.getBoostGauge());
                        var clock=movement.getReactionClock();
                        for(int i=0;i<100&&clock.sample().stage()!=SourceReactionTimeline.Stage.HELD;i++)movement.tick(dev.capsulearena.movement.InputState.NEUTRAL,source.getBoostGauge());
                        movement.tick(new dev.capsulearena.movement.InputState(1,0,false,false,false,false,1,false),source.getBoostGauge());
                    }
                    arranged=true;
                }catch(Throwable e){failure=e.toString();}});
                stage=2;ticks=0;return null;
            }
            if(stage==2){
                if(!triggered||ticks<36||!g.getUnitId().equals("17018")||!g.getTransformAnimationAction().isBlank())return null;
                require(!g.isSourceReactionMovementLocked(),"old reaction reclaimed transform");
                if(phase.equals("getup")&&g.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL)return null;
                if(watchdog){
                    var normalTicks=FRAMES.stream().filter(r->r.get("settled").getAsBoolean()
                            &&r.get("status").getAsString().equals("NORMAL")&&r.get("opacity").getAsFloat()==1)
                            .mapToLong(r->r.get("tick").getAsLong()).distinct().sorted().toArray();
                    // Observe beyond two complete16-source-update blink cycles;
                    // one opaque frame proves onset, not sustained recovery.
                    if(g.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL||normalTicks.length<5
                            ||normalTicks[normalTicks.length-1]-normalTicks[0]<12)return null;
                }
                var clips=FRAMES.stream().filter(r->!r.get("action").getAsString().isBlank()).toList();
                require(clips.size()>=2,"actual transform draw window missing");
                require(clips.stream().anyMatch(r->r.get("drawFrame").getAsFloat()==0),"first transform frame0 missing");
                require(clips.stream().anyMatch(r->r.get("drawFrame").getAsFloat()>=5),"actual transform terminal missing");
                require(FRAMES.stream().anyMatch(r->r.get("settled").getAsBoolean()),"settled actual draw missing");
                save(true,"");done=true;cleanup();return 0;
            }
        }catch(Throwable e){failure=e.toString();save(false,failure);done=true;cleanup();CapsuleArena.LOGGER.error("[Arena reaction-transform] {}",phase,e);return 1;}
        return null;
    }
    public static void afterWorldFrame(){
        if(done||stage!=2||!scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var mc=Minecraft.getInstance();if(!(mc.player.getVehicle() instanceof UnitEntity g)||g.getId()!=ownerId)return;
        var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=mc.level.getGameTime())return;
        boolean firstReactionDraw=!preDrawn&&!triggered&&arranged&&matches(g.getSourceReactionStage());
        if(firstReactionDraw)preDrawn=true;
        var automatic=g.getLastSourceAutoFormDraw();
        String action=automatic==null?g.getTransformAnimationAction():automatic.action();long tick=mc.level.getGameTime();
        if(!preDrawn||!firstReactionDraw&&action.isBlank()&&(tick==lastTick||tick%3!=0))return;
        try{
            if(firstReactionDraw&&rawThree){
                var profile=g.getSourceReactionProfile();
                require(profile!=null&&"hurt_special".equals(profile.action()),"raw3 source profile lost");
                require(draw.animation()!=null&&draw.animation().getPath().equals((ContentIdentity.root()+"/animations/")+profile.animation()+".ani"),
                        "raw3 actual renderer did not bind exact source ANI");
                require(UnitMeshRenderer.lastRenderedAnimationSlot(ownerId)==dev.capsulearena.data.AnimationSlot.HURT_SPECIAL,
                        "raw3 exact source reaction slot lost");
            }
            require(FRAMES.size()<120,"bounded reaction framebuffer overflow");Files.createDirectories(output);
            var path=output.resolve(String.format(Locale.ROOT,"frame-%03d.png",FRAMES.size()));
            IMAGES.add(new Pending(path,net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())));
            var row=new JsonObject();row.addProperty("tick",tick);row.addProperty("unit",g.getUnitId());row.addProperty("action",action);
            row.addProperty("reactionStage",g.getSourceReactionStage().name());row.addProperty("locked",g.isSourceReactionMovementLocked());
            row.addProperty("status",g.getCurrentSourceUnitStatus().name());row.addProperty("counter",g.getSourceReactionOpacityCounter());
            row.addProperty("opacity",UnitMeshRenderer.lastRenderedHurtOpacity368(ownerId));row.addProperty("reactionFrame",g.getSourceReactionFrame());
            row.addProperty("drawFrame",draw.frame());row.addProperty("drawAnimation",String.valueOf(draw.animation()));
            row.addProperty("initialRate",g.getTransformSourceInitialRate());
            row.addProperty("resolvedBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));row.addProperty("renderedModel",String.valueOf(UnitMeshRenderer.lastRenderedModel(ownerId)));
            row.addProperty("settled",triggered&&action.isBlank()&&g.getUnitId().equals("17018")
                    &&"17018".equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)));
            row.addProperty("path",relative(path));row.add("automaticDrawClock",new Gson().toJsonTree(g.getLastSourceAutoFormDraw()));FRAMES.add(row);lastTick=tick;
        }catch(Throwable e){failure=e.toString();}
    }
    private static String relative(Path p){return root().relativize(p).toString().replace('\\','/');}
    private static void artifact(Path p,String kind)throws Exception{var a=new JsonObject();a.addProperty("path",relative(p));a.addProperty("kind",kind);a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));ARTIFACTS.add(a);}
    private static void save(boolean passed,String error){try{
        Files.createDirectories(output);for(var p:IMAGES){try{p.image().writeToFile(p.path());artifact(p.path(),"actual-reaction-transform-framebuffer");}finally{p.image().close();}}IMAGES.clear();
        var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();r.addProperty("passed",passed);r.addProperty("error",error);r.addProperty("scenario",scenario);r.addProperty("phase",phase);r.addProperty("commandRawThree",rawThree);
        r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("scope","synthetic authoritative reaction/SP events; actual S2C/FSM/renderer; not natural input or original pixels");
        r.add("serverSamples",gson.toJsonTree(SERVER));r.add("worldFrames",gson.toJsonTree(FRAMES));var p=output.resolve("trace.json");Files.writeString(p,gson.toJson(r));artifact(p,"reaction-transform-client-trace");
    }catch(Exception e){throw new IllegalStateException("reaction-transform evidence save failed",e);}}
}
