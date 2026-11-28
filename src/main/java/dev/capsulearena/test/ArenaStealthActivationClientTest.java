package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;

/** Controlled authoritative HP/SP -> real S2C active-skill latch -> actual
 * model draw/framebuffer. No original pixel or natural combat-input claim. */
public final class ArenaStealthActivationClientTest {
    public static final String SCENARIO="runtime_render_stealth_activation";
    private record Phase(String name,int sp,float hp,boolean active){}
    private static final List<Phase> PHASES=List.of(
            new Phase("fresh-high",20000,1,false),new Phase("below-sp",19999,.1f,false),
            new Phase("admitted",20000,.1f,true),new Phase("healed",20000,1,true),
            new Phase("released",19999,1,false),new Phase("rejected-high",20000,1,false),
            new Phase("readmitted",20000,.1f,true),new Phase("final-released",0,.1f,false));
    private record Pending(NativeImage image,Path path,JsonObject row){}
    private static final List<Pending> IMAGES=new ArrayList<>();
    private static final List<JsonObject> FRAMES=new ArrayList<>(),EVENTS=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Set<Integer> SETTLED_TICKS=new HashSet<>();
    private static int ticks,phase=-1,ownerId=-1,cleanupTicks;
    private static long retainedBytes,lastDraw=-1;
    private static boolean observing,cleaning,done,restored;
    private static String failure="";
    private static UUID playerId;
    private static Path output;
    private static Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static CameraType oldCamera;
    private static CompletableFuture<Void> operation;
    private ArenaStealthActivationClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void require(boolean b,String message){if(!b)throw new IllegalStateException(message);}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static boolean cleanupIncomplete(){return done&&!restored;}
    public static void resetForBatch(){
        cleanup();FRAMES.clear();EVENTS.clear();ARTIFACTS.clear();SETTLED_TICKS.clear();
        ticks=cleanupTicks=0;phase=ownerId=-1;lastDraw=-1;retainedBytes=0;
        observing=cleaning=done=restored=false;failure="";playerId=null;oldPosition=null;oldCamera=null;operation=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/stealth-activation-")+UUID.randomUUID());
    }
    private static UnitEntity owner(){var l=Minecraft.getInstance().level;return l!=null&&l.getEntity(ownerId) instanceof UnitEntity g?g:null;}
    private static void submit(java.util.function.Consumer<net.minecraft.server.MinecraftServer> task){
        var server=Minecraft.getInstance().getSingleplayerServer();operation=new CompletableFuture<>();
        if(server==null){operation.completeExceptionally(new IllegalStateException("integrated server missing"));return;}
        server.execute(()->{try{task.accept(server);operation.complete(null);}catch(Throwable e){operation.completeExceptionally(e);}});
    }
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        var mc=Minecraft.getInstance();
        if(cleaning){
            try{
                if(operation.isDone()){
                    operation.join();
                    if(owner()==null&&mc.player!=null){restored=true;return finish();}
                }
                require(++cleanupTicks<100,"owned entity cleanup timeout");
            }catch(Throwable e){if(failure.isEmpty())failure=e.toString();return finish();}
            return null;
        }
        try{
            require(failure.isEmpty(),failure);
            require(++ticks<500,"stealth activation bounded timeout phase="+phase);
            require(mc.player!=null&&mc.level!=null&&mc.getSingleplayerServer()!=null,"loaded client/world required");
            if(phase<0&&operation==null){
                require(mc.player.getVehicle()==null,"pre-existing rider is not owned by this case");
                Files.createDirectories(output);playerId=mc.player.getUUID();oldYaw=mc.player.getYRot();oldPitch=mc.player.getXRot();
                oldCamera=mc.options.getCameraType();mc.options.setCameraType(CameraType.FIRST_PERSON);
                submit(server->{var p=server.getPlayerList().getPlayer(playerId);require(p!=null,"fixture player missing");oldPosition=p.position();
                    double x=p.getX()+24,z=p.getZ()+24;
                    int y=p.serverLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,(int)Math.floor(x),(int)Math.floor(z));
                    var g=ModEntities.UNIT_ENTITY.get().create(p.serverLevel());require(g!=null,"entity factory missing");
                    g.setUnitId("17026");g.setNoAi(true);g.setNoGravity(true);g.setInvulnerable(true);g.setPos(x,y,z+8);g.setOnGround(true);
                    g.setSourceSpForTest(20000);p.serverLevel().addFreshEntity(g);ownerId=g.getId();
                    p.connection.teleport(x,y,z,0,0);
                });return null;
            }
            if(operation!=null){if(!operation.isDone())return null;operation.join();operation=null;if(phase<0){phase=0;recordEvent();}}
            var g=owner();if(g==null)return null;
            Vec3 d=g.position().add(0,g.getBbHeight()*.5,0).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
            mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
            observing=true;
            if(SETTLED_TICKS.size()>=3){
                observing=false;SETTLED_TICKS.clear();
                if(++phase==PHASES.size()){beginCleanup();return null;}
                submit(server->{var entity=server.overworld().getEntity(ownerId);require(entity instanceof UnitEntity,"phase lost owned entity");
                    var actor=(UnitEntity)entity;var next=PHASES.get(phase);
                    actor.setHealth(actor.getMaxHealth()*next.hp());actor.setSourceSpForTest(next.sp());
                    require(actor.isSourceStealthActive()==next.active(),"authoritative selected-skill result disagrees at "+next.name());
                });recordEvent();
            }
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();CapsuleArena.LOGGER.error("stealth activation client",e);beginCleanup();}
        return null;
    }
    private static void recordEvent(){var row=new JsonObject();row.addProperty("phase",PHASES.get(phase).name());row.addProperty("sp",PHASES.get(phase).sp());row.addProperty("healthFraction",PHASES.get(phase).hp());row.addProperty("active",PHASES.get(phase).active());EVENTS.add(row);}
    public static void afterWorldFrame(){
        if(!observing||cleaning||done||operation!=null)return;
        try{
            var g=owner();if(g==null)return;var draw=UnitMeshRenderer.lastActionDraw(g);
            if(draw==null||draw.draws()==lastDraw||UnitMeshRenderer.lastRenderedModel(g.getId())==null)return;
            lastDraw=draw.draws();var expected=PHASES.get(phase);var stealth=g.getSourceStealthState();
            float alpha=UnitMeshRenderer.lastRenderedStealthAlpha(g.getId());
            boolean synced=g.getSourceSp()==expected.sp()&&Math.abs(g.getHealth()/g.getMaxHealth()-expected.hp())<1e-5f
                    &&stealth.active()==expected.active()&&g.getSourceActiveUnitSkillIds().contains(70084)==expected.active();
            float target=expected.active()?.1f:1;
            boolean settled=synced&&Math.abs(alpha-target)<1e-5f&&"17026".equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId()));
            if(settled)SETTLED_TICKS.add(g.tickCount);
            var row=new JsonObject();row.addProperty("index",FRAMES.size());row.addProperty("phase",expected.name());row.addProperty("entityTick",g.tickCount);
            row.addProperty("draws",draw.draws());row.addProperty("body",UnitMeshRenderer.lastResolvedBodyUnit(g.getId()));row.addProperty("model",String.valueOf(UnitMeshRenderer.lastRenderedModel(g.getId())));
            row.addProperty("sp",g.getSourceSp());row.addProperty("healthFraction",g.getHealth()/g.getMaxHealth());row.addProperty("active",stealth.active());row.addProperty("producer",stealth.producer().name());
            row.add("selectedSkills",new Gson().toJsonTree(g.getSourceActiveUnitSkillIds()));row.addProperty("alpha",alpha);row.addProperty("settled",settled);
            require(FRAMES.size()<240,"bounded activation framebuffer window exhausted");
            var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());long bytes=(long)image.getWidth()*image.getHeight()*4;
            if(retainedBytes+bytes>=640L*1024*1024){image.close();throw new IllegalStateException("bounded framebuffer memory exhausted");}
            retainedBytes+=bytes;row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            var file=output.resolve(String.format("%04d.png",FRAMES.size()));FRAMES.add(row);IMAGES.add(new Pending(image,file,row));
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();}
    }
    private static void beginCleanup(){
        if(cleaning)return;cleaning=true;observing=false;var mc=Minecraft.getInstance();
        if(oldCamera!=null)mc.options.setCameraType(oldCamera);if(mc.player!=null){mc.player.setYRot(oldYaw);mc.player.setXRot(oldPitch);}
        submit(server->{var entity=server.overworld().getEntity(ownerId);if(entity!=null)entity.discard();
            if(playerId!=null&&oldPosition!=null){var p=server.getPlayerList().getPlayer(playerId);require(p!=null,"cleanup player missing");p.connection.teleport(oldPosition.x,oldPosition.y,oldPosition.z,oldYaw,oldPitch);}
        });
    }
    private static Integer finish(){
        done=true;
        try{
            for(var p:IMAGES){try(var image=p.image()){image.writeToFile(p.path());}p.row().addProperty("path",relative(p.path()));p.row().addProperty("sha256",sha(p.path()));artifact(p.path(),"stealth-activation-world-framebuffer");}
            IMAGES.clear();retainedBytes=0;var raw=new JsonObject();var gson=new GsonBuilder().setPrettyPrinting().create();
            raw.addProperty("scenario",SCENARIO);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));raw.addProperty("passed",failure.isEmpty());raw.addProperty("failure",failure);raw.addProperty("ownershipRestored",restored);
            raw.add("events",gson.toJsonTree(EVENTS));raw.add("frames",gson.toJsonTree(FRAMES));raw.addProperty("scope","controlled HP/SP; actual S2C selected skills/model draws/framebuffers; no original pixels/natural battle claim");
            var receipt=output.resolve("receipt.json");Files.writeString(receipt,gson.toJson(raw)+"\n");artifact(receipt,"stealth-activation-trace");
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();CapsuleArena.LOGGER.error("stealth activation evidence",e);}
        CapsuleArena.LOGGER.info("[Arena stealth activation client] passed={} frames={} failure={}",failure.isEmpty(),FRAMES.size(),failure);return failure.isEmpty()?0:1;
    }
    public static void cleanup(){for(var p:IMAGES)p.image().close();IMAGES.clear();retainedBytes=0;observing=false;}
    private static String relative(Path p){return root().relativize(p.toAbsolutePath().normalize()).toString().replace('\\','/');}
    private static String sha(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
    private static void artifact(Path p,String kind)throws Exception{var r=new JsonObject();r.addProperty("path",relative(p));r.addProperty("sha256",sha(p));r.addProperty("kind",kind);ARTIFACTS.add(r);}
}
