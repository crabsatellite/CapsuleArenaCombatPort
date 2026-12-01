package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.entity.*;
import dev.capsulearena.combat.*;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** All ten exact Fang-only bindings, actual input/network/node poses and GPU model scale. */
public final class ArenaCreateFangClientTest {
    public static final String SCENARIO="runtime_render_createfang_factory";
    private record Case(String unit,int slot,int count) {}
    private static final List<Case> CASES=List.of(new Case("10235",2,2),new Case("11079",2,3),new Case("14026",2,3),
            new Case("21034",2,2),new Case("22088",2,4),new Case("22091",1,4),new Case("22093",2,2),
            new Case("22110",2,6),new Case("22111",2,6),new Case("24426",2,6));
    private static int index,stage,ticks,totalTicks,ownerId=-1,failures,ammoBefore,minimumAmmo;
    private static boolean done,recording,sawAction;
    private static String renderFailure="";
    private static Path output;
    private static JsonArray phases=new JsonArray(),frames=new JsonArray();
    private static JsonArray effectFrames=new JsonArray();
    private static com.mojang.blaze3d.platform.NativeImage beforeEffect;
    private static JsonObject pendingEffect;
    private static boolean sampledEffectThisFrame;
    private static JsonObject pendingDraw;
    private static final List<JsonObject> BIRTHS=new CopyOnWriteArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final java.util.Map<Integer,Boolean> CULLING=new java.util.HashMap<>();
    private static ZipOutputStream archive;
    private static long bytes;
    private static CompletableFuture<JsonObject> serverSample;
    private static final Consumer<EntityJoinLevelEvent> BIRTH=event->{
        if(!recording||done||event.getLevel().isClientSide()||!(event.getEntity() instanceof ArenaProjectileEntity p)
                ||!(p.getOwner() instanceof UnitEntity g)||g.getId()!=ownerId||p.isImpactOnly())return;
        var c=CASES.get(index);var request=g.getSourceRangedScriptDispatchRequest();
        if(request==null||!request.api().equals("CreateFang"))return;
        var row=new JsonObject();row.addProperty("uuid",p.getUUID().toString());row.addProperty("id",p.getId());row.addProperty("node",request.node());
        row.addProperty("sourceMessage",g.getSourceRangedScriptInvocationCount());row.addProperty("fangId",p.getSourceFangId());
        row.addProperty("weapon",p.getSourceWeaponId());row.addProperty("model",p.getProjectileModelPath());row.addProperty("rawScale",p.getProjectileScaleRaw());
        var gson=new Gson();row.add("position",gson.toJsonTree(p.position()));row.add("ownerPosition",gson.toJsonTree(g.position()));
        row.add("combatOrigin",gson.toJsonTree(g.getSourceCombatOrigin()));
        int member=g.getUnitDefinition().getSourceWeaponSampleNodesForSlot(c.slot()).indexOf(request.node());
        row.add("networkPose",gson.toJsonTree(g.getSourceWeaponMemberSnapshot(c.slot(),member,8)));
        row.add("forward",gson.toJsonTree(p.getSourceModelForward()));row.add("secondary",gson.toJsonTree(p.getSourceModelSecondary()));BIRTHS.add(row);
    };
    public static void resetForBatch(){
        cleanup();index=stage=ticks=totalTicks=failures=0;ownerId=-1;done=recording=sawAction=false;renderFailure="";
        phases=new JsonArray();frames=new JsonArray();effectFrames=new JsonArray();BIRTHS.clear();ARTIFACTS.clear();archive=null;bytes=0;pendingDraw=null;serverSample=null;
        beforeEffect=null;pendingEffect=null;sampledEffectThisFrame=false;
        CULLING.clear();
        output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),"run",(ContentIdentity.researchPrefix()+"tests"),"createfang-"+UUID.randomUUID());
        NeoForge.EVENT_BUS.addListener(BIRTH);
    }
    public static void cleanup(){recording=false;NeoForge.EVENT_BUS.unregister(BIRTH);ArenaRuntimeTests.releasePrimaryAttack();
        if(beforeEffect!=null)beforeEffect.close();beforeEffect=null;pendingEffect=null;}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static void next(int value){stage=value;ticks=0;}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(++totalTicks>1800||++ticks>200){fail("factory stage timeout "+index+":"+stage);return finish();}
        if(!renderFailure.isEmpty()){fail(renderFailure);return finish();}var c=CASES.get(index);var g=owner();
        if(stage==0){PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(c.unit(),"named_missile_miss"));next(1);return null;}
        if(stage==1){
            if(g==null||!g.getUnitId().equals(c.unit())||!g.hasAppliedUnitDefinition()||ticks<20)return null;
            ArenaKeyboardFixture.tapSlot(c.slot());if(g.getWeaponSlot()!=c.slot()||g.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
            var slot=g.getAttackFSM().getWeaponSlot(c.slot());
            if(dev.capsulearena.client.animation.ArenaAnimationManager.getClip(net.minecraft.resources.ResourceLocation.parse(("capsulearena:"+ContentIdentity.root()+"/animations/")+slot.getAnimationId("range_fire")+".ani"))==null){fail("source ANI prewarm");return finish();}
            for(int id=0;id<c.count();id++) {
                String model=SourceFangLaunch.modelPath(slot.getSourceWeaponId(),id);
                String filename=model.replace('\\','/');filename=filename.substring(filename.lastIndexOf('/')+1);
                if(dev.capsulearena.client.model.ArenaModelManager.getModel(net.minecraft.resources.ResourceLocation.parse(("capsulearena:"+ContentIdentity.root()+"/models/")+filename))==null)return null;
                String ani=SourceFangLaunch.modelDefaultAnimationPath(model).replace('\\','/');
                if(!ani.isBlank()&&dev.capsulearena.client.animation.ArenaAnimationManager.getClip(net.minecraft.resources.ResourceLocation.parse(("capsulearena:"+ContentIdentity.root()+"/animations/")+ani.substring(ani.lastIndexOf('/')+1)))==null)return null;
            }
            ownerId=g.getId();ammoBefore=minimumAmmo=g.getSyncedWeaponHudAmmoCurrent(c.slot());recording=true;next(2);return null;
        }
        if(g==null||g.getId()!=ownerId){fail("source actor replacement inside case");return finish();}
        minimumAmmo=Math.min(minimumAmmo,g.getSyncedWeaponHudAmmoCurrent(c.slot()));
        if(stage==2){if(frames.size()<2)return null;ArenaRuntimeTests.pressPrimaryAttack(1);next(3);return null;}
        sawAction|=g.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK;
        if(stage==3){
            if(!sawAction||g.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<50)return null;
            if(BIRTHS.size()!=c.count()||ammoBefore-minimumAmmo!=c.count()){fail("literal source messages/actors/ammo "+c+" births="+BIRTHS.size()+" debit="+(ammoBefore-minimumAmmo));return finish();}
            var future=new CompletableFuture<JsonObject>();serverSample=future;int oid=ownerId;
            mc.getSingleplayerServer().execute(()->{
                try{var sg=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(oid);var row=new JsonObject();
                    row.addProperty("messages",sg.getSourceRangedScriptInvocationCount());row.addProperty("factories",sg.getSourceRangedScriptFactoryCount());future.complete(row);
                }catch(Throwable e){future.completeExceptionally(e);}
            });next(4);return null;
        }
        if(stage==4&&serverSample.isDone()){
            try{
                var actual=serverSample.join();if(actual.get("factories").getAsInt()!=c.count()){fail("server source factory count");return finish();}
                var phase=new JsonObject();phase.add("case",new Gson().toJsonTree(c));phase.addProperty("ammoBefore",ammoBefore);phase.addProperty("minimumAmmo",minimumAmmo);
                phase.add("births",new Gson().toJsonTree(BIRTHS));phase.add("server",actual);phase.add("worldFrames",frames);phase.add("globalEffectFrames",effectFrames);phases.add(phase);
                recording=false;ArenaRuntimeTests.releasePrimaryAttack();BIRTHS.clear();frames=new JsonArray();effectFrames=new JsonArray();pendingDraw=null;sawAction=false;
                if(++index==CASES.size())return finish();next(0);return null;
            }catch(Exception e){fail("server fence "+e);return finish();}
        }
        return null;
    }
    private static boolean active(){return recording&&!done&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public record DiagnosticView(net.minecraft.world.phys.Vec3 position,float yaw,float pitch) {}
    public static DiagnosticView cameraView(float partial) {
        if(!active())return null;var g=owner();if(g==null)return null;
        // Exact source nodes may launch UP or BEHIND the creator. An ordinary
        // pilot view cannot guarantee a model/pixel observation of every birth.
        // This deterministic diagnostic observer never rotates player/unit aim, changes
        // a node, inserts a target or pretends to test native pilot-camera parity.
        var low=g.getSourceCombatOrigin();var high=low;
        for(var birth:BIRTHS)if(Minecraft.getInstance().level.getEntity(birth.get("id").getAsInt()) instanceof ArenaProjectileEntity p&&!p.isImpactOnly()) {
            var point=p.getPosition(partial);
            low=new net.minecraft.world.phys.Vec3(Math.min(low.x,point.x),Math.min(low.y,point.y),Math.min(low.z,point.z));
            high=new net.minecraft.world.phys.Vec3(Math.max(high.x,point.x),Math.max(high.y,point.y),Math.max(high.z,point.z));
        }
        var center=low.add(high).scale(.5);
        // Fit the actual creator/actor positions into the actual source FOV.
        // Four blocks is a declared observer-fixture geometry margin, NOT a
        // projectile/model scale or a change to the production camera.
        double radius=high.distanceTo(low)*.5+4;
        // SourceOrbitCamera / ArenaCameraController expose RADIANS, not degrees.
        double distance=dev.capsulearena.client.camera.DiagnosticCameraFit.sphereDistance(radius,
                dev.capsulearena.client.camera.ArenaCameraController.fov(partial),2.5);
        var position=center.add(new net.minecraft.world.phys.Vec3(1,.65,-1).normalize().scale(distance));
        var direction=center.subtract(position).normalize();
        return new DiagnosticView(position,(float)Math.toDegrees(Math.atan2(-direction.x,direction.z)),
                (float)-Math.toDegrees(Math.atan2(direction.y,Math.hypot(direction.x,direction.z))));
    }
    public static void beforeWorldFrame(){if(active()){pendingDraw=null;sampledEffectThisFrame=false;CULLING.clear();}}
    public static void observeCulling(ArenaProjectileEntity actor,boolean visible) {
        if(active()&&!actor.isImpactOnly()&&actor.getOwner()!=null&&actor.getOwner().getId()==ownerId)CULLING.put(actor.getId(),visible);
    }
    public static void observeDraw(UnitEntity g){
        if(!active()||g.getId()!=ownerId)return;var row=new JsonObject();row.addProperty("caseIndex",index);row.addProperty("state",g.getSyncedAttackFsmState().name());
        row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));row.addProperty("frame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));pendingDraw=row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active())return;if(pendingDraw==null){renderFailure="world pass omitted source model";return;}
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var png=image.asByteArray();if(frames.size()>400)throw new IllegalStateException("bounded compressed factory capture");
            var name=String.format(Locale.ROOT,"case-%02d-frame-%04d.png",index,frames.size());writePng(name,png);
            var row=pendingDraw;pendingDraw=null;row.addProperty("pngEntry",name);row.addProperty("pngSha256",sha(png));row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.add("view",new Gson().toJsonTree(view.get(new float[16])));row.add("projection",new Gson().toJsonTree(projection.get(new float[16])));
            row.addProperty("diagnosticObserver",true);row.add("cameraPosition",new Gson().toJsonTree(camera.getPosition()));
            var states=new JsonArray();var draws=new JsonArray();for(var birth:BIRTHS){int id=birth.get("id").getAsInt();
                var state=new JsonObject();state.addProperty("uuid",birth.get("uuid").getAsString());
                var actor=Minecraft.getInstance().level.getEntity(id);
                state.addProperty("clientPresent",actor!=null);state.add("culling",new Gson().toJsonTree(CULLING.get(id)));
                if(actor instanceof ArenaProjectileEntity p){state.add("position",new Gson().toJsonTree(p.position()));state.addProperty("renderCalls",p.getClientRenderedFrames());}
                states.add(state);
                var actual=ArenaProjectileRenderer.lastModelScaleDraw(id);if(actual==null)continue;
                var d=new JsonObject();d.addProperty("uuid",birth.get("uuid").getAsString());d.addProperty("rawScale",actual.rawModelScale());d.addProperty("emittedEdgeScale",actual.emittedEdgeScale());
                d.addProperty("action",ArenaProjectileRenderer.sourceActorDrawnAction(id));d.addProperty("sourceFrame",ArenaProjectileRenderer.sourceActorDrawnFrame(id));
                d.add("globalEffects",new Gson().toJsonTree(ArenaProjectileRenderer.sourceGlobalEffects(id)));draws.add(d);}
            row.add("actualModelDraws",draws);row.add("actorStates",states);frames.add(row);
        }catch(Exception e){renderFailure="framebuffer "+e;}
    }
    private static void writePng(String name,byte[] png)throws Exception {
        bytes+=png.length;if(bytes>256L*1024*1024)throw new IllegalStateException("bounded compressed factory capture");
        if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip"),StandardOpenOption.CREATE_NEW));archive.setLevel(0);}
        archive.putNextEntry(new ZipEntry(name));archive.write(png);archive.closeEntry();
    }
    /** Bracket one REAL production-emitter submission; do not render a second
     * time, insert particles, hide the owner or alter its camera/depth state. */
    public static void beforeParticleBatch(dev.capsulearena.vfx.ArenaEffect effect,int emitter) {
        if(!active()||sampledEffectThisFrame||beforeEffect!=null||effectFrames.size()>=24)return;
        var mc=Minecraft.getInstance();
        if(!(mc.level.getEntity(effect.entityId) instanceof ArenaProjectileEntity actor)||actor.getOwner()==null
                ||actor.getOwner().getId()!=ownerId)return;
        var reference=ArenaProjectileRenderer.sourceGlobalEffects(actor.getId()).stream().filter(r->r.effectId()==effect.effectId).findFirst().orElse(null);
        if(reference==null||!reference.bound())return;
        try {
            sampledEffectThisFrame=true;beforeEffect=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());
            pendingEffect=new JsonObject();pendingEffect.addProperty("actorUuid",actor.getUUID().toString());
            pendingEffect.addProperty("model",actor.getProjectileModelPath());pendingEffect.addProperty("effectId",effect.effectId);
            pendingEffect.addProperty("path",reference.path());pendingEffect.addProperty("node",reference.node());pendingEffect.addProperty("resource",reference.resource());
            pendingEffect.addProperty("emitter",emitter);pendingEffect.addProperty("boneAttached",effect.isBoneAttached());
            pendingEffect.addProperty("tick",mc.level.getGameTime());pendingEffect.addProperty("sourceOpacity",effect.getSourceOpacity());
        }catch(Exception e){renderFailure="Fang Global pre-draw "+e;}
    }
    public static void afterParticleBatch() {
        if(beforeEffect==null)return;
        var before=beforeEffect;beforeEffect=null;var row=pendingEffect;pendingEffect=null;
        try(before;var after=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            if(before.getWidth()!=after.getWidth()||before.getHeight()!=after.getHeight())throw new IllegalStateException("resized inside actual emitter");
            int changed=0;for(int y=0;y<after.getHeight();y++)for(int x=0;x<after.getWidth();x++)if(before.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y))changed++;
            row.addProperty("changedPixels",changed);row.addProperty("width",after.getWidth());row.addProperty("height",after.getHeight());
            for(String phase:List.of("before","after")) {
                var png=(phase.equals("before")?before:after).asByteArray();var name=String.format(Locale.ROOT,"case-%02d-global-%03d-%s.png",index,effectFrames.size(),phase);
                writePng(name,png);row.addProperty(phase+"PngEntry",name);row.addProperty(phase+"PngSha256",sha(png));
            }
            effectFrames.add(row);
        }catch(Exception e){renderFailure="Fang Global actual-emitter framebuffer "+e;}
    }
    public static boolean needsQuadObservation() {
        return pendingEffect != null && !pendingEffect.has("firstActualQuad");
    }

    public static void observeParticleQuad(dev.capsulearena.vfx.ArenaEffect effect,dev.capsulearena.vfx.ArenaLiveParticle particle,
            dev.capsulearena.vfx.SourceSpriteRenderAdapter.Vertex[] quad) {
        if(pendingEffect==null||pendingEffect.get("effectId").getAsInt()!=effect.effectId||pendingEffect.has("firstActualQuad"))return;
        var vertices=new JsonArray();for(var vertex:quad) {
            var row=new JsonObject();row.add("position",new Gson().toJsonTree(vertex.position()));
            row.addProperty("argb",Integer.toUnsignedString(vertex.argb()));vertices.add(row);
        }
        pendingEffect.add("firstActualQuad",vertices);pendingEffect.addProperty("particleAge",particle.age);
        pendingEffect.addProperty("particleLifetime",particle.lifetime);pendingEffect.addProperty("particleAlpha",particle.colorA);
    }
    private static String sha(byte[] b)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(b));}
    private static void fail(String reason){failures++;CapsuleArena.LOGGER.error("[Arena CreateFang client] {}",reason);}
    private static void artifact(Path path,String kind)throws Exception{
        var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();var row=new JsonObject();
        row.addProperty("path",root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\','/'));row.addProperty("kind",kind);row.addProperty("sha256",sha(Files.readAllBytes(path)));ARTIFACTS.add(row);
    }
    private static Integer finish(){
        done=true;cleanup();
        try{Files.createDirectories(output);if(archive!=null){archive.close();archive=null;artifact(output.resolve("frames.zip"),"actual-createfang-factory-window");}
            var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("passed",failures==0&&index==CASES.size());
            row.addProperty("renderFailure",renderFailure);row.add("phases",phases);row.add("failureBirths",new Gson().toJsonTree(BIRTHS));row.add("failureFrames",frames);
            Files.writeString(output.resolve("receipt.json"),new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n",StandardOpenOption.CREATE_NEW);artifact(output.resolve("receipt.json"),"actual-createfang-factory-trace");
        }catch(Exception e){fail("seal "+e);}if(failures==0)CapsuleArena.LOGGER.info("[Arena CreateFang client] PASS ten source bindings phases={} bytes={}",phases.size(),bytes);return failures;
    }
}
