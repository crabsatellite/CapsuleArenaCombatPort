package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Natural actor factory/input/network/render windows. Default and missile
 * diagnostic cameras only observe actual entities; no seek/rate/expiry helper.
 * The full normal funnel case keeps its existing input/mission driver. */
public final class ArenaActorObsClockClientTest {
    public static final String DEFAULT="runtime_render_actor_default_loop_clock";
    public static final String MISSILE="runtime_render_actor_missile_playrate";
    public static final String FUNNEL=ArenaFunnelLifecycleClientTest.NORMAL;
    private static String scenario="";
    private static int stage,ticks,generation,failures,wraps,heldTerminal,halfRateSamples,bursts,caseTickLimit;
    private static boolean done;
    private static boolean attackRequestPending;
    private static int requestSequence,requestTick,acceptedBursts;
    private static final List<JsonObject> INPUTS=new ArrayList<>();
    private static String frameFailure="";
    private static Path output;
    private static ZipOutputStream archive;
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Map<String,List<JsonObject>> FINISHED=new HashMap<>();
    private static final Map<Integer,Long> SEEN=new HashMap<>();
    private static final Set<Integer> ACTORS=new HashSet<>();
    private ArenaActorObsClockClientTest() { }
    public static boolean handles(String id){return DEFAULT.equals(id)||MISSILE.equals(id)||FUNNEL.equals(id);}
    public static void resetForBatch(String id){
        if(!handles(id))throw new IllegalArgumentException("unknown actor clock case");cleanup();scenario=id;
        stage=ticks=generation=failures=wraps=heldTerminal=halfRateSamples=bursts=0;done=false;frameFailure="";
        caseTickLimit=280;
        attackRequestPending=false;requestSequence=requestTick=acceptedBursts=0;INPUTS.clear();
        FRAMES.clear();ARTIFACTS.clear();ACTORS.clear();SEEN.clear();FINISHED.remove(id);
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/actor-clock-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;
        if(FUNNEL.equals(scenario)){
            Integer result=ArenaFunnelLifecycleClientTest.tick();
            if(result!=null){failures+=result;if(heldTerminal<2||FRAMES.size()<12)fail("natural funnel lacks a terminal hold window");return finish();}
            if(!frameFailure.isEmpty()){fail(frameFailure);return finish();}return null;
        }
        try {
            if(++ticks>caseTickLimit)throw new IllegalStateException("natural actor clock timeout stage="+stage+" wraps="+wraps+" half="+halfRateSamples);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            String unit=DEFAULT.equals(scenario)?"22093":"24209";
            if(stage==0){var request=new BareMetalCombatFixturePayload(unit,"named_missile_miss");generation=request.generation();PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var owner=owner();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!owner.onGround()||dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(owner)==null)return null;
                if(DEFAULT.equals(scenario))caseTickLimit=2*owner.getAttackFSM().getWeaponSlot(2).reloadTimeTicks+180;
                ArenaKeyboardFixture.tapSlot(2);stage=2;ticks=0;return null;}
            if(stage==2){if(ticks<6||owner.getWeaponSlot()!=2||owner.getSyncedAttackFsmState()!=dev.capsulearena.combat.AttackState.IDLE)return null;
                stage=3;ticks=0;requestAttack(owner);return null;}
            if(stage==3){
                for(var actor:actors())ACTORS.add(actor.getId());
                if(attackRequestPending&&owner.getCombatActionSequence()>requestSequence
                        &&owner.getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.RANGE_ATTACK){
                    acceptedBursts++;attackRequestPending=false;
                    var receipt=INPUTS.getLast();receipt.addProperty("acceptedSequence",owner.getCombatActionSequence());
                    receipt.addProperty("acceptedTick",ticks);ArenaRuntimeTests.releasePrimaryAttack();
                }
                if(attackRequestPending&&ticks-requestTick>20){
                    attackRequestPending=false;ArenaRuntimeTests.releasePrimaryAttack();INPUTS.getLast().addProperty("notAccepted",true);
                }
                if(DEFAULT.equals(scenario)&&wraps>=4&&FRAMES.size()>=24)return finish();
                if(MISSILE.equals(scenario)&&halfRateSamples>=8&&FRAMES.size()>=12)return finish();
                // These actors naturally expire after roughly one visible loop.
                // Obtain the second full window via another genuine ready shot,
                // never by extending their lifetime or reducing the loop gate.
                if(DEFAULT.equals(scenario)&&!attackRequestPending&&!ACTORS.isEmpty()&&actors().isEmpty()&&bursts<12
                        &&owner.getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.IDLE
                        &&owner.getSyncedWeaponHudCooldownCurrent(2)==0
                        &&owner.getSyncedWeaponHudAmmoCurrent(2)>=2){requestAttack(owner);}
            }return null;
        }catch(Throwable e){fail(e.toString());CapsuleArena.LOGGER.error("[Arena actor OBS clock] {} failed",scenario,e);return finish();}
    }
    private static List<ArenaProjectileEntity> actors(){
        var owner=owner();var level=Minecraft.getInstance().level;if(owner==null||level==null)return List.of();
        return level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(150),a->a.getOwner()==owner&&!a.isImpactOnly());
    }
    private static void requestAttack(UnitEntity owner){
        requestSequence=owner.getCombatActionSequence();requestTick=ticks;attackRequestPending=true;bursts++;
        var row=new JsonObject();row.addProperty("request",bursts);row.addProperty("tick",ticks);
        row.addProperty("previousSequence",requestSequence);row.addProperty("ammo",owner.getSyncedWeaponHudAmmoCurrent(2));
        row.addProperty("cooldown",owner.getSyncedWeaponHudCooldownCurrent(2));INPUTS.add(row);
        ArenaRuntimeTests.pressPrimaryAttack(2);
    }
    public static ArenaCreateFangClientTest.DiagnosticView cameraView(float partial){
        if(done||stage!=3||FUNNEL.equals(scenario)||!active()||owner()==null)return null;
        var live=actors();if(live.isEmpty())return null;
        var low=live.getFirst().getPosition(partial);var high=low;
        for(var actor:live){var p=actor.getPosition(partial);low=new net.minecraft.world.phys.Vec3(Math.min(low.x,p.x),Math.min(low.y,p.y),Math.min(low.z,p.z));
            high=new net.minecraft.world.phys.Vec3(Math.max(high.x,p.x),Math.max(high.y,p.y),Math.max(high.z,p.z));}
        var center=low.add(high).scale(.5);double radius=high.distanceTo(low)*.5+4;
        double distance=dev.capsulearena.client.camera.DiagnosticCameraFit.sphereDistance(radius,dev.capsulearena.client.camera.ArenaCameraController.fov(partial),2.5);
        var position=center.add(new net.minecraft.world.phys.Vec3(1,.65,-1).normalize().scale(distance));var direction=center.subtract(position).normalize();
        return new ArenaCreateFangClientTest.DiagnosticView(position,(float)Math.toDegrees(Math.atan2(-direction.x,direction.z)),
                (float)-Math.toDegrees(Math.atan2(direction.y,Math.hypot(direction.x,direction.z))));
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||!active()||(!FUNNEL.equals(scenario)&&stage!=3))return;
        try {
            var observed=new ArrayList<JsonObject>();var gson=new GsonBuilder().create();
            for(var actor:actors()){
                var queries=ArenaProjectileRenderer.sourceActorObsFrameQueries(actor.getId());
                for(var q:queries){
                    if(q.sequence()<=SEEN.getOrDefault(actor.getId(),0L))continue;
                    SEEN.put(actor.getId(),q.sequence());ACTORS.add(actor.getId());
                    var row=new JsonObject();row.addProperty("id",actor.getId());row.addProperty("uuid",actor.getUUID().toString());
                    row.addProperty("weapon",actor.getSourceWeaponId());row.addProperty("modelPath",actor.getProjectileModelPath());
                    row.addProperty("drawnFrame",ArenaProjectileRenderer.sourceActorDrawnFrame(actor.getId()));row.addProperty("drawnAction",ArenaProjectileRenderer.sourceActorDrawnAction(actor.getId()));
                    row.addProperty("meshDrawn",ArenaProjectileRenderer.sourceActorDrawnQuerySequence(actor.getId())==q.sequence());
                    if(ArenaProjectileRenderer.sourceActorDrawnQuerySequence(actor.getId())==q.sequence())
                        row.add("submission",gson.toJsonTree(ArenaProjectileRenderer.sourceActorModelSubmission(actor.getId())));
                    row.add("optionalRibbon",gson.toJsonTree(ArenaProjectileRenderer.lastOptionalRibbonDraw(actor.getId())));
                    row.add("query",gson.toJsonTree(q));row.add("position",gson.toJsonTree(actor.position()));observed.add(row);
                    if(q.clockOrigin().equals("model-advance")&&q.currentFrame()<q.previousFrame()){
                        if(!q.looping()||q.currentFrame()!=0||!q.eventFrames().isEmpty()||!q.actionEffectIdsBefore().equals(q.actionEffectIdsAfter()))
                            throw new IllegalStateException("actor loop synthesized an early head/tail or destroyed action effects");wraps++;
                    }
                    if(q.action().equals("funnel_wait")&&q.previousFrame()==q.terminalFrame()&&q.currentFrame()==q.terminalFrame()){
                        if(q.looping()||!q.eventFrames().isEmpty())throw new IllegalStateException("native wait terminal hold restarted");heldTerminal++;
                    }
                    if(q.model().endsWith("/1875.mod")&&q.action().equals("default")&&q.consumedRate()==.5f&&q.nextRate()==.5f)halfRateSamples++;
                }
            }
            if(observed.isEmpty())return;
            if(FRAMES.size()>=600)throw new IllegalStateException("bounded actor world frame window exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            byte[] bytes;try(var pixels=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=pixels.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            var frame=new JsonObject();frame.add("actors",gson.toJsonTree(observed));frame.addProperty("file",name);frame.addProperty("sha256",hash(bytes));
            frame.addProperty("gameTick",Minecraft.getInstance().level.getGameTime());frame.addProperty("diagnosticObserver",!FUNNEL.equals(scenario));
            frame.add("camera",gson.toJsonTree(camera.getPosition()));frame.add("view",gson.toJsonTree(view.get(new float[16])));frame.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(frame);
        }catch(Throwable e){frameFailure=e.toString();}
    }
    private static void fail(String message){failures++;CapsuleArena.LOGGER.error("[Arena actor clock] {} {}",scenario,message);}
    private static Integer finish(){done=true;cleanup();
        try {Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();
            r.addProperty("scenario",scenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("passed",failures==0);
            r.add("fixedAnimationInputs",FixedAnimationInputEvidence.snapshot());
            r.addProperty("frameFailure",frameFailure);r.addProperty("wraps",wraps);r.addProperty("terminalHolds",heldTerminal);r.addProperty("halfRateSamples",halfRateSamples);
            r.addProperty("naturalAttackBursts",bursts);
            r.addProperty("caseTickLimit",caseTickLimit);
            r.addProperty("acceptedAttackBursts",acceptedBursts);r.add("attackInputs",gson.toJsonTree(INPUTS));
            r.add("actorIds",gson.toJsonTree(ACTORS));r.add("frames",gson.toJsonTree(FRAMES));
            r.addProperty("inputScope","KeyboardHandler slot2; KeyMapping attack; real C2S/S2C; no pose/rate/damage/actor expiry helper");
            r.addProperty("scope","actual actor model OBS float queries/loops/hold/absolute rate and world frames; network exit adapter labelled separately; not original pixels/PCM or full resource/lifetime parity");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");
            for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
                a.addProperty("kind",file.equals(p)?"actor-obs-clock-trace":"actor-obs-clock-world-frames");ARTIFACTS.add(a);}
            FINISHED.put(scenario,List.copyOf(ARTIFACTS));
        }catch(Exception e){fail(e.toString());}return failures;}
    public static List<JsonObject> artifacts(String id){return FINISHED.getOrDefault(id,List.of());}
    public static void cleanup(){ArenaRuntimeTests.releasePrimaryAttack();if(FUNNEL.equals(scenario))ArenaFunnelLifecycleClientTest.cleanup();
        if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    private static boolean active(){return scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
