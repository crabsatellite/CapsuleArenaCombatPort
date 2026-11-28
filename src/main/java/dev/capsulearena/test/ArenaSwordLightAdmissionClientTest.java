package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.model.*;
import dev.capsulearena.client.renderer.*;
import dev.capsulearena.combat.SourceSwordLightSlots;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.format.*;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.*;
import java.nio.file.*;
import java.util.*;

/** Real attack -> native Minecraft pause -> controlled one-frame readiness
 * and parsed-byte cache conditions -> real resource invalidation -> real input.
 * Pause isolates queue/ownership from aging; it is not footage or native timing
 * parity. No Play, trail vertices, renderer results or pose are manufactured. */
public final class ArenaSwordLightAdmissionClientTest {
    public static final String SCENARIO="runtime_render_sword_light_admission";
    public static final String PARENT_PUSH_SCENARIO="runtime_render_global_parent_push";
    public static boolean handles(String scenario){return SCENARIO.equals(scenario)||PARENT_PUSH_SCENARIO.equals(scenario);}
    private static boolean parentPushCase(){return PARENT_PUSH_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static int stage,ticks,generation,warmupSequence=-1,pauseFrames;
    private static boolean warmupAccepted,done,metadataOverridden,cacheOverridden;
    private static String failure="",savedSourceIds;
    private static Screen previousScreen,ownedPauseScreen;
    private static UnitEntity savedMetadataOwner;
    private static EntityDataAccessor<String> sourceIdsKey;
    private static Map<ResourceLocation,BakedArenaModel> modelCache;
    private static ResourceLocation modelLocation;
    private static BakedArenaModel originalModel,differentModel;
    private static SourceSwordLightSlots.View baselineSource;
    private static Map<Integer,Geometry> baselineGeometry=Map.of();
    private static List<ArenaSwordLightRuntime.UnitControlProbe> baselineControls=List.of();
    private record GlobalControl(String path,String bone,float logical,float elapsed,long resets,long restores,List<Integer> emitterResets){}
    private static Map<Integer,GlobalControl> baselineGlobalControls=Map.of();
    private static Map<Integer,ArenaEffect> baselineGlobalObjects=Map.of();
    private static long beforeDraws,beforeGlobalDraws,baselineOwner,readinessReturns,returnsBefore;
    private static long queueCalls,queueCallsBefore,queueWorldFrame;
    private static BakedArenaModel actualQueueModel;
    private static Path output;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static java.util.concurrent.CompletableFuture<Integer> archiveDrain;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> submissionArchive;
    private static java.util.concurrent.CompletableFuture<Integer> submissionDrain;
    private static com.mojang.blaze3d.platform.NativeImage beforeEmitter;
    private static JsonObject pendingEmitter;
    private static final Map<String,BoundedFrameArchive.Frame> ENCODED=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String,BoundedFrameArchive.Frame> SUBMISSION_ENCODED=new java.util.concurrent.ConcurrentHashMap<>();
    private static final List<JsonObject> EMITTER_FRAMES=new ArrayList<>();
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private record Geometry(boolean active,int controls,int tail,List<SourceSwordLightGeometry.Pair> pairs){}
    private ArenaSwordLightAdmissionClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static boolean selected(){return handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity unit
            &&unit.getTestFixtureGeneration()==generation?unit:null;}
    public static void observeReadinessReturn(UnitEntity unit){if(selected()&&!done&&unit==owner())readinessReturns++;}
    public static void observeQueueInput(UnitEntity unit,BakedArenaModel model,long worldFrame){
        if(selected()&&!done&&unit==owner()){queueCalls++;actualQueueModel=model;queueWorldFrame=worldFrame;}
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void cleanup(){
        var errors=new ArrayList<Throwable>();
        for(Runnable restore:List.<Runnable>of(ArenaRuntimeTests::releasePrimaryAttack,ArenaSwordLightServerEvidence::end,
                ArenaSwordLightAdmissionClientTest::restoreMetadata,ArenaSwordLightAdmissionClientTest::restoreCachedModel,
                ArenaSwordLightAdmissionClientTest::restoreScreen,ArenaSwordLightAdmissionClientTest::closeArchive))
            try{restore.run();}catch(Throwable error){errors.add(error);}
        if(!metadataOverridden){savedMetadataOwner=null;sourceIdsKey=null;savedSourceIds=null;}
        if(!cacheOverridden){originalModel=differentModel=null;modelCache=null;modelLocation=null;}
        if(beforeEmitter!=null){beforeEmitter.close();beforeEmitter=null;}pendingEmitter=null;
        if(!errors.isEmpty()){var error=new IllegalStateException("admission condition cleanup failed");errors.forEach(error::addSuppressed);throw error;}
    }
    public static void resetForBatch(){
        cleanup();stage=ticks=generation=pauseFrames=0;warmupSequence=-1;warmupAccepted=done=false;failure="";
        baselineSource=null;baselineGeometry=Map.of();baselineControls=List.of();
        baselineGlobalControls=Map.of();baselineGlobalObjects=Map.of();
        readinessReturns=returnsBefore=beforeDraws=beforeGlobalDraws=baselineOwner=0;
        queueCalls=queueCallsBefore=0;queueWorldFrame=-1;actualQueueModel=null;
        originalModel=differentModel=null;modelCache=null;modelLocation=null;savedMetadataOwner=null;sourceIdsKey=null;savedSourceIds=null;
        archive=null;archiveDrain=null;submissionArchive=null;submissionDrain=null;
        ENCODED.clear();SUBMISSION_ENCODED.clear();EMITTER_FRAMES.clear();FRAMES.clear();ARTIFACTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/sword-admission-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(archiveDrain!=null||submissionDrain!=null){
            if(archiveDrain!=null&&(!archiveDrain.isDone()||!archive.terminated()))return null;
            if(submissionDrain!=null&&(!submissionDrain.isDone()||!submissionArchive.terminated()))return null;
            try{if(archiveDrain!=null)archiveDrain.join();if(submissionDrain!=null)submissionDrain.join();}
            catch(Throwable error){if(failure.isEmpty())failure="archive drain: "+error;}
            archiveDrain=submissionDrain=null;return seal();
        }
        if(done)return failure.isEmpty()?0:1;
        try{
            if(!failure.isEmpty())return finish();
            if(++ticks>360)throw new IllegalStateException("admission timeout stage="+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload("16052","visual_melee_no_target");generation=request.generation();
                ArenaSwordLightServerEvidence.begin(generation);PacketDistributor.sendToServer(request);next(1);return null;}
            var unit=owner();if(unit==null||!unit.hasAppliedUnitDefinition())return null;
            if(stage==1&&ticks>=20&&UnitMeshRenderer.lastActionDraw(unit)!=null){
                if(warmupSequence<0){warmupSequence=unit.getCombatActionSequence();ArenaKeyboardFixture.tapSlot(0);ArenaRuntimeTests.pressPrimaryAttack(1);return null;}
                warmupAccepted|=unit.getCombatActionSequence()>warmupSequence;
                if(!warmupAccepted||unit.getSyncedAttackFsmState()!=dev.capsulearena.combat.AttackState.IDLE||unit.isSourceSwordLightPlaying()
                        ||ArenaSwordLightRuntime.hasRenderableTrail(unit.getId())||ArenaSwordLightRuntime.renderedDrawCount(unit.getId())==0)return null;
                Files.createDirectories(output);
                archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),
                        LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                                com.mojang.blaze3d.platform.NativeImage::getHeight,com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                        16,16,32L*1024*1024,64L*1024*1024);
                submissionArchive=new BoundedFrameArchive<>(output.resolve("submission-frames.zip"),
                        LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                                com.mojang.blaze3d.platform.NativeImage::getHeight,com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                        48,16,64L*1024*1024,64L*1024*1024);
                beforeDraws=ArenaSwordLightRuntime.renderedDrawCount(unit.getId());ArenaRuntimeTests.pressPrimaryAttack(1);next(2);
            }
            if(stage==8){
                require(Minecraft.getInstance().isPaused(),"model invalidation must occur between frames while genuinely paused");
                rememberDraws(unit);
                ArenaModelManager.clearCache();next(9);return null;
            }
            if(stage==10){
                if(Minecraft.getInstance().isPaused()||unit.getSyncedAttackFsmState()!=dev.capsulearena.combat.AttackState.IDLE
                        ||unit.isSourceSwordLightPlaying()||ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()))return null;
                beforeDraws=ArenaSwordLightRuntime.renderedDrawCount(unit.getId());ArenaKeyboardFixture.tapSlot(0);
                ArenaRuntimeTests.pressPrimaryAttack(1);next(11);
            }
            if(stage==12)return finish();
        }catch(Throwable error){failure=error.toString();return finish();}
        return null;
    }
    private static void next(int value){stage=value;ticks=0;}
    /** Only fixture inputs change here; the real renderer is never bypassed. */
    public static void beforeWorldFrame(){
        if(done||!selected()||!failure.isEmpty())return;var unit=owner();if(unit==null)return;
        try{
            if(stage>=4&&stage<=7)queueCallsBefore=queueCalls;
            if(stage==4&&!metadataOverridden){
                var field=UnitEntity.class.getDeclaredField("HUD_WEAPON_SOURCE_IDS");field.setAccessible(true);
                @SuppressWarnings("unchecked") var key=(EntityDataAccessor<String>)field.get(null);sourceIdsKey=key;
                savedMetadataOwner=unit;savedSourceIds=unit.getEntityData().get(key);
                unit.getEntityData().set(key,"-1,-1,-1,-1");metadataOverridden=true;returnsBefore=readinessReturns;
                require(!dev.capsulearena.client.audio.SourceUnitAudio.ready(unit),"readiness fixture did not reach the production false branch");
            }else if(stage==5)restoreMetadata();
            else if(stage==6&&!cacheOverridden){prepareDifferentModel(unit);modelCache.put(modelLocation,differentModel);cacheOverridden=true;}
            else if(stage==7)restoreCachedModel();
        }catch(Throwable error){failure=error.toString();}
    }
    public static void afterWorldFrame(){
        if(done||!selected()||!failure.isEmpty())return;var unit=owner();if(unit==null)return;
        try{
            long draws=ArenaSwordLightRuntime.renderedDrawCount(unit.getId());
            if(stage==2){
                if(!unit.isSourceSwordLightPlaying()||draws<=beforeDraws||!ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()))return;
                require(ArenaSwordLightRuntime.inspectUnitControls(unit.getId()).size()==5,"natural attack did not construct five actual unit geometries");
                capture("natural-attack",unit);ArenaRuntimeTests.releasePrimaryAttack();
                var mc=Minecraft.getInstance();previousScreen=mc.screen;mc.pauseGame(false);ownedPauseScreen=mc.screen;
                require(ownedPauseScreen!=null&&ownedPauseScreen!=previousScreen,"native hidden-client pause did not open");next(3);return;
            }
            if(stage==3){
                var mc=Minecraft.getInstance();var clock=UnitMeshRenderer.modelFrameClockProbe(unit);
                if(!mc.isPaused()||clock==null||clock.consumedTicks()!=0||++pauseFrames<2)return;
                require(ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()),"natural trail ended before the controlled queue boundary");
                baselineGeometry=geometry(unit.getId());baselineControls=ArenaSwordLightRuntime.inspectUnitControls(unit.getId());
                baselineSource=unit.getSourceSwordLightControls();baselineOwner=SourceLiveUnitModelRegistry.inspect(unit).ownerGeneration();
                require(baselineGeometry.size()==5,"paused baseline lost native objects");
                if(parentPushCase()){
                    baselineGlobalObjects=globalObjects(unit.getId());baselineGlobalControls=globalControls(unit.getId());
                    require(baselineGlobalObjects.size()==5,"source Global fixture did not construct five persistent children");
                    require(baselineGlobalObjects.values().stream().allMatch(e->e.requiresSourceParentPush()&&e.wasSourceParentPushAdmitted()),"baseline actual parent did not admit its Global children");
                }
                capture("paused-baseline",unit);rememberDraws(unit);next(4);return;
            }
            if(stage>=4&&stage<=7){
                require(Minecraft.getInstance().isPaused(),"queue isolation unexpectedly unpaused");
                require(geometry(unit.getId()).equals(baselineGeometry),"queue/resource condition changed geometry, UV, alpha or control counters");
                require(ArenaSwordLightRuntime.inspectUnitControls(unit.getId()).equals(baselineControls),"queue/resource condition changed control consumption/generation");
                require(unit.getSourceSwordLightControls().equals(baselineSource),"paused fixture changed the authoritative replicated controls");
                require(SourceLiveUnitModelRegistry.inspect(unit).ownerGeneration()==baselineOwner,"cache-input condition silently replaced the actual actor owner");
                if(parentPushCase()&&(stage==4||stage==5)){
                    require(globalObjects(unit.getId()).equals(baselineGlobalObjects)&&globalControls(unit.getId()).equals(baselineGlobalControls),"parent omission/recovery reconstructed or reset/aged paused Global resources");
                    boolean admitted=stage==5;
                    require(baselineGlobalObjects.values().stream().allMatch(e->e.wasSourceParentPushAdmitted()==admitted),"Global parent admission did not match actual current-frame traversal");
                    var submitted=ArenaStreakSubmissionTrace.frame().getAsJsonArray();var ids=new HashSet<Integer>();
                    for(var value:submitted){var r=value.getAsJsonObject();if(r.has("effect"))ids.add(r.get("effect").getAsInt());}
                    if(stage==4)require(Collections.disjoint(ids,baselineGlobalObjects.keySet()),"omitted parent still submitted a Global child");
                    else require(ids.containsAll(baselineGlobalObjects.keySet()),"restored parent did not actually submit every retained Global child");
                }
                if(stage==4||stage==6){
                    require(draws==beforeDraws&&ArenaSwordLightRuntime.renderedFrameCount()==beforeGlobalDraws,"omitted/mismatched model submitted a previous-frame light");
                    require(!ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()),"omitted/mismatched model retained queue admission");
                    if(stage==4)require(readinessReturns>returnsBefore,"the actual renderer did not take its production readiness early return");
                    if(stage==6)require(ArenaModelManager.getModel(modelLocation)==differentModel&&queueCalls>queueCallsBefore
                                    &&actualQueueModel==differentModel&&queueWorldFrame==UnitMeshRenderer.worldModelFrameSerial(),
                            "actual renderer's current-frame admission did not consume the parsed mismatched bytes");
                }else require(draws>beforeDraws&&ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()),"restored parent/bytes failed to submit the retained trail");
                if(stage==7)require(queueCalls>queueCallsBefore&&actualQueueModel==originalModel&&queueWorldFrame==UnitMeshRenderer.worldModelFrameSerial(),
                        "actual renderer's current-frame admission did not consume the exact restored model");
                capture(stage==4?"readiness-omitted":stage==5?"readiness-restored":stage==6?"different-loaded-bytes":"exact-bytes-restored",unit);
                rememberDraws(unit);next(stage+1);return;
            }
            if(stage==9){
                var owner=SourceLiveUnitModelRegistry.inspect(unit);if(owner==null||owner.ownerGeneration()==baselineOwner)return;
                require(unit.getSourceSwordLightControls().equals(baselineSource),"client model invalidation reconstructed native server slots");
                require(ArenaSwordLightRuntime.constructedTrailCount(unit.getId())==0&&!ArenaSwordLightRuntime.hasRenderableTrail(unit.getId()),
                        "paused new asset owner inherited historical geometry or sampled an old pose");
                require(ArenaSwordLightRuntime.renderedFrameCount()==beforeGlobalDraws,"new paused owner submitted old light vertices");
                capture("fresh-model-epoch-paused",unit);restoreScreen();next(10);return;
            }
            if(stage==11&&draws>beforeDraws&&unit.isSourceSwordLightPlaying()&&ArenaSwordLightRuntime.hasRenderableTrail(unit.getId())){
                var now=unit.getSourceSwordLightControls();require(now.slots().size()==5,"native object bank changed after client reload");
                for(int i=0;i<5;i++)require(now.slots().get(i).sameObject(baselineSource.slots().get(i)),"resource reload invented a native constructor generation");
                var consumed=ArenaSwordLightRuntime.inspectUnitControls(unit.getId());require(consumed.size()==5,"post-reload real attack has no exact constructor cursor");
                for(var value:consumed){var slot=now.slots().stream().filter(s->s.ordinal()==value.ordinal()).findFirst().orElseThrow();
                    require(slot.generation()==value.generation()&&slot.controls().equals(value.consumed()),"post-reload real controls did not reach current geometry");}
                require(SourceLiveUnitModelRegistry.inspect(unit).ownerGeneration()!=baselineOwner,"real model invalidation retained old client owner");
                capture("real-input-after-model-epoch",unit);ArenaRuntimeTests.releasePrimaryAttack();next(12);
            }
        }catch(Throwable error){failure=error.toString();}
    }
    private static void rememberDraws(UnitEntity unit){beforeDraws=ArenaSwordLightRuntime.renderedDrawCount(unit.getId());beforeGlobalDraws=ArenaSwordLightRuntime.renderedFrameCount();}
    private static Map<Integer,ArenaEffect> globalObjects(int actor){
        var values=new TreeMap<Integer,ArenaEffect>();var manager=ArenaEffectManager.getInstance();
        for(var entry:dev.capsulearena.client.MechVfx.obsEffectSnapshot(actor))if(entry.globalScope()){
            var effect=manager.getEffect(entry.id());require(effect!=null,"persistent Global object missing");values.put(entry.id(),effect);
        }return values;
    }
    private static Map<Integer,GlobalControl> globalControls(int actor){
        var values=new TreeMap<Integer,GlobalControl>();globalObjects(actor).forEach((id,e)->{
            var state=e.stateSnapshot();values.put(id,new GlobalControl(e.def.sourcePath,e.getBoneName(),e.getSourceLogicalLifetimeSeconds(),e.getElapsedTime(),
                    state.resets(),state.restores(),e.getEmitters().stream().map(ArenaEmitter::getSourceResetCount).toList()));
        });return values;
    }
    /** Read-only bracketing of each production emitter in the omitted-parent
     * frame. No target-effect selection, size filter, second draw or clear. */
    public static void beforeParticleEmitter(ArenaEffect effect,int emitter){
        if(done||!selected()||(stage!=4&&!(parentPushCase()&&stage==5))||!failure.isEmpty())return;
        try{
            require(beforeEmitter==null,"nested particle attribution");
            require(EMITTER_FRAMES.size()<24,"attribution batch bound exceeded; coverage incomplete");
            pendingEmitter=new JsonObject();pendingEmitter.addProperty("effect",effect.effectId);
            pendingEmitter.addProperty("phase",stage==4?"readiness-omitted":"readiness-restored");
            pendingEmitter.addProperty("entity",effect.entityId);pendingEmitter.addProperty("path",effect.def.sourcePath);
            pendingEmitter.addProperty("bone",effect.getBoneName());pendingEmitter.addProperty("attached",effect.isBoneAttached());
            pendingEmitter.addProperty("resourceOwned",effect.isSourceModelResourceOwned());
            pendingEmitter.addProperty("childRenderAdmitted",effect.isSourceChildRenderAdmitted());
            pendingEmitter.addProperty("sourceQueueEntered",effect.wasSourceRenderQueueEntered());
            pendingEmitter.addProperty("emitter",emitter);pendingEmitter.addProperty("worldFrame",UnitMeshRenderer.worldModelFrameSerial());
            var def=effect.getEmitters().get(emitter).def;
            pendingEmitter.addProperty("type",def.emitterType.name());pendingEmitter.addProperty("texture",def.textureName);
            pendingEmitter.addProperty("mesh",def.meshModelName);pendingEmitter.addProperty("drawStyle",String.valueOf(def.drawStyle));
            pendingEmitter.addProperty("elapsedSeconds",effect.getElapsedTime());pendingEmitter.addProperty("opacity",effect.getSourceOpacity());
            beforeEmitter=readFramebuffer();
        }catch(Throwable error){failure="particle attribution before: "+error;}
    }
    public static void afterParticleEmitter(){
        if(beforeEmitter==null)return;
        com.mojang.blaze3d.platform.NativeImage after=null;
        try{
            after=readFramebuffer();require(beforeEmitter.getWidth()==after.getWidth()&&beforeEmitter.getHeight()==after.getHeight(),"framebuffer dimensions changed inside emitter");
            int changed=0,minX=after.getWidth(),minY=after.getHeight(),maxX=-1,maxY=-1;
            for(int y=0;y<after.getHeight();y++)for(int x=0;x<after.getWidth();x++)
                if(beforeEmitter.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y)){changed++;minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);}
            pendingEmitter.addProperty("changedPixels",changed);
            pendingEmitter.add("changedBounds",GSON.toJsonTree(new int[]{minX,minY,maxX,maxY}));
            pendingEmitter.addProperty("shader",com.mojang.blaze3d.systems.RenderSystem.getShader()==null?"null":com.mojang.blaze3d.systems.RenderSystem.getShader().getName());
            pendingEmitter.addProperty("shaderTexture0",com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(0));
            pendingEmitter.addProperty("cull",org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE));
            pendingEmitter.addProperty("depthTest",org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST));
            pendingEmitter.addProperty("depthWrite",org.lwjgl.opengl.GL11.glGetBoolean(org.lwjgl.opengl.GL11.GL_DEPTH_WRITEMASK));
            var before=beforeEmitter;beforeEmitter=null;pendingEmitter.addProperty("beforeFile",submitAttribution(before));
            var afterOwned=after;after=null;pendingEmitter.addProperty("afterFile",submitAttribution(afterOwned));
            EMITTER_FRAMES.add(pendingEmitter);
        }catch(Throwable error){if(failure.isEmpty())failure="particle attribution after: "+error;}
        finally{if(beforeEmitter!=null){beforeEmitter.close();beforeEmitter=null;}if(after!=null)after.close();pendingEmitter=null;}
    }
    private static String submitAttribution(com.mojang.blaze3d.platform.NativeImage image){
        String name=String.format(Locale.ROOT,"%05d.png",submissionArchive.snapshot().submitted());
        require(submissionArchive.submit(image,(long)image.getWidth()*image.getHeight()*4,
                frame->SUBMISSION_ENCODED.put(frame.file(),frame)),"bounded attribution archive refused image");return name;
    }
    /** Screenshot's temporary texture/FBO/packing bindings are restored even
     * on failure. Observing an emitter must not change the following draw. */
    private static com.mojang.blaze3d.platform.NativeImage readFramebuffer(){
        int active=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        int texture=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        int read=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] packNames={org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT,org.lwjgl.opengl.GL11.GL_PACK_ROW_LENGTH,
                org.lwjgl.opengl.GL11.GL_PACK_SKIP_ROWS,org.lwjgl.opengl.GL11.GL_PACK_SKIP_PIXELS,
                org.lwjgl.opengl.GL12.GL_PACK_IMAGE_HEIGHT,org.lwjgl.opengl.GL12.GL_PACK_SKIP_IMAGES,
                org.lwjgl.opengl.GL11.GL_PACK_SWAP_BYTES,org.lwjgl.opengl.GL11.GL_PACK_LSB_FIRST};
        int[] packs=new int[packNames.length];for(int i=0;i<packNames.length;i++)packs[i]=org.lwjgl.opengl.GL11.glGetInteger(packNames[i]);
        try{return net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
        finally{com.mojang.blaze3d.systems.RenderSystem.activeTexture(active);com.mojang.blaze3d.systems.RenderSystem.bindTexture(texture);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,read);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,draw);
            for(int i=0;i<packNames.length;i++)org.lwjgl.opengl.GL11.glPixelStorei(packNames[i],packs[i]);}
    }
    private static void restoreMetadata(){if(metadataOverridden){savedMetadataOwner.getEntityData().set(sourceIdsKey,savedSourceIds);metadataOverridden=false;}}
    private static void restoreCachedModel(){if(cacheOverridden){modelCache.put(modelLocation,originalModel);cacheOverridden=false;}}
    private static void restoreScreen(){var mc=Minecraft.getInstance();if(ownedPauseScreen!=null){
        require(mc.screen==ownedPauseScreen||mc.screen==previousScreen,"pause screen ownership changed before cleanup");
        if(mc.screen==ownedPauseScreen)mc.setScreen(previousScreen);
        require(mc.screen==previousScreen,"native screen restoration failed");
    }ownedPauseScreen=previousScreen=null;}
    @SuppressWarnings("unchecked")
    private static void prepareDifferentModel(UnitEntity unit)throws Exception{
        modelLocation=unit.getUnitDefinition().getModelLocation();originalModel=ArenaModelManager.getModel(modelLocation);
        var field=ArenaModelManager.class.getDeclaredField("CACHE");field.setAccessible(true);modelCache=(Map<ResourceLocation,BakedArenaModel>)field.get(null);
        String id=unit.getUnitDefinition().getModelId();byte[] bytes=null;
        var packed=dev.capsulearena.content.ModelInputs.fromPacks("models/"+id+".mod",id+".mod");
        if(packed==null)try(var input=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod")){
            require(input!=null,"packaged model absent");bytes=input.readAllBytes();}
        var originalIdentity=packed!=null?new dev.capsulearena.data.SourceAssetIdentity(modelLocation.toString(),packed.sourceSha256(),ArenaModelManager.cacheGeneration())
                :dev.capsulearena.data.SourceAssetIdentity.parsedBytes(modelLocation.toString(),bytes,ArenaModelManager.cacheGeneration());
        require(originalModel.loadedAssetIdentity()!=null&&originalIdentity.sha256().equals(originalModel.loadedAssetIdentity().sha256()),"fixture bytes differ from actual original asset");
        // Explicit synthetic condition: a valid parsed carrier with one ignored
        // trailing byte. The body/nodes are unchanged but the loaded bytes differ.
        // From packs: the same materialised body under a different loaded digest.
        differentModel=packed!=null?bakeDifferentFixture(packed,modelLocation.toString(),ArenaModelManager.cacheGeneration())
                :bakeDifferentFixture(bytes,id,modelLocation.toString(),ArenaModelManager.cacheGeneration());
        require(!differentModel.loadedAssetIdentity().sha256().equals(originalIdentity.sha256()),"different parsed bytes have the same digest");
        for(String node:unit.getUnitDefinition().getSourceSwordLightConstructorNodes())require(differentModel.hasSourceNodeExact(node),"fixture changed node membership");
    }
    static BakedArenaModel bakeDifferentFixture(dev.capsulearena.content.ContentPacks.MaterializedModel packed,String resource,long generation)throws Exception{
        var identity=dev.capsulearena.data.SourceAssetIdentity.parsedBytes(resource,(packed.sourceSha256()+"+0x5e").getBytes(java.nio.charset.StandardCharsets.US_ASCII),generation);
        var constructor=BakedArenaModel.class.getDeclaredConstructor(ZoaModFile.class,dev.capsulearena.animation.obs.ObsDataStore.class,dev.capsulearena.data.SourceAssetIdentity.class);
        constructor.setAccessible(true);return constructor.newInstance(packed.geometry(),packed.obs(),identity);
    }
    /** Shared with the no-world parser/fixture check, not a renderer override. */
    static BakedArenaModel bakeDifferentFixture(byte[] bytes,String id,String resource,long generation)throws Exception{
        byte[] different=Arrays.copyOf(bytes,bytes.length+1);different[bytes.length]=0x5e;
        var parsed=ZoaModParser.parse(different,id+".mod");
        var obs=dev.capsulearena.animation.obs.ObsDataStore.parse(different,parsed.getKudizOffset());
        var identity=dev.capsulearena.data.SourceAssetIdentity.parsedBytes(resource,different,generation);
        var constructor=BakedArenaModel.class.getDeclaredConstructor(ZoaModFile.class,dev.capsulearena.animation.obs.ObsDataStore.class,dev.capsulearena.data.SourceAssetIdentity.class);
        constructor.setAccessible(true);return constructor.newInstance(parsed,obs,identity);
    }
    @SuppressWarnings("unchecked")
    private static Map<Integer,Geometry> geometry(int id)throws Exception{
        var field=ArenaSwordLightRuntime.class.getDeclaredField("TRAILS");field.setAccessible(true);
        var all=(Map<Integer,Map<String,Object>>)field.get(null);var result=new TreeMap<Integer,Geometry>();
        for(var trail:all.getOrDefault(id,Map.of()).values()){
            var slotField=trail.getClass().getDeclaredField("unitSlot");slotField.setAccessible(true);
            var slot=(SourceSwordLightSlots.Slot)slotField.get(trail);if(slot==null)continue;
            var geometryField=trail.getClass().getDeclaredField("geometry");geometryField.setAccessible(true);
            var value=(SourceSwordLightGeometry)geometryField.get(trail);var pairs=new ArrayList<SourceSwordLightGeometry.Pair>();
            for(int i=0;i<value.pairCount();i++)pairs.add(value.pair(i));
            result.put(slot.ordinal(),new Geometry(value.active(),value.controlCount(),value.tailVertexCount(),List.copyOf(pairs)));
        }
        return Map.copyOf(result);
    }
    private static void capture(String phase,UnitEntity unit)throws Exception{
        var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("actor",unit.getUUID().toString());
        row.addProperty("gameTick",unit.level().getGameTime());row.addProperty("paused",Minecraft.getInstance().isPaused());
        row.addProperty("worldFrame",UnitMeshRenderer.worldModelFrameSerial());
        var actualGeometry=new TreeMap<>(geometry(unit.getId()));
        row.addProperty("geometrySha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(GSON.toJson(actualGeometry).getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        row.addProperty("unitDraws",ArenaSwordLightRuntime.renderedDrawCount(unit.getId()));row.addProperty("allLightDraws",ArenaSwordLightRuntime.renderedFrameCount());
        row.addProperty("readinessReturns",readinessReturns);row.add("source",GSON.toJsonTree(unit.getSourceSwordLightControls()));
        row.addProperty("entityId",unit.getId());row.add("streakSubmissions",ArenaStreakSubmissionTrace.frame());
        if(parentPushCase()){
            row.add("globalControls",GSON.toJsonTree(globalControls(unit.getId())));var admissions=new JsonObject();
            globalObjects(unit.getId()).forEach((id,e)->admissions.addProperty(Integer.toString(id),e.wasSourceParentPushAdmitted()));
            row.add("globalParentPush",admissions);
        }
        row.add("streakRetention",ArenaStreakSubmissionTrace.retention());
        require(ArenaStreakSubmissionTrace.retention().getAsJsonObject().get("discarded").getAsInt()==0,"actual submission attribution overflow");
        row.addProperty("actualQueueCalls",queueCalls);row.addProperty("actualQueueWorldFrame",queueWorldFrame);
        row.add("actualQueueModel",GSON.toJsonTree(actualQueueModel==null?null:actualQueueModel.loadedAssetIdentity()));
        row.add("consumed",GSON.toJsonTree(ArenaSwordLightRuntime.inspectUnitControls(unit.getId())));
        row.add("owner",GSON.toJsonTree(SourceLiveUnitModelRegistry.inspect(unit)));
        row.add("loadedModel",GSON.toJsonTree(ArenaModelManager.getModel(unit.getUnitDefinition().getModelLocation()).loadedAssetIdentity()));
        String name=String.format(Locale.ROOT,"%05d.png",FRAMES.size());var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
        row.addProperty("file",name);row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
        require(archive.submit(image,(long)image.getWidth()*image.getHeight()*4,frame->ENCODED.put(frame.file(),frame)),"bounded admission archive refused image");FRAMES.add(row);
    }
    private static Integer finish(){
        done=true;cleanup();if(archive!=null)return null;return seal();
    }
    private static void closeArchive(){
        if(archive!=null&&!archive.snapshot().admissionClosed())archiveDrain=archive.finish(()->0);
        if(submissionArchive!=null&&!submissionArchive.snapshot().admissionClosed())submissionDrain=submissionArchive.finish(()->0);
        if(!done&&archive!=null&&!archive.terminated())throw new IllegalStateException("abnormal reset must await the archive drain fence");
        if(!done&&submissionArchive!=null&&!submissionArchive.terminated())throw new IllegalStateException("abnormal reset must await attribution archive drain fence");
    }
    private static Integer seal(){
        try{
            require(ArenaSwordLightServerEvidence.failure().isEmpty(),"server observer failed: "+ArenaSwordLightServerEvidence.failure());
            require(FRAMES.stream().map(row->row.get("phase").getAsString()).toList().equals(List.of(
                    "natural-attack","paused-baseline","readiness-omitted","readiness-restored","different-loaded-bytes",
                    "exact-bytes-restored","fresh-model-epoch-paused","real-input-after-model-epoch")),"admission phase coverage incomplete");
            if(archive!=null){var state=archive.snapshot();require(state.failure().isBlank()&&state.pending()==0&&state.written()==FRAMES.size()&&ENCODED.size()==FRAMES.size(),"incomplete admission archive");
                for(var row:FRAMES){var frame=ENCODED.get(row.get("file").getAsString());require(frame!=null,"frame missing");row.addProperty("sha256",frame.sha256());}
            }
            if(submissionArchive!=null){var state=submissionArchive.snapshot();
                require(state.failure().isBlank()&&state.pending()==0&&state.written()==2*EMITTER_FRAMES.size()&&SUBMISSION_ENCODED.size()==state.written(),"incomplete emitter attribution archive");
                for(var row:EMITTER_FRAMES){row.addProperty("beforeSha256",SUBMISSION_ENCODED.get(row.get("beforeFile").getAsString()).sha256());
                    row.addProperty("afterSha256",SUBMISSION_ENCODED.get(row.get("afterFile").getAsString()).sha256());}
            }
            for(var row:FRAMES){var view=GSON.fromJson(row.get("source"),SourceSwordLightSlots.View.class);
                var actual=ArenaSwordLightServerEvidence.matching(UUID.fromString(row.get("actor").getAsString()),generation,view);
                require(actual!=null,"frame's client view has no matching actual server owner AND wire observation");row.add("server",GSON.toJsonTree(actual));}
        }catch(Throwable error){if(failure.isEmpty())failure=error.toString();}
        try{
            Files.createDirectories(output);var result=new JsonObject();result.addProperty("scenario",System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));result.addProperty("passed",failure.isEmpty());
            result.addProperty("failure",failure);result.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            result.addProperty("scope","real input/renderer; native pause isolates current-frame admission; client-only readiness metadata and parsed trailing-byte cache fixture restored; actual model cache invalidation and real input recovery; no original pixel/timer parity");
            result.add("frames",GSON.toJsonTree(FRAMES));result.add("serverSamples",GSON.toJsonTree(ArenaSwordLightServerEvidence.samples()));
            result.add("emitterFrames",GSON.toJsonTree(EMITTER_FRAMES));
            if(submissionArchive!=null)result.add("submissionArchive",GSON.toJsonTree(submissionArchive.snapshot()));
            if(archive!=null)result.add("archive",GSON.toJsonTree(archive.snapshot()));
            var path=output.resolve("receipt.json");Files.writeString(path,GSON.toJson(result)+"\n");artifact(path,"actual-sword-light-admission-trace");
            if(archive!=null&&Files.isRegularFile(output.resolve("frames.zip")))artifact(output.resolve("frames.zip"),"actual-sword-light-admission-framebuffer");
            if(submissionArchive!=null&&Files.isRegularFile(output.resolve("submission-frames.zip")))artifact(output.resolve("submission-frames.zip"),"actual-sword-light-admission-submission-framebuffer");
        }catch(Exception error){throw new IllegalStateException("admission evidence persistence",error);}
        return failure.isEmpty()?0:1;
    }
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
}
