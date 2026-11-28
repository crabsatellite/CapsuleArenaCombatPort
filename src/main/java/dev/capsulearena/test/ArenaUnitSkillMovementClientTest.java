package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.concurrent.CompletableFuture;

/** Actual W/WW -> C2S movement, one actor with four source skill states. */
public final class ArenaUnitSkillMovementClientTest {
    public static final String SCENARIO="runtime_input_unit_skill_movement";
    private static final float[] HP={100,25,100,100};
    private static final int[] SP={0,20000,20000,19999},MASK={0,3,3,1};
    private static int stage,ticks,phase,failures,ownerId,activeSounds;
    private static boolean done;
    private static CompletableFuture<Sample> pending;
    private static Sample start;
    private static LocalPoint localStart;
    private static int fenceSequence;
    private static final java.util.Map<Integer,CompletableFuture<Fence>> FENCES=new java.util.concurrent.ConcurrentHashMap<>();
    private static final ArrayList<FenceRequest> REQUESTS=new ArrayList<>();
    private static JsonObject row;
    private static JsonArray trace;
    private static Path output;
    private static final ArrayList<JsonObject> ARTIFACTS=new ArrayList<>();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(active() && event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace()))SOUNDS.add(event.getSound());
    };
    private static final java.util.function.Consumer<RenderLevelStageEvent> RENDER=event->{
        if(!active() ||event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES ||row==null)return;
        var u=current();if(u==null ||u.getId()!=ownerId)return;
        var state=u.getVisualMovementFsmState();
        if(state==MovementState.BOOST_START ||state==MovementState.THRUST_START) {
            float rate=UnitMeshRenderer.lastRenderedAnimationRate(ownerId);
            var slot=UnitMeshRenderer.lastRenderedAnimationSlot(ownerId);
            if(slot!=null &&slot.name().contains("BOOST") &&Math.abs(rate-u.getSourceMovementMotionRate())<.0001f) {
                row.addProperty("boostStartRenderedRate",rate);
                row.addProperty("boostStartRenderSamples",row.has("boostStartRenderSamples")?row.get("boostStartRenderSamples").getAsInt()+1:1);
            }
        }
    };
    private ArenaUnitSkillMovementClientTest() {}
    public static void resetForBatch() {
        stage=ticks=phase=failures=activeSounds=0;ownerId=-1;done=false;pending=null;row=null;trace=new JsonArray();
        fenceSequence=0;FENCES.clear();REQUESTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/unit-skill-movement-")+UUID.randomUUID());ARTIFACTS.clear();SOUNDS.clear();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(RENDER);
    }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static Integer tick() {
        if(done)return failures;
        var mc=Minecraft.getInstance();
        try {
            if(++ticks>350)throw new IllegalStateException("unit skill driving timeout stage="+stage+" phase="+phase);
            var u=current();
            if(stage==0) {PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));next(1);return null;}
            if(stage==1) {
                if(u==null ||!u.hasAppliedUnitDefinition())return null;
                ownerId=u.getId();next(2);return null;
            }
            if(u==null ||u.getId()!=ownerId)throw new IllegalStateException("unit skill driving actor replaced");
            // Tap timing belongs to the actual input clock, not the asynchronous
            // server-observation poll cadence (which can span multiple ticks).
            if(stage==7) {if(ticks>=2){keyW(false);next(8);}return null;}
            if(stage==8) {if(ticks>=3){keyW(true);next(9);}return null;}
            var sample=poll();if(sample==null)return null;
            if(stage==2) {
                keyW(false);
                if(ticks<20 ||sample.state()!=MovementState.WAIT ||sample.velocity().horizontalDistance()>1e-5)return null;
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("unit-skill-move:"+HP[phase]+":"+SP[phase]));
                next(3);return null;
            }
            if(stage==3) {
                boolean buff=phase==1 ||phase==2;
                float run=buff?303f*(.13449999f/269f):.13449999f;
                float boost=buff?749f*(.33249997f/665f):.33249997f;
                float motive=buff?3.24f:2.6400001f,max=buff?150:100,regen=buff?66:33;
                if(sample.mask()!=MASK[phase] ||u.getSourceActiveUnitSkillMask()!=MASK[phase] ||sample.sp()!=SP[phase]
                        ||Math.abs(sample.hp()/sample.maxHp()*100-HP[phase])>.01f)return null;
                if(Math.abs(sample.run()-run)>.0001 ||Math.abs(sample.boost()-boost)>.0001 ||Math.abs(sample.motive()-motive)>.0001
                        ||sample.maximum()!=max ||sample.regen()!=regen ||Math.abs(u.getMovementFSM().getMaxRunSpeed()-run)>.0001)return null;
                row=new JsonObject();row.addProperty("phase",phase);row.addProperty("entityId",ownerId);
                row.addProperty("hpPercent",HP[phase]);row.addProperty("sp",sample.sp());row.addProperty("activeMask",sample.mask());
                row.addProperty("runPower",sample.run());row.addProperty("boostPower",sample.boost());row.addProperty("motive",sample.motive());
                row.addProperty("boostMaximum",sample.maximum());row.addProperty("boostRegen",sample.regen());
                keyW(true);next(4);return null;
            }
            if(stage==4) {
                if(ticks<12 ||sample.state()!=MovementState.RUN)return null;
                start=sample;localStart=localPoint();requestFence("walk-start",localStart);next(5);return null;
            }
            if(stage==5) {
                if(localPoint().tick()-localStart.tick()<20)return null;
                measure("walk",sample);keyW(false);next(6);return null;
            }
            if(stage==6) {
                if(ticks<20 ||sample.state()!=MovementState.WAIT ||sample.velocity().horizontalDistance()>1e-5)return null;
                keyW(true);next(7);return null;
            }
            if(stage==9) {
                if(ticks<12 ||(sample.state()!=MovementState.BOOST_DASH &&sample.state()!=MovementState.THRUST_DASH))return null;
                start=sample;localStart=localPoint();requestFence("boost-start",localStart);next(10);return null;
            }
            if(stage==10) {
                if(localPoint().tick()-localStart.tick()<20)return null;
                if(sample.state()!=MovementState.BOOST_DASH &&sample.state()!=MovementState.THRUST_DASH)throw new IllegalStateException("boost exited in measured window");
                measure("boost",sample);keyW(false);
                if(!row.has("boostStartRenderedRate"))throw new IllegalStateException("no actual source-motive boost start render sample");
                trace.add(row);phase++;next(phase<HP.length?2:11);return null;
            }
            if(stage==11) {
                if(REQUESTS.stream().anyMatch(r->!r.future().isDone()))return null;
                for(var request:REQUESTS) {
                    var fence=request.future().join();
                    if(fence.position().distanceTo(request.point().position())>1e-4)
                        throw new IllegalStateException("actual vehicle C2S endpoint differs "+request.label()+" client="+request.point().position()+" server="+fence.position());
                }
                SOUNDS.forEach(mc.getSoundManager()::stop);
                activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;
                return finish();
            }
            return null;
        }catch(Throwable error) {
            failures++;CapsuleArena.LOGGER.error("[Arena skill movement] actual-input failure",error);
            keyW(false);SOUNDS.forEach(mc.getSoundManager()::stop);return finish();
        }
    }
    private static void measure(String mode,Sample end) {
        LocalPoint localEnd=localPoint();long duration=localEnd.tick()-localStart.tick();
        double distance=localEnd.position().subtract(localStart.position()).horizontalDistance();
        if(duration<20 ||duration>24 ||distance<=0)throw new IllegalStateException("invalid actual movement window "+mode);
        row.addProperty(mode+"Ticks",duration);row.addProperty(mode+"Distance",distance);row.addProperty(mode+"PerTick",distance/duration);
        row.addProperty(mode+"GameTicks",end.tick()-start.tick());
        row.addProperty(mode+"ActorStartTick",localStart.tick());row.addProperty(mode+"ActorEndTick",localEnd.tick());
        requestFence(mode+"-end",localEnd);
        row.addProperty(mode+"State",end.state().name());
    }
    private static LocalPoint localPoint(){var g=current();return new LocalPoint(g.tickCount,g.position());}
    private static void requestFence(String label,LocalPoint point) {
        int id=++fenceSequence;var future=new CompletableFuture<Fence>();FENCES.put(id,future);
        REQUESTS.add(new FenceRequest(id,phase,label,point,future));
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("unit-skill-observe:"+id+":"+point.tick()));
    }
    /** Read-only C2S fence, after the vanilla vehicle position packet. */
    public static void acceptServerFence(UnitEntity g,String encoded) {
        var parts=encoded.split(":",-1);if(parts.length!=3)return;
        var future=FENCES.get(Integer.parseInt(parts[1]));if(future==null)return;
        if(g.getId()!=ownerId ||!dev.capsulearena.test.ArenaTestFixtures.owns(g)) {
            future.completeExceptionally(new IllegalStateException("foreign movement observation actor"));return;
        }
        future.complete(new Fence(g.level().getGameTime(),g.tickCount,g.position()));
    }
    private static Sample poll() {
        var mc=Minecraft.getInstance();
        if(pending==null) {
            pending=new CompletableFuture<>();var future=pending;var id=mc.player.getUUID();
            mc.getSingleplayerServer().execute(()->{
                try {
                    var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                    if(!(p.getVehicle() instanceof UnitEntity g))throw new IllegalStateException("server mounted actor absent");
                    future.complete(new Sample(g.level().getGameTime(),g.tickCount,g.position(),g.getDeltaMovement(),g.getMovementFSM().getCurrentState(),
                        g.getMovementFSM().getMaxRunSpeed(),g.getMovementFSM().getBoostDashSpeed(),g.getSourceMovementMotionRate(),
                        g.getSourceBoostMaximum(),g.getSourceBoostRegenPerSecond(),g.getSourceActiveUnitSkillMask(),g.getHealth(),g.getMaxHealth(),g.getSourceSp()));
                }catch(Throwable e){future.completeExceptionally(e);}
            });
            return null;
        }
        if(!pending.isDone())return null;
        var result=pending.join();pending=null;return result;
    }
    private static Integer finish() {
        done=true;keyW(false);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(RENDER);
        try {
            Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",SCENARIO);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("capturedAtUtc",Instant.now().toString());
            r.addProperty("passed",failures==0 &&trace.size()==4);r.addProperty("phaseCount",trace.size());r.add("phases",trace);
            r.addProperty("activeOwnedSoundsAfterReset",activeSounds);
            r.addProperty("windowClock","controlling-client-entity.tickCount-at-ClientTickEvent.Post; read-only-C2S-server-endpoint-fence");
            var fences=new JsonArray();
            for(var request:REQUESTS) {
                var f=new JsonObject();f.addProperty("id",request.id());f.addProperty("phase",request.phase());f.addProperty("label",request.label());
                f.addProperty("clientTick",request.point().tick());
                f.add("clientPosition",new GsonBuilder().create().toJsonTree(request.point().position()));
                if(request.future().isDone() &&!request.future().isCompletedExceptionally()) {
                    var fence=request.future().join();f.addProperty("serverTick",fence.gameTick());f.addProperty("serverActorTick",fence.actorTick());
                    f.add("serverPosition",new GsonBuilder().create().toJsonTree(fence.position()));
                    f.addProperty("endpointError",fence.position().distanceTo(request.point().position()));
                }
                fences.add(f);
            }
            r.add("positionFences",fences);
            r.addProperty("inputScope","actual-KeyboardHandler-W-WW; real-C2S-S2C; explicit-server-HP-SP-arrange; no-velocity-position-or-boost-refill-helper");
            r.addProperty("scope","one-actor-unit-skill-walk-boost-motive-lifecycle; actual-world-displacement-and-render-rate; not-original-motion-pixels-or-PvP");
            Path path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");
            var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
            a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);
            if(failures==0)CapsuleArena.LOGGER.info("[Arena skill movement] PASS four phases actual W/WW and source-motive renders sameActor={}",ownerId);
        }catch(Exception error){failures++;CapsuleArena.LOGGER.error("skill movement evidence failed",error);}
        return failures;
    }
    private static boolean active(){return SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static UnitEntity current(){return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void next(int value){stage=value;ticks=0;}
    private static void keyW(boolean down){ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),down?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);}
    private record Sample(long tick,long actorTick,Vec3 position,Vec3 velocity,MovementState state,float run,float boost,float motive,
                          float maximum,float regen,int mask,float hp,float maxHp,int sp) {}
    private record LocalPoint(long tick,Vec3 position) {}
    private record Fence(long gameTick,long actorTick,Vec3 position) {}
    private record FenceRequest(int id,int phase,String label,LocalPoint point,CompletableFuture<Fence> future) {}
}
