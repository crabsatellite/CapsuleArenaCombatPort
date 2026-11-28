package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaParticleDrawPlan;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Real slot keys -> C2S -> chronological node flags -> one actual effect
 * emitter's framebuffer delta. No forced event, light, frame or extra draw. */
public final class ArenaGlobalLightClientTest {
    public static final String SCENARIO="runtime_render_global_light_visibility";
    private record Case(String form,int slot,boolean visible) {}
    private static final List<Case> CASES=List.of(new Case("10042",0,true),new Case("10042",1,true),
            new Case("10042",2,true),new Case("10042",0,true),new Case("10014",0,true),
            new Case("10014",3,true),new Case("10014",0,true),new Case("10001",0,true),
            new Case("10001",1,false),new Case("10001",0,true));
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static final List<JsonObject> ADMISSIONS=new ArrayList<>(),FRAMES=new ArrayList<>(),PHASES=new ArrayList<>(),ARTIFACTS=new ArrayList<>(),DRAW_PLANS=new ArrayList<>();
    private static final Map<String,Set<Integer>> IDS=new HashMap<>();
    private static int index,stage,ticks,generation,ownerId=-1,failures,selectedEffect=-1,selectedEmitter=-1,choice;
    private static int observerAngle;
    private static boolean done;private static String frameError="";
    private static Path output;private static NativeImage before;private static JsonObject pending;
    private static List<MechVfx.ObsEffectSnapshot> selected=List.of();
    private ArenaGlobalLightClientTest() {}
    private static boolean active(){return !done&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void resetForBatch(){cleanup();index=stage=ticks=generation=failures=choice=observerAngle=0;ownerId=-1;done=false;frameError="";
        ADMISSIONS.clear();FRAMES.clear();PHASES.clear();ARTIFACTS.clear();DRAW_PLANS.clear();IDS.clear();selected=List.of();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/global-light-")+UUID.randomUUID());}
    public static void cleanup(){if(before!=null)before.close();before=null;pending=null;selectedEffect=selectedEmitter=-1;}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public record DiagnosticView(net.minecraft.world.phys.Vec3 position,float yaw,float pitch) {}
    /** Observer fixture only. Actual source node/effect positions, facing,
     * hide flags and simulation are untouched; not pilot-camera parity. */
    public static DiagnosticView cameraView(float partial){
        if(!active()||stage<2)return null;var g=owner();if(g==null||g.getId()!=ownerId)return null;
        var center=g.getPosition(partial).add(0,g.getBbHeight()*.55,0);
        double radius=Math.hypot(g.getBbHeight(),g.getBbWidth())*.6;
        double distance=dev.capsulearena.client.camera.DiagnosticCameraFit.sphereDistance(radius,
                dev.capsulearena.client.camera.ArenaCameraController.fov(partial),1.25);
        observerAngle=(ticks/8)%4;double a=Math.toRadians(observerAngle*90);
        var eye=center.add(Math.sin(a)*distance,distance*.18,Math.cos(a)*distance);
        var d=center.subtract(eye).normalize();return new DiagnosticView(eye,(float)Math.toDegrees(Math.atan2(-d.x,d.z)),
                (float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    public static Integer tick(){
        if(done)return failures;
        try{
            if(!frameError.isBlank())throw new IllegalStateException(frameError);
            if(++ticks>180)throw new IllegalStateException("global-light phase timeout index="+index+" stage="+stage);
            Case c=CASES.get(index);var g=owner();
            if(stage==0){
                if(g==null||!g.getUnitId().equals(c.form())){var request=new BareMetalCombatFixturePayload(c.form(),"visual_melee_no_target");
                    generation=request.generation();PacketDistributor.sendToServer(request);}
                stage=1;ticks=0;return null;
            }
            if(g==null||g.getTestFixtureGeneration()!=generation||!g.hasAppliedUnitDefinition()||!g.getUnitId().equals(c.form()))return null;
            ownerId=g.getId();
            if(stage==1){if(ticks<12||MechVfx.obsEffectSnapshot(ownerId).isEmpty())return null;
                ArenaKeyboardFixture.tapSlot(c.slot());stage=2;ticks=0;return null;}
            if(stage==2){
                if(g.getWeaponSlot()!=c.slot()||g.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<8)return null;
                selected=MechVfx.obsEffectSnapshot(ownerId).stream().filter(e->e.globalScope()&&g.getUnitDefinition().isSourceGlobalWeaponLightNode(e.bone())).toList();
                if(selected.isEmpty())throw new IllegalStateException("source Global resources absent");
                Set<Integer> ids=new LinkedHashSet<>(selected.stream().map(MechVfx.ObsEffectSnapshot::id).toList());
                var old=IDS.putIfAbsent(c.form(),ids);if(old!=null&&!old.equals(ids))throw new IllegalStateException("slot change replaced persistent resources");
                stage=3;ticks=0;return null;
            }
            if(stage==3){
                if(ticks<10)return null;
                var rows=ADMISSIONS.stream().filter(r->r.get("phase").getAsInt()==index).toList();
                if(rows.size()<selected.size()*3)return null;
                if(DRAW_PLANS.stream().filter(r->r.get("phase").getAsInt()==index).count()<3)return null;
                for(var r:rows)if(r.get("renderEnabled").getAsBoolean()!=c.visible()||r.get("nodeVisible").getAsBoolean()!=c.visible())
                    throw new IllegalStateException("actual Global visibility differs from source node flags "+c);
                for(var e:selected){
                    long positive=FRAMES.stream().filter(r->r.get("phase").getAsInt()==index&&r.get("effect").getAsInt()==e.id()&&r.get("changedPixels").getAsInt()>0).count();
                    if(c.visible()&&positive<2)return null;
                    if(!c.visible()&&positive>0)throw new IllegalStateException("hidden sword submitted pixels");
                }
                var phase=new JsonObject();phase.addProperty("phase",index);phase.addProperty("form",c.form());phase.addProperty("slot",c.slot());
                phase.addProperty("visible",c.visible());phase.add("resourceIds",GSON.toJsonTree(selected.stream().map(MechVfx.ObsEffectSnapshot::id).toList()));
                phase.addProperty("admissionRows",rows.size());PHASES.add(phase);cleanup();selected=List.of();
                if(++index==CASES.size()){save(true,"");done=true;return 0;}
                stage=0;ticks=0;
            }
        }catch(Throwable e){failures=1;save(false,e.toString());cleanup();done=true;return 1;}
        return null;
    }
    public static void observeAdmission(int entity,int effect,String node,boolean visible,boolean renderEnabled,boolean oldHardpointAllowed){
        if(!active()||entity!=ownerId||stage!=3||selected.stream().noneMatch(e->e.id()==effect))return;
        if(ADMISSIONS.size()>2000){frameError="bounded admission limit";return;}
        var row=new JsonObject();Case c=CASES.get(index);row.addProperty("phase",index);row.addProperty("form",c.form());row.addProperty("slot",c.slot());
        row.addProperty("effect",effect);row.addProperty("node",node);row.addProperty("nodeVisible",visible);row.addProperty("renderEnabled",renderEnabled);
        row.addProperty("oldHardpointAllowed",oldHardpointAllowed);row.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());ADMISSIONS.add(row);
    }
    public static void prepareFrame(ArenaParticleDrawPlan plan){
        selectedEffect=selectedEmitter=-1;if(!active()||stage!=3)return;
        var choices=new LinkedHashMap<Integer,ArenaParticleDrawPlan.Batch>();
        for(var b:plan.batches())if(selected.stream().anyMatch(e->e.id()==b.effect().effectId))choices.putIfAbsent(b.effect().effectId,b);
        var observed=new JsonObject();observed.addProperty("phase",index);observed.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());
        observed.add("actualDrawEffectIds",GSON.toJsonTree(choices.keySet()));DRAW_PLANS.add(observed);
        if(!CASES.get(index).visible()){
            if(!choices.isEmpty())frameError="source-hidden Global effect reached actual emitter draw plan";
            return;
        }
        if(FRAMES.size()>100)return;
        choices.entrySet().removeIf(e->FRAMES.stream().filter(r->r.get("phase").getAsInt()==index&&r.get("effect").getAsInt()==e.getKey()&&r.get("changedPixels").getAsInt()>0).count()>=2);
        if(choices.isEmpty())return;var values=new ArrayList<>(choices.values());var b=values.get(choice++%values.size());
        selectedEffect=b.effect().effectId;selectedEmitter=b.emitterIndex();
    }
    public static void beforeEmitter(ArenaEffect effect,int emitter){
        if(!active()||stage!=3||before!=null||effect.effectId!=selectedEffect||emitter!=selectedEmitter)return;
        pending=new JsonObject();pending.addProperty("phase",index);pending.addProperty("form",CASES.get(index).form());pending.addProperty("slot",CASES.get(index).slot());
        pending.addProperty("diagnosticObserver",true);pending.addProperty("observerAngle",observerAngle);
        pending.add("observer",GSON.toJsonTree(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()));
        pending.addProperty("effect",effect.effectId);pending.addProperty("emitter",emitter);pending.addProperty("path",selected.stream().filter(e->e.id()==effect.effectId).findFirst().orElseThrow().path());
        before=frame();
    }
    public static void afterEmitter(){
        if(before==null)return;
        try(var after=frame()){
            int pixels=0;for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++)if(before.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y))pixels++;
            pending.addProperty("changedPixels",pixels);pending.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());
            pending.add("before",saveFrame(before,"frame-"+FRAMES.size()+"-before.png"));pending.add("after",saveFrame(after,"frame-"+FRAMES.size()+"-after.png"));FRAMES.add(pending);
        }catch(Exception e){frameError=e.toString();}finally{before.close();before=null;pending=null;}
    }
    private static NativeImage frame(){
        int active=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        int texture=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        int read=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int pack=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT);
        try{return Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
        finally{com.mojang.blaze3d.systems.RenderSystem.activeTexture(active);com.mojang.blaze3d.systems.RenderSystem.bindTexture(texture);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,read);org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,draw);
            org.lwjgl.opengl.GL11.glPixelStorei(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT,pack);}
    }
    private static JsonObject saveFrame(NativeImage image,String name)throws Exception{Files.createDirectories(output);Path p=output.resolve(name);image.writeToFile(p);return artifact(p,"global-light-emitter-frame");}
    private static JsonObject artifact(Path p,String kind)throws Exception{var row=new JsonObject();row.addProperty("path",root().relativize(p).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));row.addProperty("kind",kind);ARTIFACTS.add(row);return row;}
    private static void save(boolean passed,String error){try{Files.createDirectories(output);var row=new JsonObject();row.addProperty("scenario",SCENARIO);
        row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("passed",passed);row.addProperty("error",error);row.addProperty("originalParity",false);
        row.add("phases",GSON.toJsonTree(PHASES));row.add("admissions",GSON.toJsonTree(ADMISSIONS));row.add("frames",GSON.toJsonTree(FRAMES));row.add("actualDrawPlans",GSON.toJsonTree(DRAW_PLANS));
        Path p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(row)+"\n");artifact(p,"global-light-real-keys-flags-emitter-pixels");
        dev.capsulearena.CapsuleArena.LOGGER.info("[Arena Global light] passed={} phases={} frames={} receipt={}",passed,PHASES.size(),FRAMES.size(),p);
        }catch(Exception e){throw new IllegalStateException("Global light evidence failure",e);}}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
