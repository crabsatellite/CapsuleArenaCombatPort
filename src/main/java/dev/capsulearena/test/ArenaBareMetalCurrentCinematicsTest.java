package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import java.util.HashSet;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Five programs, one world: real key/packet, damage, ANI, camera and actual isolated-stage framebuffer. */
public final class ArenaBareMetalCurrentCinematicsTest {
    public static final String SCENARIO="runtime_input_current_cinematics";
    private static final String[] UNITS={"10112","10113","10129","16001","16008"};
    private static final String[] FAMILIES={"special_ranged","special_melee","special_ranged","special_melee","special_melee"};
    private static int index,ticks,failures;
    private static Stage stage=Stage.PREPARE;
    private static long framesBefore,completedBefore,failuresBefore,drawTicks;
    private static boolean damaged,preparationDrawn;
    /** The target the cinematic captured; its retained damage lands at the cinematic final. */
    private static int capturedTargetId=-1;
    private static boolean cinematicOverlayObserved, cinematicHudSuppressed;
    private static String preparationAnimation;
    private static final HashSet<String> drawnAnimations=new HashSet<>();
    private static ArenaSpecialCameraAdmissionTrace trace;
    private static java.nio.file.Path stageOutput;
    private static com.google.gson.JsonArray stageFrames=new com.google.gson.JsonArray();
    private static int lastCapturedTick=-1,stageCaptureFailures;
    private static int[] unitStageCaptures=new int[UNITS.length];
    private ArenaBareMetalCurrentCinematicsTest(){}

