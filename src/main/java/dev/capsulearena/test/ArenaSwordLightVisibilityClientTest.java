package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;
import java.nio.file.*;
import java.util.*;

/** Real input starts the attack. Only the visibility condition is arranged via
 * the production OBS node writer; no trail, Play latch, clock or pose is seeded. */
public final class ArenaSwordLightVisibilityClientTest {
    public static final String SCENARIO="runtime_render_sword_light_visibility_latch";
    private static final int FRAMES_PER_PHASE=1;
    private static int stage,ticks,generation,phaseFrames,sequence;
    private static int warmupSequence=-1;
    private static boolean warmupAccepted;
    private static boolean done;
    private static String failure="";
    private static JsonObject failureObservation;
    private static Path output;
    private static List<String> nodes=List.of();
    private static long precedingDraws;
    private static long lastObservedWorldFrame;
    private static List<ArenaSwordLightRuntime.TrailProbe> beforeHide=List.of();
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static java.util.concurrent.CompletableFuture<Integer> archiveDrain;
    private static final Map<String,BoundedFrameArchive.Frame> ENCODED=new java.util.concurrent.ConcurrentHashMap<>();
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private ArenaSwordLightVisibilityClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static boolean selected(){return SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g
            &&g.getTestFixtureGeneration()==generation?g:null;}
    public static void cleanup(){ArenaRuntimeTests.releasePrimaryAttack();ArenaSwordLightServerEvidence.end();}
    public static void resetForBatch(){cleanup();stage=ticks=generation=phaseFrames=sequence=0;done=false;failure="";
        nodes=List.of();beforeHide=List.of();FRAMES.clear();ARTIFACTS.clear();
        warmupSequence=-1;warmupAccepted=false;archive=null;archiveDrain=null;ENCODED.clear();
        lastObservedWorldFrame=Long.MIN_VALUE;
        failureObservation=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/sword-light-visibility-")+UUID.randomUUID());}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static Integer tick(){
        if(archiveDrain!=null){
            if(!archiveDrain.isDone()||!archive.terminated())return null;
            try{archiveDrain.join();}catch(Throwable error){failure="archive drain: "+error;}
            archiveDrain=null;return seal();
        }
        if(done)return failure.isEmpty()?0:1;
        try{
            if(!failure.isEmpty())return finish();
            if(++ticks>300)throw new IllegalStateException("visibility fixture timeout stage="+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload("16052","visual_melee_no_target");
                generation=request.generation();ArenaSwordLightServerEvidence.begin(generation);PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;
            if(stage==1&&ticks>=20&&UnitMeshRenderer.lastActionDraw(g)!=null){
                nodes=g.getUnitDefinition().getSourceSwordLightConstructorNodes();
                if(nodes.size()!=5)throw new IllegalStateException("literal five-node 16052 constructor identity drifted");
                if(warmupSequence<0){
                    warmupSequence=g.getCombatActionSequence();ArenaKeyboardFixture.tapSlot(0);
                    ArenaRuntimeTests.pressPrimaryAttack(1);return null;
                }
                warmupAccepted|=g.getCombatActionSequence()>warmupSequence;
                if(!warmupAccepted||g.getSyncedAttackFsmState()!=dev.capsulearena.combat.AttackState.IDLE
                        ||g.isSourceSwordLightPlaying()||ArenaSwordLightRuntime.hasRenderableTrail(g.getId())
                        ||ArenaSwordLightRuntime.renderedDrawCount(g.getId())==0)return null;
                Files.createDirectories(output);
                archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),
                        LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                                com.mojang.blaze3d.platform.NativeImage::getHeight,com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                        6,6,16L*1024*1024,32L*1024*1024);
                precedingDraws=ArenaSwordLightRuntime.renderedDrawCount(g.getId());
                // One accepted real click, not a held combo. The warmup attack
                // and all its tails ended naturally; no clock/latch is seeded.
                ArenaRuntimeTests.pressPrimaryAttack(1);stage=2;ticks=0;
            }
            if(stage==5)return finish();
        }catch(Throwable error){failure=error.toString();return finish();}
        return null;
    }
    public static void afterWorldFrame(){
        if(done||!selected()||stage<2||stage>4)return;
        var g=owner();if(g==null)return;
        try{
            var trails=ArenaSwordLightRuntime.inspectTrails(g.getId());
            long draws=ArenaSwordLightRuntime.renderedDrawCount(g.getId());
            long worldFrame=trails.stream().mapToLong(ArenaSwordLightRuntime.TrailProbe::worldFrame).max().orElse(Long.MIN_VALUE);
            // Record admitted Trail updates. The draw counter still includes
            // every intervening render-only draw, including the hidden phase.
            if(worldFrame==lastObservedWorldFrame)return;
            if(stage==2){
                if(!g.isSourceSwordLightPlaying()||trails.stream().noneMatch(t->t.renderable()&&t.pairs()>1)
                        ||draws<=precedingDraws)return;
                if(sequence==0)sequence=g.getCombatActionSequence();
            }
            if(!g.isSourceSwordLightPlaying()||g.getCombatActionSequence()!=sequence)
                throw new IllegalStateException("fixture's real melee Play window ended before hide/show completed");
            if(trails.size()!=5||trails.stream().anyMatch(t->!t.playing()))
                throw new IllegalStateException("visibility changed the live native Play latch");
            var controls=ArenaSwordLightRuntime.inspectUnitControls(g.getId());
            var authoritative=g.getSourceSwordLightControls();
            if(controls.size()!=5)throw new IllegalStateException("actual unit geometry lacks its constructor/control cursors");
            for(var consumed:controls){
                var source=authoritative.slots().stream().filter(s->s.ordinal()==consumed.ordinal()).findFirst().orElseThrow();
                if(source.generation()!=consumed.generation()||!source.form().equals(consumed.attachedForm())
                        ||!source.controls().equals(consumed.consumed())||source.controls().playing()!=consumed.playing())
                    throw new IllegalStateException("atomic source control snapshot did not reach the exact actual geometry");
            }
            lastObservedWorldFrame=worldFrame;
            String phase=stage==2?"visible":stage==3?"hidden":"shown";
            if(stage==3){
                if(trails.stream().anyMatch(t->t.submissionVisible()||t.renderable())||draws!=precedingDraws)
                    throw new IllegalStateException("hidden sword tail reached actual renderer submission");
                if(trails.stream().noneMatch(t->t.pairs()>1))throw new IllegalStateException("hide discarded the live native tail");
            }
            if(stage==4){
                if(trails.stream().noneMatch(ArenaSwordLightRuntime.TrailProbe::renderable)||draws<=precedingDraws)
                    throw new IllegalStateException("shown playing tail did not resume actual rendering");
                for(var before:beforeHide)if(before.pairs()>1){
                    var after=trails.stream().filter(t->t.node().equals(before.node())).findFirst().orElseThrow();
                    if(!Objects.equals(before.firstCenter(),after.firstCenter()))
                        throw new IllegalStateException("show reset native history instead of preserving the first vertex");
                }
            }
            String name=String.format(Locale.ROOT,"%05d.png",FRAMES.size());
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("sequence",sequence);row.addProperty("actor",g.getUUID().toString());
            row.addProperty("gameTick",g.level().getGameTime());row.addProperty("entity",g.getId());
            row.addProperty("controllerPlaying",g.isSourceSwordLightPlaying());row.addProperty("actualDraws",draws);
            row.addProperty("precedingDraws",precedingDraws);row.add("trails",new Gson().toJsonTree(trails));
            row.add("consumedControls",new Gson().toJsonTree(controls));
            row.add("authoritativeControls",new Gson().toJsonTree(authoritative));
            var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            row.addProperty("file",name);row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            if(!archive.submit(image,(long)image.getWidth()*image.getHeight()*4,frame->ENCODED.put(frame.file(),frame)))
                throw new IllegalStateException("bounded visibility archive refused a frame");
            FRAMES.add(row);
            precedingDraws=draws;
            // One full actual world submission per condition is sufficient:
            // the source ordinary melee Play window is short. Preserve every
            // assertion, rather than extending gameplay state to take images.
            if(++phaseFrames<FRAMES_PER_PHASE)return;phaseFrames=0;
            if(stage==2){beforeHide=trails;for(String node:nodes)MechVfx.setObsNodeVisible(g.getId(),node,false);stage=3;}
            else if(stage==3){for(String node:nodes)MechVfx.setObsNodeVisible(g.getId(),node,true);stage=4;}
            else {cleanup();stage=5;}
        }catch(Throwable error){failure=error.toString();failureObservation=new JsonObject();
            failureObservation.addProperty("stage",stage);failureObservation.addProperty("actualSequence",g.getCombatActionSequence());
            failureObservation.addProperty("actualState",g.getSyncedAttackFsmState().name());
            failureObservation.addProperty("controllerPlaying",g.isSourceSwordLightPlaying());
            failureObservation.add("actualTrails",new Gson().toJsonTree(ArenaSwordLightRuntime.inspectTrails(g.getId())));
            failureObservation.add("actualActionDraw",new Gson().toJsonTree(UnitMeshRenderer.lastActionDraw(g)));
            cleanup();stage=5;}
    }
    private static Integer finish(){
        cleanup();done=true;
        if(archive!=null){archiveDrain=archive.finish(()->0);return null;}
        return seal();
    }
    private static Integer seal(){
        try{
            if(archive!=null){var state=archive.snapshot();
                if(!state.failure().isBlank()||state.pending()!=0||state.written()!=FRAMES.size()||ENCODED.size()!=FRAMES.size())
                    failure="incomplete visibility frame archive: "+state;
                for(var row:FRAMES){var encoded=ENCODED.get(row.get("file").getAsString());
                    if(encoded==null){failure="visibility frame encoding missing";continue;}
                    row.addProperty("sha256",encoded.sha256());row.addProperty("pngEncodeNanos",encoded.pngFinishedNanos()-encoded.pngStartedNanos());}
            }
            if(!ArenaSwordLightServerEvidence.failure().isEmpty())failure="server observer: "+ArenaSwordLightServerEvidence.failure();
            for(var row:FRAMES){
                var view=new Gson().fromJson(row.get("authoritativeControls"),dev.capsulearena.combat.SourceSwordLightSlots.View.class);
                var actual=ArenaSwordLightServerEvidence.matching(UUID.fromString(row.get("actor").getAsString()),generation,view);
                if(actual==null)failure="client view has no matching actual server owner and published wire observation";
                else row.add("actualServerControls",new Gson().toJsonTree(actual));
            }
            Files.createDirectories(output);var result=new JsonObject();result.addProperty("scenario",SCENARIO);
            result.addProperty("passed",failure.isEmpty());result.addProperty("failure",failure);
            result.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            if(failureObservation!=null)result.add("failureObservation",failureObservation);
            result.addProperty("sourceAudit","build/combat-timing/20261019-eu-v2-streak/SWORD_CONTROLLER_SOURCE_AUDIT.md");
            result.addProperty("scope","real attack input and renderer; controlled OBS hide/show, no original pixels or universal SCP latch baseline claim");
            result.addProperty("warmupAttackAccepted",warmupAccepted);
            result.addProperty("phaseFrames",FRAMES_PER_PHASE);
            result.add("actualServerSamples",new Gson().toJsonTree(ArenaSwordLightServerEvidence.samples()));
            if(archive!=null)result.add("frameArchive",new Gson().toJsonTree(archive.snapshot()));
            result.add("frames",new Gson().toJsonTree(FRAMES));Path receipt=output.resolve("receipt.json");
            Files.writeString(receipt,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");
            addArtifact(receipt,"actual-sword-light-visibility-trace");
            if(archive!=null&&Files.isRegularFile(output.resolve("frames.zip")))
                addArtifact(output.resolve("frames.zip"),"actual-sword-light-visibility-framebuffer");
        }catch(Exception error){throw new IllegalStateException("cannot seal sword-light visibility evidence",error);}
        return failure.isEmpty()?0:1;
    }
    private static void addArtifact(Path path,String kind)throws Exception{
        var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);
    }
}
