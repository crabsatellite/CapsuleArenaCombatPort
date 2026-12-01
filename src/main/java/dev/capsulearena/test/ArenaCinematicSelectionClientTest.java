package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.*;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
/** Attributed conditional scripts, real key4/attack/server journal/
 * production renderer in one world. No direct event/state/frame/pose injection. */
public final class ArenaCinematicSelectionClientTest {
    public static final String SCENARIO="runtime_render_cinematic_selection";
    public static final String PLAINTEXT_UNIT_11126="runtime_render_plaintext_unit11126_selection";
    public static final String PLAINTEXT_UNIT_25010="runtime_render_plaintext_unit25010_selection";
    public static final String SCENE_SCALE="runtime_render_scene_unit10013_scale";
    public static final String SCENE_DIRECTION="runtime_render_scene_unit16028_direction";
    public static final String TARGET_CONTACT="runtime_render_cinematic_target_contacts";
    public static final String CONTACT_AUDIO="runtime_render_cinematic_contact_audio";
    public static final String MISSING_NODES="runtime_render_cinematic_missing_nodes";
    public static final String REJECTED_SELECTION="runtime_render_cinematic_rejected_selection";
    public static final String FRAMING="runtime_render_cinematic_framing";
    public static final String FRAMING_PITCH="runtime_render_cinematic_framing_pitch";
    public static final String TRACE_OVERRIDE="runtime_render_cinematic_trace_override";
    public static final String CALLBACK="runtime_render_cinematic_callback";
    private static final List<String> COMPILED_FORMS=List.of("12005","12007","13004","14003","22121");
    private static List<String> forms=COMPILED_FORMS;
    private static String scenario=SCENARIO;
    private static int index,stage,ticks,generation,failures,lastTick=-1;private static volatile int ownerId=-1;private static boolean done,entered;
    private static final List<JsonObject> SOUND_CHANNELS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> PREPARED_SOUNDS=new ArrayList<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||!(event.getSound() instanceof dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance s)||s.sourceEvent().contact().ownerId()!=ownerId)return;
        var row=new JsonObject();var gson=new Gson();row.add("sourceEvent",gson.toJsonTree(s.sourceEvent()));row.addProperty("handle",s.handle());row.addProperty("slot",s.sampleSlotIndex());row.addProperty("gain",s.getVolume());row.addProperty("relative",s.isRelative());row.addProperty("attenuation",s.getAttenuation().name());row.add("channel",gson.toJsonTree(s.channelStartObservation()));row.addProperty("callbackNanos",System.nanoTime());SOUND_CHANNELS.add(row);
    };
    private static JsonObject draw;private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static JsonObject targetRoot;
    private static int retainedTargetId=-1;
    public static void observeTargetRoot(UnitEntity target,dev.capsulearena.client.render.SourceCinematicModelParenting.Binding link,float[] root,float[] parent,float scale,List<String> meshes){
        var mc=Minecraft.getInstance();if(!observesTarget(target))return;
        var row=new JsonObject();var gson=new Gson();row.addProperty("targetId",target.getId());row.addProperty("physicalX",target.getX());row.addProperty("physicalY",target.getY());row.addProperty("physicalZ",target.getZ());
        row.addProperty("ownerId",link==null?-1:link.owner().getId());row.addProperty("callPc",link==null?-1:link.callPc());row.addProperty("node",link==null?"":link.node());row.addProperty("scale",scale);
        row.add("renderRoot",gson.toJsonTree(root));row.add("parentNode",gson.toJsonTree(parent));row.add("submittedMeshNodes",gson.toJsonTree(meshes));row.addProperty("tick",target.level().getGameTime());targetRoot=row;
    }
    public static boolean observesTarget(UnitEntity target){var level=Minecraft.getInstance().level;if(done||level==null||!(level.getEntity(ownerId) instanceof UnitEntity owner))return false;if(owner.getSpecialPrimaryTargetId()>=0)retainedTargetId=owner.getSpecialPrimaryTargetId();return retainedTargetId==target.getId();}
    private static Path output;private static ZipOutputStream archive;private static String frameFailure="";
    private static final Map<String,List<Map<String,Object>>> HIERARCHIES=new LinkedHashMap<>();
    private static final Set<String> HANDLED_SCENARIOS=Set.of(SCENARIO,PLAINTEXT_UNIT_11126,PLAINTEXT_UNIT_25010,SCENE_SCALE,SCENE_DIRECTION,TARGET_CONTACT,CONTACT_AUDIO,MISSING_NODES,REJECTED_SELECTION,FRAMING,FRAMING_PITCH,TRACE_OVERRIDE,CALLBACK);
    private ArenaCinematicSelectionClientTest(){}
    public static boolean handles(String value){return value!=null&&HANDLED_SCENARIOS.contains(value);}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void cleanup(){net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);ArenaRuntimeTests.releasePrimaryAttack();dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();draw=null;if(archive!=null)try{archive.close();}catch(Exception e){throw new IllegalStateException(e);}finally{archive=null;}}
    public static void resetForBatch(){resetForScenario(SCENARIO);}
    public static void resetForScenario(String value){
        if(!handles(value))throw new IllegalArgumentException("unknown cinematic selection scenario "+value);
        cleanup();scenario=value;forms=value.equals(PLAINTEXT_UNIT_11126)?List.of("11126"):value.equals(PLAINTEXT_UNIT_25010)?List.of("25010"):value.equals(SCENE_SCALE)?List.of("10013","10061","10062"):value.equals(SCENE_DIRECTION)?List.of("16028"):value.equals(TARGET_CONTACT)?List.of("10003","11020"):value.equals(CONTACT_AUDIO)?List.of("13020","13036"):value.equals(MISSING_NODES)?List.of("10007","12023","21022","24748"):value.equals(REJECTED_SELECTION)?List.of("10253","14024","15064","15095","24742"):value.equals(FRAMING)||value.equals(FRAMING_PITCH)?List.of("24748"):value.equals(TRACE_OVERRIDE)?List.of("24426"):COMPILED_FORMS;
        if(value.equals(CALLBACK))forms=List.of("13042");
        index=stage=ticks=generation=failures=0;ownerId=lastTick=retainedTargetId=-1;done=entered=false;draw=null;frameFailure="";FRAMES.clear();ARTIFACTS.clear();HIERARCHIES.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/cinematic-selection-")+UUID.randomUUID());
        SOUND_CHANNELS.clear();PREPARED_SOUNDS.clear();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static boolean observes(UnitEntity e){return !done&&e.getId()==ownerId&&scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>500)throw new IllegalStateException("cinematic selection timeout "+forms.get(index)+" stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var form=forms.get(index);var d=dev.capsulearena.data.UnitRegistry.getUnit(form);
                var w=d.getCombatWeapon(3);String family=w.getSpecialAttackFamily().getId();
                if(scenario.equals(SCENE_SCALE)||scenario.equals(SCENE_DIRECTION)||scenario.equals(TARGET_CONTACT)||scenario.equals(CONTACT_AUDIO)||scenario.equals(MISSING_NODES)||scenario.equals(REJECTED_SELECTION)||scenario.equals(FRAMING)||scenario.equals(FRAMING_PITCH)||scenario.equals(TRACE_OVERRIDE))family+="_yaw90";
                var request=new BareMetalCombatFixturePayload(form,family);generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            if(!(mc.player.getVehicle() instanceof UnitEntity e)||e.getTestFixtureGeneration()!=generation||!e.hasAppliedUnitDefinition())return null;
            ownerId=e.getId();
            if(stage==1){if(ticks<16||e.getSourceSp()!=30000)return null;
                if(scenario.equals(FRAMING_PITCH)){
                    dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                    ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,8,1.0f/60.0f);
                    if(!dev.capsulearena.client.camera.ArenaMouseInputController.ownsOrientation(e))throw new IllegalStateException("real logical mouse did not own incoming camera pitch");
                }
                ArenaKeyboardFixture.tapSlot(3);next(2);return null;}
            if(stage==2){if(e.getWeaponSlot()!=3||e.getSyncedAttackFsmState()!=AttackState.IDLE||draw==null||draw.get("selectedSlot").getAsInt()!=3)return null;
                var banks=new JsonArray();boolean readyAll=true;for(int slot=0;slot<4;slot++){var w=e.getUnitDefinition().getCombatWeapon(slot);if(w==null)continue;String path=w.getSourceProfile().soundPath();var prepared=dev.capsulearena.client.audio.SourceAudioBufferWarmup.snapshotFor(path);if(!path.isEmpty()&&(prepared==null||!prepared.ready()))readyAll=false;var bank=new JsonObject();bank.addProperty("slot",slot);bank.addProperty("weapon",w.getSourceWeaponId());bank.addProperty("path120",path);if(prepared!=null)bank.add("buffer",new Gson().toJsonTree(prepared));banks.add(bank);}
                if(!readyAll)return null;
                var ready=new JsonObject();ready.addProperty("form",e.getUnitId());ready.addProperty("beforeAttackNanos",System.nanoTime());ready.add("banks",banks);PREPARED_SOUNDS.add(ready);
                ArenaRuntimeTests.pressPrimaryAttack(1);next(3);return null;}
            if(stage==3){
                entered|=AttackFSM.isSpecialState(e.getSyncedAttackFsmState());
                if(!entered||e.getSyncedAttackFsmState()!=AttackState.IDLE||draw==null||!"IDLE".equals(draw.get("state").getAsString()))return null;
                var p=SourceWeaponNodeScripts.profile(forms.get(index),3,e.getAttackFSM().getWeaponSlot(3).getSourceWeaponId());
                var s=SourceWeaponNodeScripts.decode(e.getSourceWeaponNodeScript());
                // The server replicates the calls a third-party observer runs; a call only the
                // caster's own client runs (22121's ChangeWeapon at PC 20) is applied by this client.
                var role=dev.capsulearena.client.render.SourceRoleWeaponNodeCalls.applied(e.getId());
                var executed=new java.util.ArrayList<Integer>(role);
                if(s!=null)for(var stamp:s.stamps())executed.add(p.events().get(stamp.eventIndex()).callPc());
                var attributed=new java.util.ArrayList<Integer>(p.events().stream().map(SourceWeaponNodeScripts.Event::callPc).toList());
                java.util.Collections.sort(executed);java.util.Collections.sort(attributed);
                if(s==null||!executed.equals(attributed))throw new IllegalStateException("natural script omitted original selection calls "+forms.get(index)
                        +" replicated+role="+executed+" attributed="+attributed+" role="+role);
                int replicated=p.events().size()-role.size();
                if(FRAMES.stream().noneMatch(f->forms.get(index).equals(f.get("form").getAsString())&&"IDLE".equals(f.get("state").getAsString())&&f.get("eventCount").getAsInt()==replicated))return null;
                if(dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(ownerId).stream().anyMatch(o->o.soundSourceAdmitted&&(o.sound==null||o.sound.channel()==null&&o.sound.rejection()==null)))return null;
                if(scenario.equals(CALLBACK)){
                    var contacts=dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(ownerId);
                    var custom=contacts.stream().filter(o->o.branch.equals("custom-callback-ray")).toList();
                    if(custom.isEmpty())throw new IllegalStateException("source B6C body never produced an actual ray");
                    for(var contact:custom){
                        if(contact.callbackExecution==null||!contact.callbackExecution.actualReturn()||contact.callbackExecution.queries().isEmpty())throw new IllegalStateException("callback bytecode/query/RETURN evidence absent");
                        if(contact.effectId>=0&&(contact.drawCalls<=0||contact.submittedParticles<=0))throw new IllegalStateException("callback impact has no actual draw");
                        if(contact.traceEffectId>=0&&(contact.traceDrawCalls<=0||contact.traceSubmittedParticles<=0))throw new IllegalStateException("callback beam has no actual draw");
                    }
                    if(contacts.stream().anyMatch(o->o.branch.equals("custom-callback-unresolved")))throw new IllegalStateException("selected callback case contains an OPEN consumer");
                }
                if(++index==forms.size()){finish(true,"");return 0;}entered=false;draw=null;lastTick=retainedTargetId=-1;next(0);return null;
            }
        }catch(Exception e){failures=1;finish(false,e.toString());CapsuleArena.LOGGER.error("[Arena cinematic selections] FAIL",e);return 1;}
        return null;
    }
    private static void next(int value){stage=value;ticks=0;}
    public static void beforeWorldFrame(){draw=null;targetRoot=null;ArenaStreakSubmissionTrace.beginWorldFrame();}
    public static void observeDraw(UnitEntity e,BakedArenaModel model,SourceWeaponVisibility.Mask mask,List<String> submitted,
            dev.capsulearena.client.animation.AnimationBinding binding,float[] modelRoot){
        if(!observes(e))return;var g=new GsonBuilder().create();var row=new JsonObject();var s=SourceWeaponNodeScripts.decode(e.getSourceWeaponNodeScript());
        row.addProperty("form",e.getUnitId());row.addProperty("tick",e.level().getGameTime());row.addProperty("stage",stage);row.addProperty("state",e.getSyncedAttackFsmState().name());
        row.addProperty("selectedSlot",e.getWeaponSlot());row.addProperty("actionOwnerSlot",e.getCombatActiveSlot());row.addProperty("eventCount",s==null?0:s.stamps().size());
        row.add("journal",g.toJsonTree(s));row.add("cinematicClock",g.toJsonTree(e.getSourceCinematicClock()));
        var clock=e.getSourceCinematicClock();if(clock!=null){var timeline=e.getUnitDefinition().getCombatWeapon(3).getSourceCinematicTimeline(clock.initialRemainingTicks20());if(timeline!=null){row.add("targetEffectCalls",g.toJsonTree(timeline.targetEffectCalls()));row.add("targetActionStarts",g.toJsonTree(timeline.actions()));}}
        row.add("targetContacts",g.toJsonTree(dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(e.getId())));
        row.add("actionDraw",g.toJsonTree(UnitMeshRenderer.lastActionDraw(e)));row.add("hiddenNodes",g.toJsonTree(mask.hiddenNodes()));
        row.add("camera",g.toJsonTree(dev.capsulearena.client.camera.ArenaSpecialCameraController.lastViewObservation()));
        row.add("modelRoot",g.toJsonTree(modelRoot));
        if((scenario.equals(FRAMING)||scenario.equals(FRAMING_PITCH))&&binding!=null){
            double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},hi={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
            for(var bone:model.getMeshBones())if(submitted.contains(bone.name)){var tm=binding.getCorrectedWorldTM(model.sourceIndex(bone));for(var group:bone.meshGroups)for(short raw:group.indices){int i=Short.toUnsignedInt(raw)*3;double x=group.positions[i]*tm[0]+group.positions[i+1]*tm[4]+group.positions[i+2]*tm[8]+tm[12],y=group.positions[i]*tm[1]+group.positions[i+1]*tm[5]+group.positions[i+2]*tm[9]+tm[13],z=-(group.positions[i]*tm[2]+group.positions[i+1]*tm[6]+group.positions[i+2]*tm[10]+tm[14]);double[] p={x*modelRoot[0]+y*modelRoot[4]+z*modelRoot[8]+modelRoot[12],x*modelRoot[1]+y*modelRoot[5]+z*modelRoot[9]+modelRoot[13],x*modelRoot[2]+y*modelRoot[6]+z*modelRoot[10]+modelRoot[14]};for(int axis=0;axis<3;axis++){lo[axis]=Math.min(lo[axis],p[axis]);hi[axis]=Math.max(hi[axis],p[axis]);}}}
            if(Double.isFinite(lo[0])){row.add("drawMeshMinimum",g.toJsonTree(lo));row.add("drawMeshMaximum",g.toJsonTree(hi));}
        }
        var scene=dev.capsulearena.client.camera.ArenaSpecialCameraController.sceneEffects(e.getId());
        if(scene!=null){row.add("sceneEffects",g.toJsonTree(scene.snapshots()));row.add("sceneJournal",g.toJsonTree(scene.journal()));row.add("sceneInvocationFrames",g.toJsonTree(scene.invocationFrames()));row.add("sceneQueries",g.toJsonTree(scene.queries()));row.add("unportedSceneMethods",g.toJsonTree(scene.unportedMethods()));}
        if(!HIERARCHIES.containsKey(e.getUnitId())){
            var nodes=new ArrayList<Map<String,Object>>();for(var b:model.getAllBones())nodes.add(Map.of("name",b.name,"parent",b.parentIdx,"meshes",b.meshGroups==null?0:b.meshGroups.size()));
            HIERARCHIES.put(e.getUnitId(),List.copyOf(nodes));
        }
        row.add("submittedMeshNodes",g.toJsonTree(submitted));row.addProperty("model",e.getUnitDefinition().getModelId());draw=row;
    }
    public static void afterWorldFrame(){
        if(done||draw==null||scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))==false)return;
        int tick=draw.get("tick").getAsInt();if(tick==lastTick)return;lastTick=tick;
        try(var im=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            if(FRAMES.size()>=1800)throw new IllegalStateException("bounded cinematic frame corpus exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            byte[] bytes=im.asByteArray();String entry=String.format(Locale.ROOT,"%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(entry));archive.write(bytes);archive.closeEntry();
            var row=draw.deepCopy();if(targetRoot!=null)row.add("targetRoot",targetRoot.deepCopy());row.add("targetContacts",new Gson().toJsonTree(dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(ownerId)));row.add("streakSubmissions",ArenaStreakSubmissionTrace.frame());row.addProperty("pngEntry",entry);row.addProperty("pngSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static void finish(boolean passed,String error){
        try{cleanup();Files.createDirectories(output);var r=new JsonObject();r.addProperty("passed",passed);r.addProperty("error",error);r.addProperty("scenario",scenario);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.add("forms",new Gson().toJsonTree(forms));r.add("frames",new Gson().toJsonTree(FRAMES));
            r.addProperty("claimScope","actual MC key4/network/OBS callback VM/renderer/framebuffers; not original pixels, PCM or all-known-bug parity");
            r.add("contactSoundChannels",new Gson().toJsonTree(SOUND_CHANNELS));r.add("preparedContactSounds",new Gson().toJsonTree(PREPARED_SOUNDS));
            r.add("hierarchies",new Gson().toJsonTree(HIERARCHIES));
            var p=output.resolve("receipt.json");Files.writeString(p,new GsonBuilder().setPrettyPrinting().create().toJson(r));
            for(var file:List.of(p,output.resolve("frames.zip"))){var a=new JsonObject();a.addProperty("kind",file.equals(p)?"cinematic-selection-trace":"cinematic-selection-frame-archive");a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.add(a);}
            done=true;
        }catch(Exception e){throw new IllegalStateException("cinematic selection receipt failed",e);}
    }
}
