package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Actual Space: first hold/release, admitted second hold/release, denied third
 * hold. No act-phase writes to entity position/velocity/FSM/gauge/clocks. */
public final class ArenaJumpRepressClientTest {
    public static final String SCENARIO="runtime_input_jump_repress";
    public static final String GAUGE_SCENARIO="runtime_input_jump_gauge";
    public static final String FEE_WAIVER = "runtime_input_jump_fee_waiver";
    private static String scenario=SCENARIO;
    public static boolean handles(String id){return id.equals(SCENARIO)||id.equals(GAUGE_SCENARIO)||id.equals(FEE_WAIVER);}
    private static boolean checksGauge(){return scenario.equals(GAUGE_SCENARIO)||scenario.equals(FEE_WAIVER);}
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static int stage,ticks,generation,failures,thirdClock;
    private static long lastFrameTick,previousTick;
    private static boolean done,previousGrounded;
    private static String failure="";
    private static Vec3 previousPosition;
    private static Path output;
    private static ZipOutputStream archive;
    private static CompletableFuture<JsonObject> fence;
    private static CompletableFuture<Boolean> feeFixture;
    private static JsonObject serverFinal;
    private static final List<JsonObject> TRACE=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private ArenaJumpRepressClientTest(){}
    public static void resetForBatch(){
        resetForBatch(SCENARIO);
    }
    public static void resetForBatch(String id){
        if(!handles(id))throw new IllegalArgumentException("not a jump re-press/gauge case");scenario=id;
        cleanup();stage=ticks=generation=failures=thirdClock=0;lastFrameTick=previousTick=-1;
        done=previousGrounded=false;failure="";previousPosition=Vec3.ZERO;fence=null;feeFixture=null;serverFinal=null;
        TRACE.clear();FRAMES.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/jump-repress-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;
        try{
            if(++ticks>200)throw new IllegalStateException("jump repress timeout stage="+stage);
            if(!failure.isEmpty())throw new IllegalStateException(failure);
            if(stage==0){var r=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=r.generation();PacketDistributor.sendToServer(r);next(1);return null;}
            var g=current();if(g==null||g.getTestFixtureGeneration()!=generation||!g.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!g.onGround()||UnitMeshRenderer.lastActionDraw(g)==null)return null;
                if (scenario.equals(FEE_WAIVER)) {
                    if (feeFixture == null) {
                        var server = Minecraft.getInstance().getSingleplayerServer();
                        var id = g.getUUID();
                        int skill = Integer.getInteger("capsulearena.tests.jumpFeeSkill", 0);
                        feeFixture = new CompletableFuture<>();
                        server.execute(() -> {
                            boolean ready = server.overworld().getEntity(id) instanceof UnitEntity unit
                                    && unit.setSourceCustomMovementLoadout(List.of(skill))
                                    && unit.getSourceCustomGaugeInputs().customFeatures().query(15)
                                        == dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES;
                            feeFixture.complete(ready);
                        });
                    }
                    if (!feeFixture.isDone()) return null;
                    if (!feeFixture.join()) throw new IllegalStateException("selected content does not supply the jump fee waiver");
                }
                previousPosition=g.position();previousTick=g.tickCount;previousGrounded=true;jump(true);next(2);return null;}
            if(g.tickCount!=previousTick+1)throw new IllegalStateException("jump repress physics tick gap");
            var row=sample(g);row.addProperty("stage",stage);row.addProperty("stageTick",ticks);
            row.add("previousPosition",GSON.toJsonTree(previousPosition));row.addProperty("previousEntityTick",previousTick);row.addProperty("previousGrounded",previousGrounded);TRACE.add(row);
            if(stage==2&&ticks>=8){if(g.onGround()||!g.isClientSourceJumpActive())throw new IllegalStateException("first natural jump absent");jump(false);next(3);}
            else if(stage==3&&ticks>=3){jump(true);next(4);}
            else if(stage==4){
                if(ticks==1&&g.getClientSourceJumpFrames()!=2)throw new IllegalStateException("second jump was not admitted/reset by Space");
                if(ticks==3 && scenario.equals(FEE_WAIVER)) ArenaEvidenceCapture.still("second-jump-fee-waived");
                if(ticks>=8){jump(false);next(5);}
            }else if(stage==5&&ticks>=3){thirdClock=g.getClientSourceJumpFrames();jump(true);next(6);}
            else if(stage==6){
                if(g.onGround())throw new IllegalStateException("third hold landed before denial window");
                if(!g.getClientSourcePhysicalJumpHeld())throw new IllegalStateException("third physical Space did not reach production");
                if(g.getClientSourceJumpFrames()!=thirdClock||g.getClientReleasedGravityReceipt()==null)
                    throw new IllegalStateException("denied third Space resumed held polynomial: sourceClock="+g.getClientSourceJumpFrames()+" expected="+thirdClock);
                var r=g.getClientReleasedGravityReceipt();Vec3 delta=g.position().subtract(previousPosition);
                double expected=delta.x*delta.x+r.minecraftDelta()*r.minecraftDelta()+delta.z*delta.z<=1e-7?0:r.minecraftDelta();
                if(Math.abs(delta.y-expected)>1e-8)throw new IllegalStateException("third held travel did not consume released gravity");
                if(ticks>=12){jump(false);fence=serverFence(g);next(7);}
            }else if(stage==7&&fence.isDone()){
                serverFinal=fence.join();if(!serverFinal.get("pilot").getAsBoolean()||!serverFinal.get("uuid").getAsString().equals(g.getUUID().toString()))throw new IllegalStateException("server vehicle fence absent");
                if(checksGauge()){
                    boolean waiver = scenario.equals(FEE_WAIVER);
                    if (waiver != serverFinal.get("feeWaiver").getAsBoolean())
                        throw new IllegalStateException("the server's fee waiver state differs from the fixture");
                    Set<Long> secondSamples = new HashSet<>();
                    int secondEvents=0,heldReleased=0;boolean ground=false;float total=0;
                    for(var entry:serverFinal.getAsJsonArray("gaugeTicks")){
                        var ledger=entry.getAsJsonObject();float admission=ledger.get("admissionCost").getAsFloat();
                        if(admission>0){secondEvents++;total+=admission;if(!ledger.get("phase").getAsString().equals("SECOND_START"))throw new IllegalStateException("fixed cost attached to wrong jump phase");}
                        if(!ledger.get("known").getAsBoolean())continue;
                        if (ledger.get("phase").getAsString().equals("SECOND_START"))
                            secondSamples.add(ledger.get("inputSample").getAsLong());
                        if(ledger.get("phase").getAsString().equals("GROUND_START")){ground=true;if(admission!=0)throw new IllegalStateException("ground jump charged fixed cost");}
                        if(ledger.get("phase").getAsString().equals("RELEASED")&&ledger.get("physicalHeld").getAsBoolean()&&!ledger.get("onGround").getAsBoolean()){
                            heldReleased++;if(ledger.get("consumerActive").getAsBoolean()||ledger.get("regenerationAllowed").getAsBoolean()||ledger.get("beforeTick").getAsFloat()!=ledger.get("after").getAsFloat())throw new IllegalStateException("denied held third press changed server gauge");
                        }
                    }
                    CapsuleArena.LOGGER.info("[Arena jump gauge fee] waiver={} admitted={} charged={} total={} deniedSamples={}",
                            waiver, secondSamples.size(), secondEvents, total, heldReleased);
                    if (!ground || secondSamples.size() != 1 || secondEvents != (waiver ? 0 : 1)
                            || total != (waiver ? 0 : 15) || heldReleased < 6)
                        throw new IllegalStateException("actual second-jump fee or denial differs");
                }
                if(FRAMES.size()<16)throw new IllegalStateException("jump repress actual render window incomplete");return finish();
            }
            previousPosition=g.position();previousTick=g.tickCount;previousGrounded=g.onGround();return null;
        }catch(Throwable e){failures++;failure=e.toString();CapsuleArena.LOGGER.error("[Arena jump repress] failed",e);return finish();}
    }
    private static JsonObject sample(UnitEntity g){var r=new JsonObject();r.addProperty("uuid",g.getUUID().toString());r.addProperty("entityTick",g.tickCount);r.addProperty("gameTick",g.level().getGameTime());
        r.add("position",GSON.toJsonTree(g.position()));r.addProperty("grounded",g.onGround());r.addProperty("space",g.getClientSourcePhysicalJumpHeld());
        r.addProperty("sourceClock",g.getClientSourceJumpFrames());r.addProperty("sourceStep",g.getClientSourceVerticalStep());r.addProperty("boost",g.getBoostGauge());r.add("receipt",GSON.toJsonTree(g.getClientReleasedGravityReceipt()));
        r.add("jumpGauge",GSON.toJsonTree(g.getClientSourceJumpGaugeFrame()));return r;}
    private static CompletableFuture<JsonObject> serverFence(UnitEntity owner){var server=Minecraft.getInstance().getSingleplayerServer();var result=new CompletableFuture<JsonObject>();UUID id=owner.getUUID();
        server.execute(()->{try{if(!(server.overworld().getEntity(id) instanceof UnitEntity g))throw new IllegalStateException("server owner absent");
            var r=new JsonObject();r.addProperty("uuid",id.toString());r.addProperty("gameTick",g.level().getGameTime());r.add("position",GSON.toJsonTree(g.position()));r.addProperty("pilot",g.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player);
            if(checksGauge()){
                r.add("gaugeTicks",GSON.toJsonTree(g.getSourceJumpGaugeTicks()));
                r.addProperty("feeWaiver", g.getSourceCustomGaugeInputs().customFeatures().query(15)
                        == dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES);
            }
            result.complete(r);
        }catch(Throwable e){result.completeExceptionally(e);}});return result;}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<2||!scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;var g=current();
        if(g==null||g.getTestFixtureGeneration()!=generation||lastFrameTick==g.tickCount)return;var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=g.level().getGameTime())return;
        try{if(FRAMES.size()>=200)throw new IllegalStateException("repress frame bound");if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var r=sample(g);r.addProperty("stage",stage);r.add("draw",GSON.toJsonTree(draw));r.add("camera",GSON.toJsonTree(camera.getPosition()));r.add("view",GSON.toJsonTree(view.get(new float[16])));r.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();r.addProperty("file",name);r.addProperty("sha256",hash(bytes));FRAMES.add(r);lastFrameTick=g.tickCount;
        }catch(Throwable e){failure=e.toString();}}
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(output);var r=new JsonObject();r.addProperty("scenario",scenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("passed",failures==0);r.addProperty("failure",failure);r.addProperty("thirdClock",thirdClock);
        r.add("trace",GSON.toJsonTree(TRACE));r.add("frames",GSON.toJsonTree(FRAMES));r.add("serverFinal",serverFinal);r.addProperty("scope","ordinary free-START denied-third-press latch, physical Space/input/vehicle/world-render; not full native JumpFSM/second-admission source phase/ship/PCM/pixel parity");
        var p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(r)+"\n");for(var f:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(f)){var a=new JsonObject();a.addProperty("path",root().relativize(f).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(f)));a.addProperty("kind",f.equals(p)?"jump-repress-trace":"jump-repress-world-frames");ARTIFACTS.add(a);}
        CapsuleArena.LOGGER.info("[Arena jump repress] passed={} thirdClock={} rows={} frames={}",failures==0,thirdClock,TRACE.size(),FRAMES.size());
    }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("jump repress evidence failed",e);}return failures;}
    public static void cleanup(){if(Minecraft.getInstance().player!=null)jump(false);if(archive!=null){try{archive.close();}catch(Exception e){failure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void jump(boolean down){ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyJump.getKey().getValue(),down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
