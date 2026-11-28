package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModItems;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.CreativeHangarService;
import dev.capsulearena.battle.WorldMechService;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.HangarSelectPayload;

/** Controlled inventory/game-mode setup, actual public C2S service selection,
 * replicated mounted form, physical R KeyMapping, actual renderer/framebuffers.
 * Not source unlock rules, all-unit client pixels or natural combat acceptance. */
public final class ArenaFormServiceClientTest {
    public static final String WORLD="runtime_input_world_alternate_form";
    public static final String CREATIVE="runtime_input_creative_form_route";
    private record Pending(Path path,NativeImage image,JsonObject row){}
    private static final List<Pending> IMAGES=new ArrayList<>();
    private static final List<JsonObject> FRAMES=new ArrayList<>(),SAMPLES=new ArrayList<>(),INPUTS=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Set<Integer> BIRTH_DRAWS=new HashSet<>(),SETTLED_DRAWS=new HashSet<>();
    private static String lastDrawToken="";
    private static String scenario,selected,target,origin,phase,failure;
    private static boolean world,active,done,cleaning,ownershipRestored;
    private static int ticks,stage,ownerId=-1,birthTicks,settledTicks,cleanupTicks;
    private static long lastBirth=-1,lastSettled=-1,worldFrame;
    private static long retainedBytes;
    private static float birthHp;
    private static UUID request,playerId;
    private static Path output;
    private static CameraType oldCamera;
    private static GameType oldMode;
    private static List<ItemStack> oldInventory;
    private static int oldSelected;
    private static Vec3 oldPosition;
    private static CompletableFuture<Void> operation;
    private ArenaFormServiceClientTest(){}
    public static boolean handles(String s){return WORLD.equals(s)||CREATIVE.equals(s);}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static boolean cleanupIncomplete(){return done&&cleaning&&!ownershipRestored;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    public static void resetForBatch(){
        cleanup();FRAMES.clear();SAMPLES.clear();INPUTS.clear();ARTIFACTS.clear();BIRTH_DRAWS.clear();SETTLED_DRAWS.clear();lastDrawToken="";
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");world=WORLD.equals(scenario);
        selected=world?"10043":"10082";target=world?"10021":"10083";origin=world?"10021":"10082";
        phase="setup";failure="";ticks=stage=birthTicks=settledTicks=0;ownerId=-1;lastBirth=lastSettled=-1;worldFrame=0;
        active=done=cleaning=ownershipRestored=false;cleanupTicks=0;retainedBytes=0;birthHp=0;request=null;playerId=null;oldMode=null;oldInventory=null;oldPosition=null;operation=null;oldCamera=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/form-service-")+(world?"world-":"creative-")+UUID.randomUUID());
    }
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g?g:null;}
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        var mc=Minecraft.getInstance();
        if(cleaning){
            if(operation!=null&&operation.isDone()){
                try {operation.join();if(mc.player!=null&&mc.player.getVehicle()==null){ownershipRestored=true;return finish();}}
                catch(Throwable e){failure=failure.isEmpty()?e.toString():failure+"; cleanup="+e;return finish();}
            }
            if(++cleanupTicks>80){failure=failure.isEmpty()?"bounded owned cleanup timeout":failure+"; bounded owned cleanup timeout";return finish();}
            return null;
        }
        try{
            require(++ticks<400,"form service timeout phase="+phase);require(mc.player!=null&&mc.level!=null&&mc.getSingleplayerServer()!=null,"loaded client/world required");
            if(stage==0){
                require(mc.player.getVehicle()==null,"pre-existing vehicle is not owned by this case");
                Files.createDirectories(output);oldCamera=mc.options.getCameraType();mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                playerId=mc.player.getUUID();operation=new CompletableFuture<>();
                mc.getSingleplayerServer().execute(()->{try{
                    var p=mc.getSingleplayerServer().getPlayerList().getPlayer(playerId);require(p!=null,"fixture player unavailable");
                    oldMode=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldSelected=p.getInventory().selected;
                    oldInventory=new ArrayList<>();for(int i=0;i<p.getInventory().getContainerSize();i++)oldInventory.add(p.getInventory().getItem(i).copy());
                    p.setGameMode(world?GameType.SURVIVAL:GameType.CREATIVE);
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,world?new ItemStack(ModItems.MECH_ASSEMBLY_KIT.get()):ItemStack.EMPTY);
                    p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,ItemStack.EMPTY);
                    double x=p.getX()+32,z=p.getZ()+32;int y=p.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,(int)Math.floor(x),(int)Math.floor(z));
                    p.connection.teleport(x,y+1,z,0,0);operation.complete(null);
                }catch(Throwable e){operation.completeExceptionally(e);}});
                stage=1;return null;
            }
            if(stage==1){
                if(!operation.isDone())return null;operation.join();
                if(mc.gameMode.getPlayerMode()!=(world?GameType.SURVIVAL:GameType.CREATIVE))return null;
                if(world&&!WorldMechService.holdsKit(mc.player))return null;
                if(!world&&WorldMechService.holdsKit(mc.player))return null;
                request=UUID.randomUUID();PacketDistributor.sendToServer(new HangarSelectPayload(request,Integer.parseInt(selected)));
                recordInput("public-HangarSelectPayload",null);phase="admission";stage=2;return null;
            }
            var g=owner();if(g==null)return null;
            if(ownerId<0&&(!g.hasAppliedUnitDefinition()||!dev.capsulearena.client.audio.SourceUnitAudio.ready(g)))return null;
            if(ownerId<0){require(g.getUnitId().equals(selected),"public service returned another body");ownerId=g.getId();active=true;phase="birth";
                int owned=ownerId;mc.getSingleplayerServer().execute(()->{var e=mc.getSingleplayerServer().overworld().getEntity(owned);if(e!=null)e.addTag("arena_bare_metal_fixture");});}
            require(g.getId()==ownerId,"service replaced actor during R");
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("tick",g.tickCount);row.addProperty("unit",g.getUnitId());
            row.addProperty("bank",g.isSourceAlternateCombatMode());row.addProperty("serverBank",g.isSourceServerAlternateForm());row.addProperty("origin",g.getModelOriginFormId());
            row.addProperty("action",g.getTransformAnimationAction());row.addProperty("slot",g.getWeaponSlot());row.addProperty("hp",g.getHealth());
            row.addProperty("attack",g.getSyncedAttackFsmState().name());row.addProperty("ready",g.isSourceTransformInputReady());SAMPLES.add(row);
            require(SAMPLES.size()<400,"bounded client samples overflow");
            if(stage==2){
                require(g.getUnitId().equals(selected)&&g.isSourceAlternateCombatMode()==world&&g.isSourceServerAlternateForm()==world,"public deployment selected wrong live/server bank");
                require(g.getModelOriginFormId().equals(origin),"public deployment lost paired constructor lineage");
                if(!selected.equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId()))
                        ||!UnitRegistry.getUnit(selected).getModelLocation().equals(UnitMeshRenderer.lastRenderedModel(g.getId())))return null;
                if(lastBirth!=g.tickCount){birthTicks++;lastBirth=g.tickCount;}
                if(BIRTH_DRAWS.size()<3||!g.isSourceTransformInputReady())return null;
                birthHp=g.getHealth();require(ClientSetup.TRANSFORM_KEY.getKey().getValue()==82,"registered physical R mapping changed");
                KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey());recordInput("physical-R-KeyMapping",g);phase="R-issued";stage=3;return null;
            }
            if(stage==3){
                require(g.getUnitId().equals(selected)||g.getUnitId().equals(target),"R moved to unrelated unit");
                if(!g.getTransformAnimationAction().isBlank())phase="transform";
                if(!g.getUnitId().equals(target)||!g.getTransformAnimationAction().isBlank())return null;
                if(!target.equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId()))
                        ||!UnitRegistry.getUnit(target).getModelLocation().equals(UnitMeshRenderer.lastRenderedModel(g.getId())))return null;
                require(g.isSourceAlternateCombatMode()!=world&&g.getModelOriginFormId().equals(origin),"settled body bank/origin wrong");
                require(g.getHealth()==birthHp,"R or this quiet service fixture changed HP");
                int slot=dev.capsulearena.combat.SourceWeaponBank.definition(target).defaultSlot();
                require(g.getWeaponSlot()==slot,"R did not select target weapon bank default");
                // Synced HUD ids are checked by the independent auditor against
                // the exact target data; no local weapon construction is used.
                row.addProperty("settledWeapon",g.getSyncedWeaponHudSourceWeaponId(slot));
                phase="settled";if(lastSettled!=g.tickCount){settledTicks++;lastSettled=g.tickCount;}
                if(SETTLED_DRAWS.size()>=3){beginCleanup();return null;}
            }
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();CapsuleArena.LOGGER.error("form service actual client",e);beginCleanup();}
        return null;
    }
    private static void recordInput(String kind,UnitEntity g){var r=new JsonObject();r.addProperty("kind",kind);r.addProperty("unit",selected);r.addProperty("request",request.toString());r.addProperty("entityTick",g==null?-1:g.tickCount);INPUTS.add(r);}
    public static void afterWorldFrame(){
        if(!active||cleaning||done)return;var g=owner();if(g==null||g.getId()!=ownerId){if(failure.isEmpty())failure="owned rider disappeared during world frame";return;}
        try{
            require(IMAGES.size()<160,"bounded full form-service frame window overflow");
            var row=new JsonObject();row.addProperty("index",FRAMES.size());row.addProperty("worldFrame",++worldFrame);row.addProperty("phase",phase);row.addProperty("entityTick",g.tickCount);
            row.addProperty("unit",g.getUnitId());row.addProperty("bank",g.isSourceAlternateCombatMode());row.addProperty("origin",g.getModelOriginFormId());
            row.addProperty("body",UnitMeshRenderer.lastResolvedBodyUnit(g.getId()));row.addProperty("model",String.valueOf(UnitMeshRenderer.lastRenderedModel(g.getId())));
            row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(g.getId())));
            float frame=UnitMeshRenderer.lastRenderedAnimationFrame(g.getId());
            var draw=UnitMeshRenderer.lastActionDraw(g);
            String token=UnitMeshRenderer.lastResolvedBodyUnit(g.getId())+"/"+UnitMeshRenderer.lastRenderedModel(g.getId())+"/"+(draw==null?"missing":draw.sourceAction()+"/"+draw.draws());
            boolean realDraw=draw!=null&&!token.equals(lastDrawToken)&&Float.isFinite(frame)&&UnitMeshRenderer.lastRenderedModel(g.getId())!=null;
            lastDrawToken=token;row.addProperty("renderReady",realDraw);
            row.addProperty("frame",Float.isFinite(frame)?frame:-1);
            row.addProperty("action",g.getTransformAnimationAction());row.addProperty("draws",draw==null?0:draw.draws());
            if(realDraw&&phase.equals("birth")&&selected.equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId())))BIRTH_DRAWS.add(g.tickCount);
            if(realDraw&&phase.equals("settled")&&target.equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId()))&&g.getTransformAnimationAction().isBlank())SETTLED_DRAWS.add(g.tickCount);
            var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            long bytes=Math.multiplyExact(Math.multiplyExact((long)image.getWidth(),image.getHeight()),4L);
            if(retainedBytes+bytes*4>=640L*1024*1024){image.close();throw new IllegalStateException("bounded form-service framebuffer memory exhausted without dropping frames");}
            retainedBytes+=bytes;
            var file=output.resolve(String.format("%04d.png",FRAMES.size()));FRAMES.add(row);IMAGES.add(new Pending(file,image,row));
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();}
    }
    private static void beginCleanup(){
        if(cleaning)return;cleaning=true;active=false;
        var mc=Minecraft.getInstance();if(oldCamera!=null)mc.options.setCameraType(oldCamera);
        operation=new CompletableFuture<>();var server=mc.getSingleplayerServer();
        if(server==null){operation.completeExceptionally(new IllegalStateException("cleanup lost server"));return;}
        server.execute(()->{try{
            var p=server.getPlayerList().getPlayer(playerId);require(p!=null,"cleanup lost fixture player");
            var entity=p.serverLevel().getEntity(ownerId);if(entity!=null){require(entity==p.getVehicle()||p.getVehicle()==null,"cleanup refusing foreign rider");p.stopRiding();
                if(!world&&entity instanceof UnitEntity suit&&CreativeHangarService.owns(p,suit))CreativeHangarService.release(p.getUUID());else entity.discard();}
            WorldMechService.forget(p.getUUID());
            if(oldInventory!=null){for(int i=0;i<oldInventory.size();i++)p.getInventory().setItem(i,oldInventory.get(i).copy());p.getInventory().selected=oldSelected;}
            if(oldMode!=null)p.setGameMode(oldMode);if(oldPosition!=null)p.connection.teleport(oldPosition.x,oldPosition.y,oldPosition.z,0,0);
            operation.complete(null);
        }catch(Throwable e){operation.completeExceptionally(e);}});
    }
    private static Integer finish(){
        if(done)return failure.isEmpty()?0:1;done=true;
        try{
            for(var pending:IMAGES){try(var image=pending.image()){image.writeToFile(pending.path());}pending.row().addProperty("path",relative(pending.path()));pending.row().addProperty("sha256",sha(pending.path()));}
            IMAGES.clear();retainedBytes=0;var raw=new JsonObject();raw.addProperty("schemaVersion",1);raw.addProperty("scenario",scenario);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            raw.addProperty("passed",failure.isEmpty());raw.addProperty("failure",failure);raw.addProperty("selected",selected);raw.addProperty("target",target);raw.addProperty("origin",origin);raw.addProperty("initialBank",world);
            raw.addProperty("ownershipRestored",ownershipRestored);var gson=new GsonBuilder().setPrettyPrinting().create();raw.add("inputs",gson.toJsonTree(INPUTS));raw.add("samples",gson.toJsonTree(SAMPLES));raw.add("frames",gson.toJsonTree(FRAMES));
            raw.addProperty("scope","controlled inventory/game mode; actual public service C2S/mount/S2C, physical R and actual frames; not all-unit gameplay/native pixels");
            var receipt=output.resolve("receipt.json");Files.writeString(receipt,gson.toJson(raw)+"\n");artifact(receipt,"form-service-trace");for(var row:FRAMES)artifact(root().resolve(row.get("path").getAsString()),"form-service-world-framebuffer");
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();CapsuleArena.LOGGER.error("form-service evidence",e);}
        CapsuleArena.LOGGER.info("[Arena form service] scenario={} passed={} frames={} failure={}",scenario,failure.isEmpty(),FRAMES.size(),failure);return failure.isEmpty()?0:1;
    }
    public static void cleanup(){for(var p:IMAGES)p.image().close();IMAGES.clear();retainedBytes=0;active=false;}
    private static String relative(Path p){return root().relativize(p.toAbsolutePath().normalize()).toString().replace('\\','/');}
    private static String sha(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
    private static void artifact(Path p,String kind)throws Exception{var a=new JsonObject();a.addProperty("path",relative(p));a.addProperty("sha256",sha(p));a.addProperty("kind",kind);ARTIFACTS.add(a);}
}
