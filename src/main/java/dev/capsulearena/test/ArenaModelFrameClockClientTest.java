package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Actual ordinary world draws with synthetic age pressure. Only fixture
 * tickCount changes; no pose/clock/delta/event initialization is supplied.
 * This tests the MC adapter, not native admission, offscreen or original time. */
public final class ArenaModelFrameClockClientTest {
    public static final String SCENARIO="runtime_render_model_frame_clock";
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static int stage,ticks,generation,normalFrames,agedFrames,warmup,phaseFrames,duplicateChecks,previewChecks,stepFrames;
    private static int actorId=-1;
    private static boolean firstBaselineSeen;
    private static JsonObject firstBaseline;
    private static long lastStepUpdateSerial;
    private static net.minecraft.client.gui.screens.Screen previousScreen,ownedPauseScreen;
    private static net.minecraft.client.multiplayer.ClientLevel frozenWorld;
    private static boolean previousFrozen;
    private static int previousFrozenSteps;
    private static java.util.concurrent.CompletableFuture<?> pending;
    private static boolean done;
    private static String failure="";
    private static Path output;
    private ArenaModelFrameClockClientTest(){}
    public static void resetForBatch(){cleanup();stage=ticks=generation=normalFrames=agedFrames=warmup=phaseFrames=duplicateChecks=previewChecks=stepFrames=0;
        actorId=-1;firstBaselineSeen=false;firstBaseline=null;lastStepUpdateSerial=0;pending=null;done=false;failure="";
        FRAMES.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/model-frame-clock-")+UUID.randomUUID());}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();
        if(actorId>=0&&mc.level!=null&&mc.level.getEntity(actorId) instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation)return g;
        return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    public static void cleanup(){var mc=Minecraft.getInstance();
        if(ownedPauseScreen!=null&&mc.screen==ownedPauseScreen)mc.setScreen(previousScreen);
        ownedPauseScreen=previousScreen=null;
        if(frozenWorld!=null&&mc.level==frozenWorld){var manager=frozenWorld.tickRateManager();manager.setFrozen(previousFrozen);manager.setFrozenTicksToRun(previousFrozenSteps);}
        frozenWorld=null;
    }
    private static void next(int value){stage=value;ticks=warmup=phaseFrames=0;}
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        try{
            if(!failure.isEmpty())return finish(false,failure);
            if(++ticks>180)throw new IllegalStateException("model-frame clock timeout stage="+stage);
            if(pending!=null){if(!pending.isDone())return null;pending.join();pending=null;}
            if(stage==0){var request=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=request.generation();
                PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var unit=owner();if(unit==null||!unit.hasAppliedUnitDefinition())return null;
            actorId=unit.getId();var mc=Minecraft.getInstance();
            if(stage==1&&normalFrames>=4){
                // Nine days is valid int age but float(age+partial) has no
                // sub-tick domain. Change fixture age, never production delta.
                unit.tickCount=1<<24;next(2);return null;
            }
            if(stage==2&&agedFrames>=4){previousScreen=mc.screen;mc.pauseGame(false);ownedPauseScreen=mc.screen;
                require(ownedPauseScreen!=null&&ownedPauseScreen!=previousScreen,"native pause screen did not open in the hidden client");next(3);return null;}
            if(stage==3&&phaseFrames>=4){mc.setScreen(previousScreen);ownedPauseScreen=previousScreen=null;next(4);return null;}
            if(stage==4&&!mc.isPaused()){
                frozenWorld=mc.level;previousFrozen=frozenWorld.tickRateManager().isFrozen();previousFrozenSteps=frozenWorld.tickRateManager().frozenTicksToRun();
                frozenWorld.tickRateManager().setFrozen(true);next(5);return null;
            }
            if(stage==5&&phaseFrames>=4){
                var pilot=mc.player.getUUID();var future=new java.util.concurrent.CompletableFuture<Void>();pending=future;
                mc.getSingleplayerServer().execute(()->{try{mc.getSingleplayerServer().getPlayerList().getPlayer(pilot).stopRiding();future.complete(null);}
                    catch(Throwable error){future.completeExceptionally(error);}});next(6);return null;
            }
            if(stage==6&&phaseFrames>=4){lastStepUpdateSerial=UnitMeshRenderer.modelFrameClockProbe(unit).modelUpdateSerial();
                frozenWorld.tickRateManager().setFrozenTicksToRun(1);next(7);return null;}
            if(stage==7&&stepFrames>0&&phaseFrames>=2){cleanup();next(8);return null;}
            if(stage==8&&phaseFrames>=4){require(firstBaselineSeen&&duplicateChecks>=8&&previewChecks>=8,"actual first/duplicate/preview coverage incomplete");return finish(true,"");}
        }catch(Throwable error){return finish(false,error.toString());}
        return null;
    }
    public static void afterWorldFrame(DeltaTracker tracker){
        if(!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||stage==0||done||!failure.isEmpty())return;
        var unit=owner();if(unit==null)return;
        var mc=Minecraft.getInstance();var clock=UnitMeshRenderer.modelFrameClockProbe(unit);
        // Ejection can change camera/frustum eligibility. A controlled draw
        // inside the real world scope keeps this a clock test, not a culling
        // or natural distance-tracking claim. No time/pose is supplied.
        if(clock==null||clock.hostFrame()!=UnitMeshRenderer.worldModelFrameSerial())redraw(unit,tracker.getGameTimeDeltaPartialTick(false));
        var draw=UnitMeshRenderer.lastActionDraw(unit);var sample=UnitMeshRenderer.lastPlaybackAdvance(unit);
        if(draw==null||sample==null||draw.renderTick()!=unit.level().getGameTime()||!sample.looping())return;
        clock=UnitMeshRenderer.modelFrameClockProbe(unit);
        if(clock==null)return;
        if(clock.modelUpdateSerial()==1&&clock.status().equals("SCHEDULED_BASELINE")){
            require(clock.consumedTicks()==0,"fresh model did not retain its scheduled frame-zero baseline");firstBaselineSeen=true;
            firstBaseline=GSON.toJsonTree(clock).getAsJsonObject();
            firstBaseline.add("actualPlaybackAdvance",GSON.toJsonTree(sample));
              firstBaseline.addProperty("ordinaryObsQueriesAtScheduledZero",dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId()));
              require(dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId())>0,
                      "scheduled frame-zero MODEL was incorrectly deduplicated");
        }
        if(stage==4)return;
        boolean frozen=mc.level.tickRateManager().isEntityFrozen(unit);
        boolean running=!mc.isPaused()&&!frozen;
        if(stage==3&&!mc.isPaused()||stage==5&&(mc.isPaused()||!clock.worldFrozen()||frozen)
                ||stage==6&&(!frozen||!unit.getPassengers().isEmpty())||stage==8&&!running)return;
        boolean activeStep=stage==7&&running;
        if(stage==7&&!running&&(!frozen||stepFrames==0))return;
        float host=tracker.getGameTimeDeltaTicks();
        float expected=running&&clock.status().equals("SCHEDULED")
                ?clock.logicalBank()?Float.intBitsToFloat(clock.logicalBits())*20f:host:0;
        if(running&&host<=0)return;
        if(!activeStep&&++warmup<=2)return;
        String phase=switch(stage){case 1->"normal";case 2->"aged";case 3->"paused";case 5->"frozen_vehicle_exempt";
            case 6->"frozen_unpiloted";case 7->activeStep?"active_tick_step":"frozen_after_step";case 8->"resumed";default->"unexpected";};
        if(stage==1&&normalFrames>=4||stage==2&&agedFrames>=4||stage>=3&&!activeStep&&phaseFrames>=(stage==7?2:4))return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            Files.createDirectories(output);var path=output.resolve(String.format(Locale.ROOT,"%02d-%s.png",FRAMES.size(),phase));image.writeToFile(path);
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("tickCount",unit.tickCount);
            row.addProperty("hostGameDeltaTicks",host);row.addProperty("expectedModelTicks",expected);row.add("actualPlaybackAdvance",GSON.toJsonTree(sample));
            row.add("actualFrameReceipt",GSON.toJsonTree(clock));
            row.add("actualPreparedLogicalPass",GSON.toJsonTree(dev.capsulearena.client.MechVfx.preparedLogicalSnapshot(unit.getId())));
            row.add("actualPreparedEffects",GSON.toJsonTree(dev.capsulearena.client.MechVfx.preparedLogicalEffects(unit.getId())));
            row.add("actualModelDraw",GSON.toJsonTree(draw));row.addProperty("frame",root().relativize(path).toString().replace('\\','/'));
            var curveInput=draw.curveInput();
            if(curveInput!=null)row.add("externalCurveInput",GSON.toJsonTree(curveInput));
            var loaded=UnitMeshRenderer.loadedAnimationAssets(unit);
            if(loaded!=null&&loaded.modelRigInput()!=null){require(loaded.model().equals(loaded.modelRigInput().original()),"model rig proof belongs to another loaded model");row.add("externalModelRigInput",GSON.toJsonTree(loaded.modelRigInput()));}
            FRAMES.add(row);artifact(path,"actual-model-frame-clock-world-frame");
            if(stage==1)normalFrames++;else if(stage==2)agedFrames++;else if(!activeStep)phaseFrames++;
            if(Math.abs(sample.deltaTicks()-expected)>0.00001f)
                failure="actual model delta differs from the scheduled host frame: phase="+phase+" age="+unit.tickCount
                        +" hostTicks="+expected+" modelTicks="+sample.deltaTicks();
            if(activeStep){boolean scheduled=clock.status().equals("SCHEDULED");
                require((scheduled||clock.logicalBank()&&clock.status().equals("SKIPPED_LOGICAL"))
                                &&clock.modelUpdateSerial()==lastStepUpdateSerial+(scheduled?1:0),
                    "tick-step render did not respect the current whole-model admission");lastStepUpdateSerial=clock.modelUpdateSerial();stepFrames++;}
            if(stage==7&&!activeStep)require(clock.status().equals("SKIPPED_FROZEN")&&clock.modelUpdateSerial()==lastStepUpdateSerial,
                    "post-step frozen render advanced the free clock");
            if(failure.isEmpty()){
                long beforeQueries=dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId());
                int beforeSounds=dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(unit.getId());
                var beforeModel=UnitMeshRenderer.modelMutationProbe(unit);
                var beforeLogical=dev.capsulearena.client.MechVfx.preparedLogicalSnapshot(unit.getId());
                float before=UnitMeshRenderer.lastRenderedAnimationFrame(unit.getId());redraw(unit,tracker.getGameTimeDeltaPartialTick(false));
                var duplicate=UnitMeshRenderer.modelFrameClockProbe(unit);
                require(duplicate.modelUpdateSerial()==clock.modelUpdateSerial()&&duplicate.duplicateDraws()==clock.duplicateDraws()+1
                        &&Float.floatToRawIntBits(before)==Float.floatToRawIntBits(UnitMeshRenderer.lastRenderedAnimationFrame(unit.getId())),"actual same-world-frame redraw advanced a free clock twice");
                row.add("afterDuplicateDraw",GSON.toJsonTree(duplicate));duplicateChecks++;
                long afterQueries=dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId());
                int afterSounds=dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(unit.getId());
                row.addProperty("obsQueriesBeforeDuplicate",beforeQueries);row.addProperty("obsQueriesAfterDuplicate",afterQueries);
                row.addProperty("soundsBeforeDuplicate",beforeSounds);row.addProperty("soundsAfterDuplicate",afterSounds);
                var afterModel=UnitMeshRenderer.modelMutationProbe(unit);
                row.add("modelBeforeDuplicate",GSON.toJsonTree(beforeModel));row.add("modelAfterDuplicate",GSON.toJsonTree(afterModel));
                require(Objects.equals(beforeModel,afterModel),"duplicate render mutated retained model entry/clock/cursor/node state");
                require(Objects.equals(beforeLogical,dev.capsulearena.client.MechVfx.preparedLogicalSnapshot(unit.getId())),
                        "duplicate render performed another prepared model logical pass");
                require(afterQueries==beforeQueries,"duplicate render performed another ordinary OBS query without a MODEL update");
                require(afterSounds==beforeSounds,"duplicate render produced another OBS sound without a MODEL update");
            }
        }catch(Exception error){failure=error.toString();}
    }
    /** Called after the actual world-frame scope closes, still in native
     * renderLevel context. Exercise the same renderer, not a mocked preview. */
    public static void afterWorldScope(DeltaTracker tracker){
        if(done||!failure.isEmpty()||stage==0||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var unit=owner();if(unit==null)return;var before=UnitMeshRenderer.modelFrameClockProbe(unit);if(before==null)return;
        try{float frame=UnitMeshRenderer.lastRenderedAnimationFrame(unit.getId());
            long queries=dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId());
            int sounds=dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(unit.getId());
            var model=UnitMeshRenderer.modelMutationProbe(unit);
            redraw(unit,tracker.getGameTimeDeltaPartialTick(false));
            var after=UnitMeshRenderer.modelFrameClockProbe(unit);
            require(sameClock(before,after)&&Float.floatToRawIntBits(frame)==Float.floatToRawIntBits(UnitMeshRenderer.lastRenderedAnimationFrame(unit.getId())),
                    "actual no-world-frame redraw consumed a stale world receipt");
            require(queries==dev.capsulearena.animation.obs.ObsEventProcessor.frameQueryCount(unit.getId()),
                    "preview render performed an ordinary OBS query without a MODEL update");
            require(sounds==dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(unit.getId()),
                    "preview render produced an OBS sound without a MODEL update");
            require(Objects.equals(model,UnitMeshRenderer.modelMutationProbe(unit)),
                    "preview render mutated retained model entry/clock/cursor/node state");previewChecks++;
        }catch(Throwable error){failure=error.toString();}
    }
    private static boolean sameClock(UnitMeshRenderer.ModelFrameClockProbe a,UnitMeshRenderer.ModelFrameClockProbe b){
        // Clock idempotence only. Existing node evaluation/OBS/render side
        // effects are not authenticated logical phases and remain unchanged.
        return a.modelInstance()==b.modelInstance()&&a.hostFrame()==b.hostFrame()&&a.modelUpdateSerial()==b.modelUpdateSerial()
                &&a.status().equals(b.status())&&Float.floatToRawIntBits(a.consumedTicks())==Float.floatToRawIntBits(b.consumedTicks())
                &&a.duplicateDraws()==b.duplicateDraws();
    }
    private static void redraw(UnitEntity unit,float partial){var mc=Minecraft.getInstance();var camera=mc.gameRenderer.getMainCamera();var eye=camera.getPosition();
        var dispatcher=mc.getEntityRenderDispatcher();var buffers=mc.renderBuffers().bufferSource();
        dispatcher.render(unit,net.minecraft.util.Mth.lerp(partial,unit.xOld,unit.getX())-eye.x,
                net.minecraft.util.Mth.lerp(partial,unit.yOld,unit.getY())-eye.y,net.minecraft.util.Mth.lerp(partial,unit.zOld,unit.getZ())-eye.z,
                net.minecraft.util.Mth.rotLerp(partial,unit.yRotO,unit.getYRot()),partial,new com.mojang.blaze3d.vertex.PoseStack(),buffers,
                dispatcher.getPackedLightCoords(unit,partial));buffers.endBatch();}
    private static Integer finish(boolean passed,String message){
        cleanup();done=true;failure=message;
        try{Files.createDirectories(output);var trace=new JsonObject();trace.addProperty("scenario",SCENARIO);
            trace.addProperty("passed",passed);trace.addProperty("failure",message);trace.addProperty("normalFrames",normalFrames);
            trace.addProperty("agedFrames",agedFrames);trace.add("frames",GSON.toJsonTree(FRAMES));
            trace.addProperty("firstBaselineSeen",firstBaselineSeen);trace.addProperty("duplicateChecks",duplicateChecks);trace.addProperty("previewChecks",previewChecks);trace.addProperty("stepFrames",stepFrames);
            trace.add("firstBaseline",firstBaseline);
            trace.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            trace.addProperty("scope","actual MC renderer under synthetic age, native pause, controlled client freeze/player-vehicle exemption/native passenger removal/tick step, duplicate and no-world draws; no original timer, wrapper admission or offscreen parity claim");
            var path=output.resolve("trace.json");Files.writeString(path,GSON.toJson(trace));artifact(path,"actual-model-frame-clock-trace");
        }catch(Exception error){throw new IllegalStateException("model frame-clock trace persistence failed",error);}
        if(!passed)dev.capsulearena.CapsuleArena.LOGGER.error("Actual model frame clock failed: {}",message);
        return passed?0:1;
    }
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static void artifact(Path path,String kind)throws Exception{var value=new JsonObject();value.addProperty("kind",kind);
        value.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        value.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(value);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
