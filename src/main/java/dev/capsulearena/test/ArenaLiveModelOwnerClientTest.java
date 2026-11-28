package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerEntity;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry;
import dev.capsulearena.entity.UnitEntity;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Controlled vanilla ServerEntity re-pairing, real renderer replacement and
 * ordinary world draws. No direct Global/pose/effect initialization helper.
 * Not original CModel chronology, distance-driven tracking or pixel parity. */
public final class ArenaLiveModelOwnerClientTest {
    public static final String RETRACK="runtime_render_model_owner_retrack";
    public static final String REBUILD="runtime_render_model_owner_renderer_rebuild";
    private record Actor(int id,UUID uuid){}
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static int stage,ticks,failures;
    private static boolean done;
    private static String scenario;
    private static Actor actor;
    private static UnitEntity beforeEntity;
    private static Object beforeAnchor;
    private static long beforeRenderer;
    private static long beforeOwnerGeneration;
    private static Set<Integer> beforeEffects=Set.of();
    private static CompletableFuture<?> pending;
    private static ServerEntity pairing;
    private static List<net.minecraft.network.protocol.Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>> pairingPackets;
    private static UnitEntity pendingEntity;
    private static boolean preReadyStaleLeaveProtected;
    private static boolean preReadyStaleDrawSkipped;
    private static Path output;
    private ArenaLiveModelOwnerClientTest(){}
    public static boolean handles(String name){return RETRACK.equals(name)||REBUILD.equals(name);}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(String name){
        scenario=name;stage=ticks=failures=0;done=false;actor=null;beforeEntity=null;beforeAnchor=null;
        beforeRenderer=beforeOwnerGeneration=0;beforeEffects=Set.of();pending=null;pairing=null;pairingPackets=List.of();pendingEntity=null;preReadyStaleLeaveProtected=false;preReadyStaleDrawSkipped=false;FRAMES.clear();ARTIFACTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/model-owner-")+UUID.randomUUID());
    }
    private static UnitEntity current(){var mc=Minecraft.getInstance();return actor!=null&&mc.level!=null
            &&mc.level.getEntity(actor.id()) instanceof UnitEntity g&&g.getUUID().equals(actor.uuid())?g:null;}
    private static Set<Integer> globalEffects(UnitEntity g){var result=new TreeSet<Integer>();
        for(var effect:MechVfx.obsEffectSnapshot(g.getId()))if(effect.globalScope()&&effect.live())result.add(effect.id());return Set.copyOf(result);}
    private static int phaseFrames(String phase){return (int)FRAMES.stream().filter(f->f.get("phase").getAsString().equals(phase)).count();}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        try{
            if(++ticks>240)throw new IllegalStateException("live model owner timeout stage="+stage);
            if(pending!=null){if(!pending.isDone())return null;var value=pending.join();if(value instanceof Actor a)actor=a;pending=null;}
            if(stage==0){
                var pilot=mc.player.getUUID();var p=mc.player.position();var look=mc.player.getLookAngle();
                double x=p.x+look.x*6,z=p.z+look.z*6,y=p.y;
                var future=new CompletableFuture<Actor>();pending=future;
                mc.getSingleplayerServer().execute(()->{try{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);
                    var unit=ModEntities.UNIT_ENTITY.get().create(player.serverLevel());require(unit!=null&&unit.initializeDeployedForm("12024"),"literal 12024 fixture unavailable");
                    unit.addTag(ArenaTestFixtures.TAG);unit.setNoAi(true);unit.setNoGravity(true);unit.moveTo(x,y,z,180,0);
                    require(player.serverLevel().addFreshEntity(unit),"actual server fixture not admitted");future.complete(new Actor(unit.getId(),unit.getUUID()));
                }catch(Throwable error){future.completeExceptionally(error);}});next(1);return null;
            }
            var unit=current();
            if(stage==1){
                if(unit==null||!SourceUnitAudio.ready(unit)||phaseFrames("before")<3)return null;
                var probe=UnitMeshRenderer.modelFloorAnchorProbe(unit);require(probe!=null,"actual renderer floor reference absent");
                beforeEntity=unit;beforeAnchor=probe.reference();beforeRenderer=probe.rendererInstanceId();beforeEffects=globalEffects(unit);
                var ownership=SourceLiveUnitModelRegistry.inspect(unit);require(ownership!=null,"actual model owner absent");beforeOwnerGeneration=ownership.ownerGeneration();
                require(!beforeEffects.isEmpty(),"fixture did not naturally attach its literal Global effect");
                if(REBUILD.equals(scenario)){
                    // Recreate only native renderer instances. Asset caches and
                    // the live ClientLevel/entity are deliberately unchanged.
                    mc.getEntityRenderDispatcher().onResourceManagerReload(mc.getResourceManager());next(4);return null;
                }
                var pilot=mc.player.getUUID();var future=new CompletableFuture<Void>();pending=future;
                mc.getSingleplayerServer().execute(()->{try{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);
                    var serverUnit=player.serverLevel().getEntity(actor.uuid());require(serverUnit!=null,"server actor disappeared");
                    pairing=new ServerEntity(player.serverLevel(),serverUnit,3,true,packet->{});
                    pairing.removePairing(player);future.complete(null);
                }catch(Throwable error){future.completeExceptionally(error);}});next(2);return null;
            }
            if(stage==2){
                if(unit!=null)return null;
                require(MechVfx.loadedEffectSnapshot(actor.id()).isEmpty(),"leave retained old model resources");
                var pilot=mc.player.getUUID();var future=new CompletableFuture<Void>();pending=future;
                mc.getSingleplayerServer().execute(()->{try{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);
                    pairingPackets=new ArrayList<>();pairing.sendPairingData(player,new net.neoforged.neoforge.network.bundle.PacketAndPayloadAcceptor<>(pairingPackets::add));
                    require(!pairingPackets.isEmpty()&&pairingPackets.getFirst() instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket,"native pairing packet order differs");
                    // Deliberately split native pairing at its metadata fence.
                    // Do not send another AddEntity during the later ready phase.
                    player.connection.send(pairingPackets.getFirst());future.complete(null);
                }catch(Throwable error){future.completeExceptionally(error);}});
                next(3);return null;
            }
            if(stage==3){
                if(unit==null)return null;
                require(unit!=beforeEntity&&!SourceUnitAudio.ready(unit),"controlled pairing failed to expose the pre-ready replacement window");
                require(SourceUnitAudio.pendingFor(unit),"actual Join did not retain the unready actor in unit audio");
                require(SourceLiveUnitModelRegistry.inspect(unit)==null,"join eagerly allocated a model before metadata readiness");
                pendingEntity=unit;
                // Replay a delayed draw of the retired object after the actual replacement packet.
                var renderer=mc.getEntityRenderDispatcher().getRenderer(beforeEntity);
                renderer.render(beforeEntity,0,0,new com.mojang.blaze3d.vertex.PoseStack(),
                        mc.renderBuffers().bufferSource(),0);
                require(SourceLiveUnitModelRegistry.inspect(unit)==null,"stale draw allocated the replacement's model");
                require(SourceUnitAudio.pendingFor(unit),"stale draw cleared the replacement's pending audio");
                preReadyStaleDrawSkipped=true;
                dev.capsulearena.client.ClientSetup.onEntityLeaveLevel(new net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent(beforeEntity,mc.level));
                require(SourceUnitAudio.pendingFor(unit),"pre-ready stale leave erased replacement pending unit audio");
                require(SourceLiveUnitModelRegistry.inspect(unit)==null,"stale leave synthesized a replacement model state");
                preReadyStaleLeaveProtected=true;
                var pilot=mc.player.getUUID();var future=new CompletableFuture<Void>();pending=future;
                mc.getSingleplayerServer().execute(()->{try{
                    var player=mc.getSingleplayerServer().getPlayerList().getPlayer(pilot);
                    player.connection.send(new net.minecraft.network.protocol.game.ClientboundBundlePacket(List.copyOf(pairingPackets.subList(1,pairingPackets.size()))));
                    var serverUnit=player.serverLevel().getEntity(actor.uuid());require(serverUnit!=null,"pairing completion lost server actor");
                    serverUnit.startSeenByPlayer(player);net.neoforged.neoforge.event.EventHooks.onStartEntityTracking(serverUnit,player);
                    future.complete(null);
                }catch(Throwable error){future.completeExceptionally(error);}});
                next(4);return null;
            }
            if(stage==4){
                if(unit==null||!SourceUnitAudio.ready(unit)||phaseFrames("after")<3)return null;
                var effects=globalEffects(unit);var probe=UnitMeshRenderer.modelFloorAnchorProbe(unit);
                require(probe!=null,"replacement did not reach the actual renderer");
                if(RETRACK.equals(scenario)){
                    require(preReadyStaleLeaveProtected&&unit==pendingEntity,"the same pre-ready replacement did not reach ordinary preparation");
                    require(unit!=beforeEntity,"native re-pairing did not create a new client entity object");
                    require(effects.size()==beforeEffects.size(),"retracked model skipped Global initialization after old resources were released");
                    require(Collections.disjoint(beforeEffects,effects),"retracked model reused resources from the retired entity lifetime");
                    require(SourceLiveUnitModelRegistry.inspect(unit).ownerGeneration()!=beforeOwnerGeneration,"retracked entity reused the old actual live owner");
                    // Explicit delayed-callback boundary, not a claim that
                    // vanilla naturally delivers the old leave out of order.
                    dev.capsulearena.client.ClientSetup.onEntityLeaveLevel(new net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent(beforeEntity,mc.level));
                    require(globalEffects(unit).equals(effects),"stale old-object leave erased replacement resources");
                    var audio=SourceUnitAudio.snapshot(actor.uuid());require(audio!=null&&!audio.removed(),"stale old-object leave retired replacement unit audio");
                }else{
                    require(unit==beforeEntity&&probe.rendererInstanceId()!=beforeRenderer,"native renderer recreation fixture failed");
                    require(probe.reference()==beforeAnchor,"renderer replacement discarded the actual live model floor/pose owner");
                    require(effects.equals(beforeEffects),"renderer replacement rebuilt still-live Global resources");
                    require(SourceLiveUnitModelRegistry.inspect(unit).ownerGeneration()==beforeOwnerGeneration,"renderer replacement created a second actual live owner");
                }
                return finish(true,"");
            }
            return null;
        }catch(Throwable error){return finish(false,error.toString());}
    }
    public static void afterWorldFrame(){
        if(done||!(stage==1||stage==4)||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var unit=current();if(unit==null||!SourceUnitAudio.ready(unit))return;
        var draw=UnitMeshRenderer.lastActionDraw(unit);if(draw==null||draw.renderTick()!=unit.level().getGameTime())return;
        String phase=stage==1?"before":"after";if(phaseFrames(phase)>=3)return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            Files.createDirectories(output);var file=output.resolve(String.format(Locale.ROOT,"%02d-%s.png",FRAMES.size(),phase));image.writeToFile(file);
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("tick",unit.level().getGameTime());
            row.add("actualModelDraw",GSON.toJsonTree(draw));row.add("globalEffects",GSON.toJsonTree(globalEffects(unit)));
            row.add("modelBanks",GSON.toJsonTree(UnitMeshRenderer.modelAppearanceSnapshot(unit,-1)));
            row.add("actualOwner",GSON.toJsonTree(SourceLiveUnitModelRegistry.inspect(unit)));
            row.addProperty("sameEntityObjectAsBefore",unit==beforeEntity);row.addProperty("frame",root().relativize(file).toString().replace('\\','/'));
            FRAMES.add(row);artifact(file,"live-model-owner-world-frame");
        }catch(Exception error){throw new IllegalStateException("live owner framebuffer capture failed",error);}
    }
    private static void next(int value){stage=value;ticks=0;}
    private static Integer finish(boolean passed,String failure){
        done=true;failures=passed?0:1;
        try{
            Files.createDirectories(output);var trace=new JsonObject();trace.addProperty("scenario",scenario);trace.addProperty("passed",passed);trace.addProperty("failure",failure);
            trace.addProperty("stage",stage);trace.add("actor",GSON.toJsonTree(actor));trace.add("beforeGlobalEffects",GSON.toJsonTree(beforeEffects));trace.add("frames",GSON.toJsonTree(FRAMES));
            trace.addProperty("preReadyStaleLeaveProtected",preReadyStaleLeaveProtected);
            trace.addProperty("preReadyStaleDrawSkipped",preReadyStaleDrawSkipped);
            trace.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            trace.addProperty("scope","controlled vanilla pairing/native renderer replacement and actual model draws; not full chronological CModel, natural distance tracking or original pixels");
            var path=output.resolve("trace.json");Files.writeString(path,GSON.toJson(trace));artifact(path,"live-model-owner-trace");
        }catch(Exception error){throw new IllegalStateException("live model owner evidence persistence failed",error);}
        if(!passed)dev.capsulearena.CapsuleArena.LOGGER.error("Live model owner failed scenario={} stage={} failure={}",scenario,stage,failure);
        beforeEntity=pendingEntity=null;beforeAnchor=null;pairing=null;pairingPackets=List.of();return failures;
    }
    private static void artifact(Path path,String kind)throws Exception{var value=new JsonObject();value.addProperty("kind",kind);value.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        value.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(value);}
    private static void require(boolean value,String error){if(!value)throw new IllegalStateException(error);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