    public static void resetForBatch(){
        index=0;ticks=0;failures=0;stage=Stage.PREPARE;trace=null;drawnAnimations.clear();
        stageFrames=new com.google.gson.JsonArray();lastCapturedTick=-1;stageCaptureFailures=0;
        unitStageCaptures=new int[UNITS.length];
        stageOutput=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."))
                .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/cinematic-stage-")+java.util.UUID.randomUUID());
    }
    public static Integer tick(){
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(trace==null)trace=new ArenaSpecialCameraAdmissionTrace(SCENARIO,UNITS.length);
        trace.observe();
        if(++ticks>600)return fail("stage timed out "+stage+" unit="+UNITS[index]);
        var mech=mc.player.getVehicle() instanceof UnitEntity g?g:null;
        switch(stage){
            case PREPARE -> {
                framesBefore=ArenaSpecialCameraController.appliedFrames();
                completedBefore=ArenaSpecialCameraController.completedNativeCallbacks();
                failuresBefore=ArenaSpecialCameraController.runtimeFailureCount();
                drawTicks=0;damaged=false;preparationDrawn=false;preparationAnimation=null;drawnAnimations.clear();
                capturedTargetId=-1;
                cinematicOverlayObserved=false;cinematicHudSuppressed=false;lastCapturedTick=-1;
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNITS[index],
                        FAMILIES[index]));
                advance(Stage.WAIT_READY);
            }
            case WAIT_READY -> {
                if(mech!=null&&UNITS[index].equals(mech.getUnitId())&&mech.getSourceSp()==30000){
                    var weapon=mech.getUnitDefinition().getCombatWeapon(3);
                    var base=FAMILIES[index].equals("special_melee")?"sp_melee":"sp_ranged";
                    preparationAnimation=weapon.getAnimations().get(base+"_combo");
                    if(preparationAnimation==null||weapon.getSourceCinematicTimeline(0)==null)
                        return fail("literal action[0] preparation binding/clock absent");
                    var key=mc.options.keyHotbarSlots[3];
                    if(key.getKey().getValue()!=GLFW.GLFW_KEY_4)return fail("source key4 mapping drift");
                    KeyMapping.click(key.getKey());advance(Stage.WAIT_SLOT);
                }
            }
            case WAIT_SLOT -> {if(mech!=null&&mech.getWeaponSlot()==3)advance(Stage.ARM);}
            case ARM -> {ArenaRuntimeTests.pressPrimaryAttack();advance(Stage.OBSERVE);}
            case OBSERVE -> {
                if(mech==null||!UNITS[index].equals(mech.getUnitId()))return null;
                if(mech.getSpecialAttackPhase()==SpecialAttackPhase.CINEMATIC){
                    cinematicOverlayObserved |= ArenaSpecialCameraController.active();
                    cinematicHudSuppressed |= dev.capsulearena.client.hud.ArenaBattleHudRenderer
                            .cinematicSuppressedLastFrame();
                    var target=mc.level.getEntity(mech.getSpecialPrimaryTargetId());
                    if(target instanceof LivingEntity&&mech.getSpecialControlledTargetCount()>=1)
                        capturedTargetId=target.getId();
                }
                var draw=UnitMeshRenderer.lastActionDraw(mech);
                if(draw!=null&&AttackFSM.isSpecialState(draw.state())){
                    if(draw.unexpectedSwapDraws()!=0||draw.rewinds()!=0)return fail("ANI restarted/swapped "+draw);
                    drawTicks++;drawnAnimations.add(draw.animation().toString());
                    if(draw.animation().getPath().equals((ContentIdentity.root()+"/animations/")+preparationAnimation+".ani")
                            &&mech.getSourceCinematicClock()!=null
                            &&mech.getSourceCinematicClock().sourceUpdate()
                                <mech.getUnitDefinition().getCombatWeapon(3).getSourceCinematicTimeline(
                                    mech.getSourceCinematicClock().initialRemainingTicks20()).firstActionUpdate())
                        preparationDrawn=true;
                }
                if(ArenaSpecialCameraController.runtimeFailureCount()!=failuresBefore)
                    return fail("new source program failed in production camera");
                long completed=ArenaSpecialCameraController.completedNativeCallbacks()-completedBefore;
                if(completed>0&&mech.getSyncedAttackFsmState()==AttackState.IDLE
                        &&!ArenaSpecialCameraController.active()){
                    long frames=ArenaSpecialCameraController.appliedFrames()-framesBefore;
                    damaged=mc.level.getEntity(capturedTargetId) instanceof LivingEntity captured
                            &&(captured.isDeadOrDying()||captured.getHealth()<captured.getMaxHealth());
                    if(completed!=1||!damaged||!preparationDrawn||frames<20||drawTicks<10||drawnAnimations.size()<3
                            ||!cinematicOverlayObserved||!cinematicHudSuppressed
                            ||unitStageCaptures[index]<10||stageCaptureFailures!=0
                            ||mech.getSpecialSpConsumeSequence()!=1||mech.getLastSpecialSpAfter()!=20000)
                        return fail("incomplete live path damaged="+damaged+" frames="+frames+
                            " preparationDrawn="+preparationDrawn+" drawTicks="+drawTicks+
                            " ANI="+drawnAnimations+" completed="+completed+
                            " overlay="+cinematicOverlayObserved+" hudSuppressed="+cinematicHudSuppressed);
                    CapsuleArena.LOGGER.info("[Arena current cinematic] unit={} passed=true key4=true damage=true "+
                                    "completed={} cameraFrames={} drawTicks={} preparation={} preparationDrawn={} animations={}",
                            UNITS[index],completed,frames,drawTicks,preparationAnimation,preparationDrawn,drawnAnimations);
                    if(++index==UNITS.length){saveStageTrace();return trace.finish();}
                    advance(Stage.PREPARE);
                }
            }
        }
        return null;
    }
    private static void advance(Stage next){stage=next;ticks=0;}
    private static int fail(String reason){
        failures++;CapsuleArena.LOGGER.error("[Arena current cinematic] {}",reason);
        saveStageTrace();
        return failures+(trace==null?1:trace.finish());
    }
    /** Production render-thread observation, before GUI; no alternate test renderer. */
    public static void captureStage(){
        if(!Boolean.getBoolean("capsulearena.tests.enabled")||!SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||index>=UNITS.length)return;
        var actor=ArenaSpecialCameraController.cinematicActor();
        if(actor==null||!actor.getUnitId().equals(UNITS[index])||actor.tickCount==lastCapturedTick)return;
        lastCapturedTick=actor.tickCount;
        try(var pixels=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            java.nio.file.Files.createDirectories(stageOutput);
            var path=stageOutput.resolve(UNITS[index]+"-tick-"+actor.tickCount+".png");pixels.writeToFile(path);
            var row=new com.google.gson.JsonObject();row.addProperty("unit",UNITS[index]);row.addProperty("tick",actor.tickCount);
            row.addProperty("frame",dev.capsulearena.client.renderer.ArenaCinematicStageRenderer.frames());
            row.addProperty("animation",actor.getCombatAnimationId());
            row.addProperty("framebuffer",path.toAbsolutePath().toString());
            row.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest
                    .getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path))));
            row.add("participants",new com.google.gson.Gson().toJsonTree(
                    dev.capsulearena.client.renderer.ArenaCinematicStageRenderer.lastParticipants()));
            row.add("drawn",new com.google.gson.Gson().toJsonTree(
                    dev.capsulearena.client.renderer.ArenaCinematicStageRenderer.lastDrawn()));
            int black=0,total=0,visible=0;
            for(int y=0;y<pixels.getHeight();y+=4)for(int x=0;x<pixels.getWidth();x+=4){
                int rgb=pixels.getPixelRGBA(x,y)&0xFFFFFF;
                if(rgb!=0)visible++;
                if(x<16||y<16||x>=pixels.getWidth()-16||y>=pixels.getHeight()-16){total++;if(rgb==0)black++;}
            }
            row.addProperty("blackBorderSamples",black);row.addProperty("borderSamples",total);
            row.addProperty("nonblackSamples",visible);stageFrames.add(row);unitStageCaptures[index]++;
        }catch(Exception error){stageCaptureFailures++;CapsuleArena.LOGGER.error("cinematic stage capture",error);}
    }
    private static void saveStageTrace(){
        if(stageOutput==null)return;
        try{
            java.nio.file.Files.createDirectories(stageOutput);
            var data=new com.google.gson.JsonObject();data.addProperty("scenario",SCENARIO);
            data.addProperty("captureFailures",stageCaptureFailures);data.add("frames",stageFrames);
            data.addProperty("scope","actual production stage per-MC-tick framebuffer, not native original pixel parity");
            java.nio.file.Files.writeString(stageOutput.resolve("frames.json"),
                    new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(data)+"\n");
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("cinematic stage trace",error);}
    }
    private enum Stage{PREPARE,WAIT_READY,WAIT_SLOT,ARM,OBSERVE}
}
