package dev.capsulearena.client.renderer;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationBindingCache;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.AnimationMixer;
import dev.capsulearena.client.animation.AnimationState;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.animation.SourceHardpointTransform;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.render.ArenaVertexEmitter;
import dev.capsulearena.client.render.SourceModelMaterialAlpha;
import dev.capsulearena.client.compat.ShaderPackCompat;
import dev.capsulearena.client.compat.ShaderPackModelEmission;
import dev.capsulearena.animation.obs.ObsAnimationBinding;
import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceModelRootOpacityRuntime;
import dev.capsulearena.combat.SourceModelDistanceOpacityRuntime;
import dev.capsulearena.combat.SourceStealthRuntime;
import dev.capsulearena.combat.SourceStealthVisualRuntime;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceMovementAnimationRate;
import dev.capsulearena.movement.SourceGaugeRuntime;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import dev.capsulearena.client.MechVfx;
import dev.capsulearena.vfx.ArenaEffectManager;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Custom {@link EntityRenderer} that renders original .mod triangle mesh models
 * with per-bone skeletal animation from .ani files.
 * <p>
 * <h3>Rendering pipeline</h3>
 * <ol>
 *   <li>Resolve the correct .mod model and .ani animation for the entity's current state</li>
 *   <li>Update the {@link AnimationMixer} with frame-rate-independent delta time</li>
 *   <li>Sample the current pose ({@link SkeletonPose}) from the mixer</li>
 *   <li>Apply the pose to the model via {@link AnimationBinding} (direct application model:
 *       .ani world TMs used as-is, no retargeting)</li>
 *   <li>For each mesh bone: transform bone-local vertices by the animated world TM,
 *       convert DX row-vector coordinates to GL (negate Z), and emit quads</li>
 * </ol>
 * <p>
 * <h3>QUADS mode vertex submission</h3>
 * Minecraft's entitySolid RenderType uses GL QUADS mode, but original meshes are triangles.
 * Each triangle is submitted as a degenerate quad: vertices (v0, v1, v2, v2), where the
 * duplicated 4th vertex collapses one edge to zero length, rendering as a triangle.
 * <p>
 * <h3>Coordinate system conversion</h3>
 * original uses DirectX left-handed coordinates (Z into screen); Minecraft/GL uses right-handed
 * (Z out of screen). The conversion is a Z-negate on all positions and normals. This also
 * flips triangle winding, which is pre-compensated at .mod bake time by swapping indices
 * 1 and 2 in {@link BakedArenaModel}.
 * <p>
 * Animation state is driven by a state machine that maps entity movement states to the
 * correct animation slots (idle, directional walk, boost phases, jump phases, attack, etc.).
 */
public class UnitMeshRenderer extends EntityRenderer<UnitEntity> {
    private static final java.util.concurrent.atomic.AtomicLong RENDERER_INSTANCE_IDS=new java.util.concurrent.atomic.AtomicLong();
    private final long rendererInstanceId=RENDERER_INSTANCE_IDS.incrementAndGet();

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Default movement/reaction blend in seconds. Ordinary RangeInit's
     * separately recovered .01 second admission is selected below.
     */
    static final float CROSSFADE_DURATION = 0.1f;

    /** Texture returned only for the EntityRenderer API when a unit definition is absent. */
    private static final ResourceLocation MISSING_UNIT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), ("textures/"+ContentIdentity.root()+"/missing.png"));

    // Actual model state is owned by SourceLiveUnitModelRegistry, not this renderer.
    private static long worldRenderFrame;
    private static boolean inWorldRender;
    private static dev.capsulearena.client.animation.SourceModelFrameClock.Frame hostModelFrame;
    public static void beginWorldRender(float gameDeltaTicks,boolean paused,boolean frozen){
        if(inWorldRender)throw new IllegalStateException("nested model world-frame scope");
        dev.capsulearena.vfx.ArenaSwordLightRuntime.beginWorldRenderAdmission();
        dev.capsulearena.vfx.ArenaEffectManager.getInstance().beginSourceParentPushFrame();
        var frame=new dev.capsulearena.client.animation.SourceModelFrameClock.Frame(
                Minecraft.getInstance().level,worldRenderFrame+1,gameDeltaTicks,paused,frozen);
        dev.capsulearena.client.SourceReactionClientRuntime.beginWorldLogicalFrame(frame.serial(),gameDeltaTicks,paused);
        worldRenderFrame++;hostModelFrame=frame;inWorldRender=true;
        dev.capsulearena.vfx.ArenaSwordLightRuntime.beginFunnelLogicalFrame(frame);
    }
    public static void endWorldRender(){ShaderPackModelEmission.clear();hostModelFrame=null;inWorldRender=false;}

    /** The local unit's normal MODEL opportunity can outlive its mesh visibility.
     * Finish that opportunity using the same owner/clock and authored OBS rows. */
    public static void advanceUnrenderedLocalReaction(float partialTick) {
        var mc = Minecraft.getInstance();
        if (!inWorldRender || hostModelFrame.paused() || mc.player == null
                || !(mc.player.getVehicle() instanceof UnitEntity actor)
                || !actor.isSourceReactionMovementLocked() || actor.getSourceReactionProfile() == null
                || dev.capsulearena.client.render.SourceCinematicVictimReactions.active(actor) != null
                || !SourceLiveUnitModelRegistry.canRender(actor)) return;
        var state = SourceLiveUnitModelRegistry.peek(actor);
        if (state != null && state.lastWorldRenderFrame == worldRenderFrame) return;
        if (mc.getEntityRenderDispatcher().getRenderer(actor) instanceof UnitMeshRenderer renderer) {
            float yaw = net.minecraft.util.Mth.rotLerp(partialTick, actor.yRotO, actor.getYRot());
            renderer.renderInternal(actor, yaw, partialTick, null);
        }
    }

    public static long worldModelFrameSerial(){return hostModelFrame==null?-1:hostModelFrame.serial();}
    public static dev.capsulearena.client.animation.SourceModelFrameClock.Frame currentWorldModelFrame(){return hostModelFrame;}
    /** Read-only frame identity after the scope closes; not another clock. */
    public static long latestWorldModelFrameSerial(){return worldRenderFrame;}
    /** Read-only diagnostic of the separate age-based opacity adapter. This
     * never allocates an owner or advances either opacity channel. */
    public static long modelOpacitySourceIndex(UnitEntity entity){
        var state=SourceLiveUnitModelRegistry.peek(entity);
        return state==null?-1:state.lastStealthSourceUpdate;
    }
    /** Read-only retained writers, not a second clock or pose evaluator. */
    public record ModelMutationProbe(long epoch,long obsEpoch,boolean needsInit,String animation,String slot,
            int mainFrameBits,int movementFrameBits,int previousObsBits,int previousMovementBits,
            int transitionElapsedBits,int movementBlendBits,int actionSequence,int playbackSequence,int reactionSequence,
            long transformStart,long formSequence,long playbackCommands,long movementCommands,long nodeRevisions,
            long hurtUpdate,long stealthUpdate,dev.capsulearena.client.render.SourceModelFadeState.Snapshot fade,
            dev.capsulearena.client.render.SourceSkillMaterialState.Snapshot skillMaterials,
            java.util.Map<String,dev.capsulearena.vfx.SourceWeaponVisibility.Mask> visibility){}
    public static ModelMutationProbe modelMutationProbe(UnitEntity actor){
        var state=SourceLiveUnitModelRegistry.peek(actor);if(state==null)return null;
        var entry=state.formAppearance.get(state.lastUnitId);
        return new ModelMutationProbe(state.playbackEpoch,state.obsPlaybackEpoch,state.needsInit,
                state.currentAnimLoc==null?"":state.currentAnimLoc.toString(),state.currentSlot==null?"":state.currentSlot.getId(),
                Float.floatToRawIntBits(state.mixer.getPrimary().getCurrentFrame()),Float.floatToRawIntBits(state.sourceMovementClock.getCurrentFrame()),
                Float.floatToRawIntBits(state.obsPreviousAdvanceFrame),Float.floatToRawIntBits(state.sourceMovementObsPreviousAdvanceFrame),
                Float.floatToRawIntBits(state.sourceTransitionElapsedSeconds),Float.floatToRawIntBits(state.sourceMovementBlendSeconds),
                state.lastCombatActionSequence,state.lastCombatPlaybackSequence,state.lastSourceReactionSequence,
                state.lastTransformStartTick,state.lastFormPresentationSequence,entry==null?-1:entry.playback().snapshot().commands(),
                state.sourceMovementPlayback.snapshot().commands(),entry==null?-1:entry.nodes().revisions(),
                state.lastHurtOpacitySourceUpdate,state.lastStealthSourceUpdate,entry==null?null:entry.fade().snapshot(),
                state.skillMaterials.snapshot(),state.weaponVisibility.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                        java.util.Map.Entry::getKey,e->e.getValue().snapshot())));
    }
    public record ModelFrameClockProbe(long modelInstance,long hostFrame,long modelUpdateSerial,
            String status,float hostDeltaTicks,float consumedTicks,long duplicateDraws,boolean worldFrozen,boolean entityFrozen,long nodeHistoryRevisions,
            boolean logicalBank,String bankRejection,long logicalPassCount,String logicalStatus,Integer logicalBits){}
    public static ModelFrameClockProbe modelFrameClockProbe(UnitEntity entity){
        var state=SourceLiveUnitModelRegistry.peek(entity);var entry=state==null?null:state.formAppearance.get(state.lastUnitId);
        var receipt=entry==null?null:entry.frameClock().lastReceipt();if(receipt==null)return null;
        return new ModelFrameClockProbe(entry.id(),receipt.frame().serial(),receipt.modelUpdateSerial(),receipt.status().name(),
                receipt.frame().gameDeltaTicks(),receipt.deltaTicks(),entry.frameClock().duplicateDraws(),receipt.frame().frozen(),receipt.entityFrozen(),entry.nodes().revisions(),
                entry.ordinaryBank()!=null&&entry.ordinaryBank().eligible(),entry.ordinaryBank()==null?"not-prepared":entry.ordinaryBank().rejection(),
                entry.ordinaryBank()==null?0:entry.ordinaryBank().passes(),receipt.logicalFrame()==null?"legacy":receipt.logicalFrame().status().name(),
                receipt.logicalFrame()==null?null:receipt.logicalFrame().logicalBits());
    }
    private static final Map<Integer, AnimationSlot> LAST_RENDERED_ANIMATION_SLOT =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_ANIMATION_RATE =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_ANIMATION_FRAME =
            new ConcurrentHashMap<>();
    private static final Map<Integer, ResourceLocation> LAST_RENDERED_ANIMATION =
            new ConcurrentHashMap<>();
    private static final Map<Integer, ResourceLocation> LAST_RENDERED_MODEL =
            new ConcurrentHashMap<>();
    private static final Map<Integer, String> LAST_RESOLVED_BODY_UNIT =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_TRANSITION_WEIGHT =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Long> SOURCE_TRANSITION_FRAME_COUNT =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_STEALTH_ALPHA =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_PHASE_EVADE_ALPHA =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_STEALTH_TARGET_ALPHA =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_HURT_OPACITY_368 =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_DISTANCE_OPACITY_EC =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAST_RENDERED_MODEL_OPACITY =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> SHIELD_CRASH_EFFECT_COUNT =
            new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> LAST_SHIELD_CRASH_EFFECT_ID =
            new ConcurrentHashMap<>();

    public static boolean isInWorldRender() { return inWorldRender; }
    public static int shieldCrashEffectCount(int entityId) { return SHIELD_CRASH_EFFECT_COUNT.getOrDefault(entityId, 0); }
    public static int lastShieldCrashEffectId(int entityId) { return LAST_SHIELD_CRASH_EFFECT_ID.getOrDefault(entityId, -1); }

    /** Bare-metal telemetry for the animation slot actually bound by render(). */
    public static AnimationSlot lastRenderedAnimationSlot(int entityId) {
        return LAST_RENDERED_ANIMATION_SLOT.get(entityId);
    }

    /** Bare-metal telemetry for the source movement play rate bound by render(). */
    public static float lastRenderedAnimationRate(int entityId) {
        return LAST_RENDERED_ANIMATION_RATE.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for the integrated source frame after PLAYRATE. */
    public static float lastRenderedAnimationFrame(int entityId) {
        return LAST_RENDERED_ANIMATION_FRAME.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for the exact source ANI selected by render(). */
    public static ResourceLocation lastRenderedAnimation(int entityId) {
        return LAST_RENDERED_ANIMATION.get(entityId);
    }

    /** Actual production renderer model resource bound for the last draw. */
    public static ResourceLocation lastRenderedModel(int entityId) {
        return LAST_RENDERED_MODEL.get(entityId);
    }

    public static String lastResolvedBodyUnit(int entityId) {
        return LAST_RESOLVED_BODY_UNIT.get(entityId);
    }

    public record ObsDispatchProbe(String carrier, String action,
                                   ResourceLocation animation, ObsAnimationData data) {}
    public record HeadingProbe(float previous, float current, float drawn, float partialTick,
                               boolean sourceMouseOwned, float sourceYawRadians,
                               long sourceInputUpdate, long drawSequence) {}
    public record ActionDrawProbe(int sequence, AttackState state, long draws,
                                  long unexpectedSwapDraws, long rewinds,
                                  AnimationSlot firstSlot, ResourceLocation firstAnimation,
                                  ResourceLocation animation, float frame,
                                  long renderTick, int direction, dev.capsulearena.movement.MovementState movement,
                                  int activeSlot, String sourceAction,dev.capsulearena.client.animation.SourceAniCurveInputs.Provenance curveInput) {}
    public record RangedPreparationClockProbe(int sequence,int sourceUpdates,double drawSourceUpdates,float frame,float rate){}
    public record SingleActionClockProbe(long renderTick, int sequence, String animation, int replicatedUpdates,
            float partialTick, double drawSourceUpdates, float sampledFrame, float actualFrame,
            float rate, boolean retainedPredictionLead, float blendSeconds, boolean blendActiveAtAdvance) { }
    public record LoadedAnimationAssetsProbe(dev.capsulearena.data.SourceAssetIdentity model,
            dev.capsulearena.data.SourceAssetIdentity animation, long modelGeneration,
            long animationGeneration, long definitionsGeneration, long retainedDefinitionsGeneration, int parkedModels,
            ResourceLocation animationLocation, boolean initialized,
            dev.capsulearena.client.model.SourceModelInputs.Provenance modelRigInput) { }
    /** Read-only: the actual objects consumed by the visible model, not a
     * second getClip/getModel that could conceal a stale retained mixer. */
    public static LoadedAnimationAssetsProbe loadedAnimationAssets(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            if (state != null) {
                var model = state.materialsModel; var clip = state.mixer.getPrimary().getClip();
                return new LoadedAnimationAssetsProbe(model == null ? null : model.loadedAssetIdentity(),
                        clip == null ? null : clip.loadedAssetIdentity(), ArenaModelManager.cacheGeneration(),
                        ArenaAnimationManager.cacheGeneration(), UnitRegistry.contentGeneration(),
                        state.assetEpoch.definitions(), state.formAppearance.size(), state.currentAnimLoc, state.globalObsProcessed,
                        model==null?null:model.rigInput());
            }
        }
        return null;
    }
    public enum ModelControlStatus { EXACT_ACTIVE,EXACT_PARKED,MODEL_NOT_LOADED,WRONG_STORE,MISSING_VISIBILITY }
    /** Current exact form control state, NOT a historical pose receipt. The
     * asset/store references identify owners; immutable mask/rate values do not
     * expose mutable renderer tables. No resolve/load/default initialization. */
    public record SourceModelControlReceipt(ModelControlStatus status,String form,long ownerGeneration,long modelInstance,
            BakedArenaModel asset,ObsDataStore store,boolean initialized,
            dev.capsulearena.client.render.SourceModelPlaybackState.Snapshot playback,
            dev.capsulearena.vfx.SourceWeaponVisibility.Mask visibility,String literalNode,boolean nodeRequested,int exactNodeIndex){}
    public static SourceModelControlReceipt inspectSourceModelControls(UnitEntity entity,String form,
            ObsDataStore store,String literalNode){
        var state=SourceLiveUnitModelRegistry.peek(entity);var entry=state==null?null:state.formAppearance.get(form);
        if(entry==null||!(entry.asset() instanceof BakedArenaModel asset))return new SourceModelControlReceipt(
                ModelControlStatus.MODEL_NOT_LOADED,form,state==null?0:state.ownerGeneration,0,null,store,false,null,null,literalNode,literalNode!=null,-1);
        if(asset.getObsDataStore()!=store)return new SourceModelControlReceipt(ModelControlStatus.WRONG_STORE,form,state.ownerGeneration,
                entry.id(),asset,store,entry.initialized(),null,null,literalNode,literalNode!=null,-1);
        var definition=UnitRegistry.getUnit(form);
        var visibility=definition==null?null:state.weaponVisibility.get(form+"/"+definition.getModelLocation());
        var mask=visibility==null?null:visibility.snapshot();
        if(mask!=null)mask=new dev.capsulearena.vfx.SourceWeaponVisibility.Mask(java.util.Set.copyOf(mask.hiddenNodes()),
                java.util.Set.copyOf(mask.hiddenAttachedChildren()));
        int nodeIndex=literalNode==null?-1:asset.getAllBones().indexOf(asset.getSourceNodeByExactName(literalNode));
        ModelControlStatus status=mask==null?ModelControlStatus.MISSING_VISIBILITY
                :form.equals(state.lastUnitId)?ModelControlStatus.EXACT_ACTIVE:ModelControlStatus.EXACT_PARKED;
        return new SourceModelControlReceipt(status,form,state.ownerGeneration,entry.id(),asset,store,entry.initialized(),
                entry.playback().snapshot(),mask,literalNode,literalNode!=null,nodeIndex);
    }
    public static SingleActionClockProbe singleActionClock(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastSingleActionClock;
        }
        return null;
    }
    public static dev.capsulearena.combat.SourceLoadedActionBinding.Disposition loadedActionDisposition(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null || state.loadedActionBinding == null ? null : state.loadedActionBinding.disposition();
        }
        return null;
    }

    /** Called before allocating model resources/Global, including parked forms.
     * Invalidation after allocation would destroy the newly prepared effects. */
    public static void prepareModelAssetEpoch(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer)
            renderer.getOrCreateAnimState(entity);
    }
    /** Read-only actual draw consumer, distinct from latest gameplay authority. */
    public static dev.capsulearena.movement.SourceJumpAuthoritySnapshot jumpDrawAuthority(UnitEntity entity){
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);return state==null?null:state.jumpDrawSnapshot;
        }
        return null;
    }
    public static RangedPreparationClockProbe rangedPreparationClock(UnitEntity entity){
        if(!"sp_ranged_combo".equals(entity.getCombatAnimationToken()))return null;
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);
            if(state!=null)return new RangedPreparationClockProbe(state.lastCombatActionSequence,entity.getOwnerAxisActionSourceUpdate(),
                    state.rangedPreparationDrawSourceUpdates,state.mixer.getPrimary().getCurrentFrame(),state.mixer.getPrimary().getSpeed());
        }return null;
    }

    /** OBS bridge writes only the owning live model's original table. */
    public static void applyObsMaterial(UnitEntity entity,int index,int channel,
                                       float r,float g,float b,float a,float power) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                instanceof UnitMeshRenderer renderer) {
            SourceLiveUnitModelState state=SourceLiveUnitModelRegistry.peek(entity);
            if(state!=null&&state.materials!=null)
                state.materials.write(index,channel,new dev.capsulearena.client.render.SourceModelMaterialState.Colour(r,g,b,a),power);
        }
    }

    /** Immutable original/draw samples from the actual live renderer instance. */
    public static dev.capsulearena.client.render.SourceModelMaterialState.Material materialSnapshot(
            UnitEntity entity,int index,boolean drawn) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                instanceof UnitMeshRenderer renderer) {
            SourceLiveUnitModelState state=SourceLiveUnitModelRegistry.peek(entity);
            if(state!=null&&state.materials!=null&&index>=0&&index<state.materials.size())
                return drawn?state.materials.draw(index):state.materials.original(index);
        }
        return null;
    }
    public static List<dev.capsulearena.client.render.SourceModelAppearanceBank.Snapshot> modelAppearanceSnapshot(
            UnitEntity entity, int materialIndex) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            if (state != null) return state.formAppearance.snapshot(materialIndex);
        }
        return List.of();
    }
    /** Source model identity, not the entity's next form or a second alpha layer. */
    public static boolean applyObsModelFade(UnitEntity entity,float start,float target,float delta,
            ObsDataStore store,String modelOwner,String action,int sourceFrame) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer)) return false;
        var state=renderer.getOrCreateAnimState(entity);
        String prefix="unit-form:";
        if(modelOwner==null||!modelOwner.startsWith(prefix))return false;
        var bank=state.formAppearance.get(modelOwner.substring(prefix.length()));
        if(bank==null||!(bank.asset() instanceof BakedArenaModel asset)||asset.getObsDataStore()!=store)return false;
        var before=bank.fade().snapshot();bank.fade().program(start,target,delta);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaModelFadeClientTest.observeSourceFade(entity,
                modelOwner.substring(prefix.length()),action,sourceFrame,start,target,delta,before,bank.fade().snapshot());
        return true; // unconstructed auxiliary carriers remain explicitly unclaimed
    }
    public static dev.capsulearena.client.render.SourceModelFadeState.Snapshot modelFadeSnapshot(UnitEntity entity,String form) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);var bank=state==null?null:state.formAppearance.get(form);
            if(bank!=null)return bank.fade().snapshot();
        }return null;
    }
    public static dev.capsulearena.client.animation.SourceModelFloorAnchor.Reference modelFloorAnchorSnapshot(UnitEntity entity) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);return state==null?null:state.floorAnchor;
        }return null;
    }
    public record FloorAnchorProbe(long rendererInstanceId,dev.capsulearena.client.animation.SourceModelFloorAnchor.Reference reference,
            int calculations,float livePoseMinimumY,String liveAnimation,float liveSourceFrame) { }
    public static FloorAnchorProbe modelFloorAnchorProbe(UnitEntity entity) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);
            if(state!=null&&state.floorAnchor!=null&&state.binding!=null){
                var primary=state.mixer.getPrimary();return new FloorAnchorProbe(renderer.rendererInstanceId,state.floorAnchor,state.floorAnchorCalculations,
                        dev.capsulearena.client.animation.SourceModelFloorAnchor.measure(state.binding.getModel(),state.binding),
                        primary.getClip()==null?"":primary.getClip().getFilename(),primary.getCurrentFrame());
            }
        }return null;
    }
    public record AnimationLayerProbe(boolean active,String primaryAnimation,float primaryFrame,
            String secondaryAnimation,float secondaryFrame,int primaryNodes,int secondaryNodes,
            float primaryBlend,float secondaryBlend) { }
    public static AnimationLayerProbe animationLayerProbe(UnitEntity entity){
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var s=SourceLiveUnitModelRegistry.peek(entity);if(s==null)return null;
            var upper=s.mixer.getPrimary();var lower=s.sourceMovementClock;int yes=0,no=0;
            if(s.sourcePartition!=null&&s.sourcePartition.enabled())for(boolean value:s.sourcePartition.primaryNodes()){if(value)yes++;else no++;}
            return new AnimationLayerProbe(s.lastPartitionActive,upper.getClip()==null?"":upper.getClip().getFilename(),upper.getCurrentFrame(),
                    lower.getClip()==null?"":lower.getClip().getFilename(),lower.getCurrentFrame(),yes,no,
                    s.sourceTransitionActive?Math.clamp(s.sourceTransitionElapsedSeconds/s.sourceTransitionDurationSeconds,0f,1f):1f,
                    s.sourceMovementSnapshot==null?1f:Math.clamp(s.sourceMovementBlendSeconds/.1f,0f,1f));
        }return null;
    }
    public static boolean applyObsModelPlayRate(UnitEntity entity,float rate,ObsDataStore store,String owner,String action,int frame){
        if(!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer))return false;
        var state=renderer.getOrCreateAnimState(entity);String prefix="unit-form:";
        if(owner==null||!owner.startsWith(prefix))return false;
        var bank=state.formAppearance.get(owner.substring(prefix.length()));
        if(bank==null||!(bank.asset() instanceof BakedArenaModel asset)||asset.getObsDataStore()!=store)return false;
        var before = bank.playback().snapshot();
        bank.playback().program(rate);
        if(owner.substring(prefix.length()).equals(state.partitionUnit))state.sourceMovementPlayback.program(rate);
        if (Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaModelPlayRateClientTest.observeSourceRate(entity,
                    owner.substring(prefix.length()), action, frame, rate, before, bank.playback().snapshot());
        return true;
    }
    public static dev.capsulearena.client.render.SourceModelPlaybackState.Snapshot modelPlaybackSnapshot(UnitEntity entity,String form){
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer){
            var state=SourceLiveUnitModelRegistry.peek(entity);var bank=state==null?null:state.formAppearance.get(form);
            if(bank!=null)return bank.playback().snapshot();
        }return null;
    }
    /** The rate consumed by this advance is deliberately separate from the
     * next rate written by OBS after that advance. Read-only test observation. */
    public record PlaybackAdvanceProbe(long epoch, float previousFrame, float currentFrame,
            float deltaTicks, float consumedRate, float nextRate, int terminalFrame,
            boolean looping, boolean scheduled, boolean wasFinished, long commandsBefore, long commandsAfter) { }
    public static PlaybackAdvanceProbe lastPlaybackAdvance(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastPlaybackAdvance;
        }
        return null;
    }
    public record ModelPlaybackRestoreProbe(long modelInstance,String animation,float primaryFrame,
            float movementFrame,int obsFrame,long playbackEpoch,long obsEpoch,boolean transitionActive,float transitionElapsed) { }
    public static ModelPlaybackRestoreProbe lastModelPlaybackRestore(UnitEntity entity) {
        if(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state=SourceLiveUnitModelRegistry.peek(entity);return state==null?null:state.lastPlaybackRestore;
        }return null;
    }

    /** Load-time Global_Script for EACH independent form model, including a
     * form not yet displayed. Runtime context is restored; no fake draw is
     * published. Native initial pose/OBB/whole CRT order is still OPEN. */
    public static void initializeSourceFormModel(UnitEntity entity, UnitDefinition definition, BakedArenaModel model) {
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer))
            throw new IllegalStateException("source form renderer is not registered");
        var state = renderer.getOrCreateAnimState(entity);
        var entry = state.formAppearance.resolve(definition.getUnitId(), model, model::getSourceMaterials);
        if (entry.initialized()) return;
        String visibilityKey = definition.getUnitId() + "/" + definition.getModelLocation();
        var visibility = state.weaponVisibility.computeIfAbsent(visibilityKey, ignored ->
                new dev.capsulearena.vfx.SourceWeaponVisibilityState(model.getAllBones().stream()
                        .map(bone -> new dev.capsulearena.vfx.SourceWeaponVisibility.Node(bone.name, bone.parentIdx)).toList()));
        var previousMaterials = state.materials; var previousModel = state.materialsModel;
        try {
            state.materials = entry.materials(); state.materialsModel = model;
            entry.initialize(() -> {
                var preparedResources=dev.capsulearena.client.audio.SourceModelSoundInitialization.prepareResources(entity,definition.getUnitId(),model);
                entry.prepareOrdinaryBank(preparedResources,definition);
                MechVfx.activateObsModelResources(entity.getId(), definition.getUnitId(), model);
                var loadedPose = AnimationBinding.sourceModelLoadedPose(model);
                // C133A0's load copy precedes Global and any ANI evaluation. Keep
                // it in this exact form's live history, including never-drawn forms.
                // Failed Global is never retried on this generation.
                entry.nodes().seedLoadedPose(
                        loadedPose.copyCurrentWorldPose(), loadedPose.copyCurrentSourceSqtPose());
                dev.capsulearena.test.ArenaGlobalInitializationClientTest.observeInitialPose(entity, definition, model, loadedPose,entry);
                MechVfx.setAnimationBinding(entity.getId(), loadedPose, model,
                        definition.getScale(), model.getMinY(), visibility,entry);
                var store = model.getObsDataStore();
                ObsEventProcessor.INSTANCE.processGlobalScript(entity, store.getGlobalScript(), store,
                        dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(definition.getUnitId()));
                if (SourceLiveUnitModelRegistry.peek(entity)!=state||state.formAppearance.get(definition.getUnitId())!=entry)
                    throw new IllegalStateException("form generation was replaced during Global initialization");
            }, () -> {
                // Do not clean through the replacement's identical form key.
                if (SourceLiveUnitModelRegistry.peek(entity)!=state||state.formAppearance.get(definition.getUnitId())!=entry)
                    throw new IllegalStateException("failed model was superseded; exact resource retirement remains unresolved");
                Throwable effectFailure=null;
                try { MechVfx.retireFailedObsModel(entity.getId(),definition.getUnitId(),model); }
                catch (RuntimeException | Error error) { effectFailure=error; throw error; }
                finally {
                    try { dev.capsulearena.client.audio.SourceObsSoundInstance.releaseModelResources(entity.getId(),
                            dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(definition.getUnitId()),model.getObsDataStore()); }
                    catch (RuntimeException | Error audio) { if(effectFailure==null)throw audio; if(audio!=effectFailure)effectFailure.addSuppressed(audio); }
                }
            });
        } finally {
            state.materials = previousMaterials; state.materialsModel = previousModel;
        }
    }

    /** Adapter rollback/finalization of the original active bank after loading
     * a paired form. Lookup only: never constructs or revives a failed entry. */
    public static void restoreReadySourceFormModel(UnitEntity entity,String form) {
        if(!form.equals(entity.getUnitId()))return;
        var state=SourceLiveUnitModelRegistry.peek(entity);if(state==null)return;
        var entry=state.formAppearance.get(form);
        if(entry!=null&&entry.initialized()&&entry.asset() instanceof BakedArenaModel model)
            MechVfx.activateObsModelResources(entity.getId(),form,model);
    }

    /** Actual renderer history for one synchronized action, including its first draw. */
    public static ActionDrawProbe lastActionDraw(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                instanceof UnitMeshRenderer renderer) {
            SourceLiveUnitModelState state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastActionDraw;
        }
        return null;
    }

    public static HeadingProbe lastRenderedHeading(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                instanceof UnitMeshRenderer renderer) {
            SourceLiveUnitModelState state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastHeading;
        }
        return null;
    }

    /** The store actually dispatched by render(), not a separate test-side lookup. */
    public static ObsDispatchProbe lastObsDispatch(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                instanceof UnitMeshRenderer renderer) {
            SourceLiveUnitModelState state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastObsDispatch;
        }
        return null;
    }

    public record ObsFrameQueryProbe(String action, ResourceLocation animation, String modelOwner,
            float previousFrame, float currentFrame, int terminalFrame, List<Integer> dispatchedFrameKeys,
            List<Integer> eventFrames, List<Integer> eventTypes, List<Integer> eventOrdinals) { }
    public static ObsFrameQueryProbe lastObsFrameQuery(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastObsFrameQuery;
        }
        return null;
    }
    public static ObsFrameQueryProbe lastSourceMovementObsFrameQuery(UnitEntity entity) {
        if (Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer) {
            var state = SourceLiveUnitModelRegistry.peek(entity);
            return state == null ? null : state.lastSourceMovementObsFrameQuery;
        }
        return null;
    }
    private static ObsFrameQueryProbe frameQueryProbe(String action, ResourceLocation animation, String modelOwner,
            float previous, float current, int terminal, List<ObsAnimationData.FrameEvent> rows) {
        return new ObsFrameQueryProbe(action, animation, modelOwner, previous, current, terminal,
                rows.stream().map(ObsAnimationData.FrameEvent::sourceFrame).distinct().toList(),
                rows.stream().map(ObsAnimationData.FrameEvent::sourceFrame).toList(),
                rows.stream().map(row -> row.event().rawEventType).toList(),
                rows.stream().map(ObsAnimationData.FrameEvent::ordinal).toList());
    }

    public static float lastRenderedTransitionWeight(int entityId) {
        return LAST_RENDERED_TRANSITION_WEIGHT.getOrDefault(entityId, 1.0f);
    }

    public static long sourceTransitionFrameCount(int entityId) {
        return SOURCE_TRANSITION_FRAME_COUNT.getOrDefault(entityId, 0L);
    }

    /** Local weapon switch to slot 0 plays swap01 without waiting for server echo. */
    public static boolean predictLocalSwap01(UnitEntity entity, int previousSlot) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != entity
                || entity.getSyncedAttackFsmState() != AttackState.IDLE
                || entity.isSourceKnockdownAttackBlocked() || entity.isSourceReactionMovementLocked()
                || !entity.getTransformAnimationAction().isBlank()
                || entity.isSourceCombatItemActionActive()
                || !entity.isSyncedWeaponHudSlotEnabled(0)) return false;
        var swap = dev.capsulearena.combat.SourceWeaponSelection.swap(entity.getUnitId());
        var def = entity.getUnitDefinition();
        if (def == null || def.getAnimationLocation(AnimationSlot.SWAP01) == null
                || !swap.present() || !dev.capsulearena.combat.SourceWeaponSelection.playSwap(
                previousSlot, 0, entity.getVisualMovementFsmState().getStateId())) return false;
        var state = SourceLiveUnitModelRegistry.peek(entity);
        if (state == null || state.prediction.active()) return false;
        state.prediction.request(swap.animation(), entity.getCombatActionSequence(), entity.tickCount,
                Math.max(4, swap.ticks() + 4), AttackState.WEAPON_CHANGE, AnimationSlot.SWAP01, 3.0f);
        state.needsInit = true;
        return true;
    }

    /** Local stationary/moving ranged or no-target melee starts (or chains) immediately instead of waiting 1 RTT. */
    public static boolean predictLocalPrimaryAttack(UnitEntity entity, int slot) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != entity
                || entity.isSourceKnockdownAttackBlocked() || entity.isSourceReactionMovementLocked()
                || !entity.getTransformAnimationAction().isBlank()
                || entity.isSourceCombatItemActionActive()
                || entity.getLocalMeleeStart() != null
                || slot != entity.getWeaponSlot() || slot < 0 || slot >= 3) return false;
        AttackState syncedState = entity.getSyncedAttackFsmState();
        if (!entity.isSyncedWeaponHudSlotEnabled(slot) || entity.getSyncedWeaponHudCooldownCurrent(slot) > 0
                || (entity.getSyncedWeaponHudAmmoMax(slot) > 0 && entity.getSyncedWeaponHudAmmoCurrent(slot) < 1)) return false;
        var fsm = entity.getAttackFSM();
        var definition = entity.getUnitDefinition();
        if (fsm == null || definition == null) return false;
        var slotWeapon = fsm.getWeaponSlot(slot);
        var combatWeapon = definition.getCombatWeapon(slot);
        if (slotWeapon == null || combatWeapon == null) return false;
        var state = SourceLiveUnitModelRegistry.peek(entity);
        if (state == null) return false;

        if (syncedState == AttackState.MELEE_ATTACK) {
            if (!combatWeapon.getType().isMelee() || slot != 0 || entity.getCombatActiveSlot() != slot) {
                return false;
            }
            int currentCombo = entity.getCombatComboIndex();
            int nextCombo = currentCombo + 1;
            if (nextCombo >= combatWeapon.getComboMax()) return false;
            String currentToken = "stay" + (currentCombo + 1);
            boolean comboWindowOpen = entity.isSyncedMeleeSheathOpen();
            if (!comboWindowOpen) {
                var currentTiming = slotWeapon.getSourceActionTiming(currentToken,
                        slotWeapon.getSourceAnimationPlaybackRate(currentToken));
                if (currentTiming != null) {
                    int msg2Update = currentTiming.messages().stream()
                            .filter(m -> m.value() == 2)
                            .mapToInt(dev.capsulearena.combat.SourceActionTiming.Message::sourceUpdate)
                            .findFirst().orElse(-1);
                    if (msg2Update >= 0 && entity.getOwnerAxisActionSourceUpdate() >= msg2Update) {
                        comboWindowOpen = true;
                    }
                }
            }
            if (!comboWindowOpen) return false;
            String nextToken = "stay" + (nextCombo + 1);
            String obsAction = combatWeapon.getSourceObsAction(nextToken);
            AnimationSlot exactSlot = obsAction == null ? null : AnimationSlot.fromId(obsAction);
            String carrier = combatWeapon.getSourceAnimationCarrierModel(nextToken);
            if (exactSlot == null || (carrier != null && !carrier.isBlank() && !carrier.equals(definition.getModelId()))) {
                return false;
            }
            String anim = slotWeapon.getAnimationId(nextToken);
            if (anim == null || anim.isBlank()) return false;
            if (state.prediction.active()
                    && (state.prediction.expectedState() != AttackState.MELEE_ATTACK
                    || anim.equals(state.prediction.animation()))) {
                return false;
            }
            float rate = slotWeapon.getSourceAnimationPlaybackRate(nextToken);
            int timeout = Math.max(12, slotWeapon.getSourceAnimationTicks(nextToken) + 6);
            state.prediction.request(anim, entity.getCombatActionSequence(), entity.tickCount, timeout,
                    AttackState.MELEE_ATTACK, exactSlot, rate);
            state.needsInit = true;
            return true;
        }

        if (syncedState != AttackState.IDLE || state.prediction.active()) return false;
        if (dev.capsulearena.combat.SourceChargeWeapons.of(slotWeapon.getSourceWeaponId()) != null) return false;
        boolean movingShot = combatWeapon.getSourceProfile().movingShot() != 0;
        if (combatWeapon.getType().isRanged()
                && combatWeapon.getSourceProfile().attackStyleRaw() != 2
                && combatWeapon.getSourceProfile().rangedScriptFunction().isBlank()
                && (movingShot || (entity.getVisualMovementFsmState() == MovementState.WAIT && entity.onGround()))) {
            String obsAction = combatWeapon.getSourceObsAction("range_fire");
            AnimationSlot exactSlot = obsAction == null ? null : AnimationSlot.fromId(obsAction);
            String carrier = combatWeapon.getSourceAnimationCarrierModel("range_fire");
            if (exactSlot == null || (carrier != null && !carrier.isBlank() && !carrier.equals(definition.getModelId()))) {
                return false;
            }
            String anim = slotWeapon.getAnimationId("range_fire");
            if (anim == null || anim.isBlank()) return false;
            float rate = slotWeapon.getSourceAnimationPlaybackRate("range_fire");
            int timeout = Math.max(12, slotWeapon.getSourceAnimationTicks("range_fire") + 6);
            state.prediction.request(anim, entity.getCombatActionSequence(), entity.tickCount, timeout,
                    AttackState.RANGE_ATTACK, exactSlot, rate);
            state.needsInit = true;
            return true;
        }
        if (combatWeapon.getType().isMelee()
                && entity.getVisualMovementFsmState() == MovementState.WAIT
                && entity.onGround()) {
            String obsAction = combatWeapon.getSourceObsAction("stay1");
            AnimationSlot exactSlot = obsAction == null ? null : AnimationSlot.fromId(obsAction);
            String carrier = combatWeapon.getSourceAnimationCarrierModel("stay1");
            if (exactSlot == null || (carrier != null && !carrier.isBlank() && !carrier.equals(definition.getModelId()))) {
                return false;
            }
            String anim = slotWeapon.getAnimationId("stay1");
            if (anim == null || anim.isBlank()) return false;
            float rate = slotWeapon.getSourceAnimationPlaybackRate("stay1");
            int timeout = Math.max(12, slotWeapon.getSourceAnimationTicks("stay1") + 6);
            state.prediction.request(anim, entity.getCombatActionSequence(), entity.tickCount, timeout,
                    AttackState.MELEE_ATTACK, exactSlot, rate);
            state.needsInit = true;
            return true;
        }
        return false;
    }

    /** Local charge release starts immediately on button up instead of waiting 1 RTT. */
    public static boolean predictLocalChargeRelease(UnitEntity entity, int slot) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != entity
                || entity.getSyncedAttackFsmState() != AttackState.IDLE
                || entity.isSourceKnockdownAttackBlocked() || entity.isSourceReactionMovementLocked()
                || !entity.getTransformAnimationAction().isBlank()
                || entity.isSourceCombatItemActionActive()
                || slot != entity.getWeaponSlot() || slot < 0 || slot >= 3) return false;
        if (!entity.isSyncedWeaponHudSlotEnabled(slot) || entity.getSyncedWeaponHudCooldownCurrent(slot) > 0
                || (entity.getSyncedWeaponHudAmmoMax(slot) > 0 && entity.getSyncedWeaponHudAmmoCurrent(slot) < 1)) return false;
        var fsm = entity.getAttackFSM();
        var definition = entity.getUnitDefinition();
        if (fsm == null || definition == null) return false;
        var slotWeapon = fsm.getWeaponSlot(slot);
        var combatWeapon = definition.getCombatWeapon(slot);
        if (slotWeapon == null || combatWeapon == null) return false;
        var chargeDef = dev.capsulearena.combat.SourceChargeWeapons.of(slotWeapon.getSourceWeaponId());
        if (chargeDef == null) return false;
        var state = SourceLiveUnitModelRegistry.peek(entity);
        if (state == null || state.prediction.active()) return false;
        int stageIndex = Math.clamp(entity.getClientPredictedChargeShot().stage(), 0, chargeDef.lastStage());
        int stageWeaponId = stageIndex > 0 ? chargeDef.stages().get(stageIndex).weapon() : slotWeapon.getSourceWeaponId();
        var stageWeapon = combatWeapon.getChargeStageWeapon(stageWeaponId);
        var targetWeapon = stageWeapon != null ? stageWeapon : combatWeapon;
        if (targetWeapon.getSourceProfile().movingShot() == 0
                && (entity.getVisualMovementFsmState() != MovementState.WAIT || !entity.onGround())) {
            return false;
        }
        String obsAction = targetWeapon.getSourceObsAction("range_fire");
        AnimationSlot exactSlot = obsAction == null ? null : AnimationSlot.fromId(obsAction);
        String carrier = targetWeapon.getSourceAnimationCarrierModel("range_fire");
        if (exactSlot == null || (carrier != null && !carrier.isBlank() && !carrier.equals(definition.getModelId()))) {
            return false;
        }
        String anim = targetWeapon.getAnimations().get("range_fire");
        if (anim == null || anim.isBlank()) return false;
        float rate = targetWeapon.getSourceAnimationPlaybackRates().getOrDefault("range_fire", 1.0f);
        int timeout = Math.max(12, targetWeapon.getSourceAnimationTicks().getOrDefault("range_fire", 12) + 6);
        state.prediction.request(anim, entity.getCombatActionSequence(), entity.tickCount, timeout,
                AttackState.RANGE_ATTACK, exactSlot, rate);
        state.needsInit = true;
        return true;
    }

    public record LegContinuityProbe(long preventedResets, float lastExitFrame, float lastEntryFrame,
                                     float primaryFrame, float lowerFrame, boolean partitionActive) {}

    public static LegContinuityProbe legContinuityProbe(UnitEntity entity) {
        var state = SourceLiveUnitModelRegistry.peek(entity);
        if (state == null) return null;
        return new LegContinuityProbe(state.legResetPreventedCount, state.lastExitPreservedLegFrame,
                state.lastEntryPreservedLegFrame, state.mixer.getPrimary().getCurrentFrame(),
                state.sourceMovementClock.getCurrentFrame(), state.lastPartitionActive);
    }

    public static boolean isLocallyPredictedObsAction(UnitEntity actor, String modelId, ObsAnimationData action) {
        if (actor == null || modelId == null || action == null) return false;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() != actor) return false;
        var def = actor.getUnitDefinition();
        if (def == null || !modelId.equals(def.getModelId())) return false;
        var state = SourceLiveUnitModelRegistry.peek(actor);
        if (state == null) return false;
        var meleeStart = state.lastLocalMeleeStart;
        if (meleeStart != null) {
            var weapon = def.getCombatWeapon(meleeStart.slot());
            String meleeToken = meleeStart.token();
            String expectedAction = weapon == null ? null : weapon.getSourceObsAction(meleeToken);
            if (expectedAction == null || expectedAction.isBlank()) expectedAction = meleeToken;
            return action.getAnimationName().equals(expectedAction)
                    && dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(action, meleeStart.animation());
        }
        if (!state.prediction.active()) return false;
        String expectedAction;
        if (state.prediction.fallbackSlot() != null) {
            expectedAction = state.prediction.fallbackSlot().getId();
        } else {
            var weapon = def.getCombatWeapon(actor.getCombatActiveSlot());
            expectedAction = weapon == null ? null : weapon.getSourceObsAction("snipe_fire");
            if (expectedAction == null || expectedAction.isBlank()) expectedAction = "snipe_fire";
        }
        return action.getAnimationName().equals(expectedAction)
                && dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(action, state.prediction.animation());
    }

    /** Source local-player action starts at accepted input, not at a later server echo. */
    public static boolean predictScopedFire(UnitEntity entity) {
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.player.getVehicle()!=entity || entity.getSyncedAttackFsmState()!=AttackState.SNIPING
                || !entity.isSyncedSniperPrepared() || !entity.isSourceCameraInputEnabled())return false;
        int slot=entity.getCombatActiveSlot();
        if(!entity.isSyncedWeaponHudSlotEnabled(slot) || entity.getSyncedWeaponHudCooldownCurrent(slot)>0
                || (entity.getSyncedWeaponHudAmmoMax(slot)>0 && entity.getSyncedWeaponHudAmmoCurrent(slot)<1))return false;
        if(!(mc.getEntityRenderDispatcher().getRenderer(entity) instanceof UnitMeshRenderer renderer))return false;
        var state=SourceLiveUnitModelRegistry.peek(entity);var definition=entity.getUnitDefinition();
        if(state==null || state.prediction.active() || definition==null || !state.mixer.getPrimary().isFinished())return false;
        var weapon=definition.getCombatWeapon(slot);if(weapon==null || !weapon.isSourceSniperScopeDeclared())return false;
        String loop=weapon.getAnimations().get("snipe_loop"),fire=weapon.getAnimations().get("snipe_fire");
        if(loop==null || fire==null || state.currentAnimLoc==null || !state.currentAnimLoc.getPath().endsWith("/"+loop+".ani"))return false;
        // Timeout is explicitly a Minecraft transport safeguard, not a source timer.
        state.prediction.request(fire,entity.getCombatActionSequence(),entity.tickCount,
                Math.max(40,weapon.getSourceAnimationTicks().getOrDefault("snipe_fire",40)+10));
        state.needsInit=true;
        return true;
    }

    /** Bare-metal telemetry for the viewer-specific source model opacity. */
    public static float lastRenderedStealthAlpha(int entityId) {
        return LAST_RENDERED_STEALTH_ALPHA.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for Feature 40 phase-evade viewer opacity. */
    public static float lastRenderedPhaseEvadeAlpha(int entityId) {
        return LAST_RENDERED_PHASE_EVADE_ALPHA.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for the viewer-specific source opacity target. */
    public static float lastRenderedStealthTargetAlpha(int entityId) {
        return LAST_RENDERED_STEALTH_TARGET_ALPHA.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for current-client CModel+0x368. */
    public static float lastRenderedHurtOpacity368(int entityId) {
        return LAST_RENDERED_HURT_OPACITY_368.getOrDefault(entityId, Float.NaN);
    }

    /** Bare-metal telemetry for current-client CModel+0xEC. */
    public static float lastRenderedDistanceOpacityEc(int entityId) {
        return LAST_RENDERED_DISTANCE_OPACITY_EC.getOrDefault(entityId, Float.NaN);
    }

    /** Product of recovered CModel opacity channels +EC, +368 and +388. */
    public static float lastRenderedModelOpacity(int entityId) {
        return LAST_RENDERED_MODEL_OPACITY.getOrDefault(entityId, Float.NaN);
    }

    /** Observations retire with the model owner, never with a renderer object. */
    static void clearModelTelemetry(int entityId) {
        dev.capsulearena.client.SourceReactionClientRuntime.invalidateRenderedModel(entityId);
        LAST_RENDERED_ANIMATION_SLOT.remove(entityId);
        LAST_RENDERED_ANIMATION_RATE.remove(entityId);
        LAST_RENDERED_ANIMATION_FRAME.remove(entityId);
        LAST_RENDERED_ANIMATION.remove(entityId);
        LAST_RENDERED_MODEL.remove(entityId);
        LAST_RESOLVED_BODY_UNIT.remove(entityId);
        LAST_RENDERED_TRANSITION_WEIGHT.remove(entityId);
        SOURCE_TRANSITION_FRAME_COUNT.remove(entityId);
        LAST_RENDERED_STEALTH_ALPHA.remove(entityId);
        LAST_RENDERED_PHASE_EVADE_ALPHA.remove(entityId);
        LAST_RENDERED_STEALTH_TARGET_ALPHA.remove(entityId);
        LAST_RENDERED_HURT_OPACITY_368.remove(entityId);
        LAST_RENDERED_DISTANCE_OPACITY_EC.remove(entityId);
        LAST_RENDERED_MODEL_OPACITY.remove(entityId);
        SHIELD_CRASH_EFFECT_COUNT.remove(entityId);
        LAST_SHIELD_CRASH_EFFECT_ID.remove(entityId);
    }

    public UnitMeshRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 1.0f;
    }

    @Override
    public ResourceLocation getTextureLocation(UnitEntity entity) {
        String unitId = entity.getUnitId();
        if(!entity.getSourceAutoFormVisualBody().isBlank())unitId=entity.getSourceAutoFormVisualBody();
        // The server can publish the immediate-before-animation envelope one
        // S2C update before UNIT_ID.  Keep the texture bound to the same
        // latched body definition as resolveUnitDefinition(), otherwise the
        // new form's mesh is rendered with the old form's material for one or
        // more frames (the visible "different mech" transform bug).
        if (entity.getMovementState() == UnitEntity.STATE_TRANSFORM) {
            String source = entity.getTransformSourceUnitId();
            if (source != null && !source.isBlank()
                    && entity.getTransformCommitTick() == 0
                    && entity.getTransformTargetUnitId() != null
                    && !entity.getTransformTargetUnitId().isBlank()
                    && (unitId.equals(source) || !unitId.equals(entity.getTransformTargetUnitId()))) {
                unitId = entity.getTransformTargetUnitId();
            }
        }
        UnitDefinition def = UnitRegistry.getUnit(unitId);
        return (def != null) ? def.getTextureLocation() : MISSING_UNIT_TEXTURE;
    }

    @Override
    public void render(UnitEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        // A deferred render pass may still hold the actor that the client world replaced.
        if (!SourceLiveUnitModelRegistry.canRender(entity)) return;
        if(dev.capsulearena.combat.SourceCombatEventObservation.watches(entity.getUUID()))
            dev.capsulearena.combat.SourceCombatEventObservation.entity("client","unit-render-enter",entity.getUUID(),entity.getOrdinaryReactionContact(),null,
                    entity.level().getGameTime(),entity.tickCount,0,java.util.Map.of("entityId",entity.getId(),"partialTick",partialTick,
                            "reactionSequence",entity.getSourceReactionSequence(),"reactionUpdates",entity.getSourceReactionUpdates(),
                            "reactionFrame",entity.getSourceReactionFrame(),"reactionAction",entity.getSourceReactionAction()));
        var span = dev.capsulearena.showcase.ArenaShowcaseRecorder.beginRenderSpan("mech", entity.getId());
        try {
            renderInternal(entity, entityYaw, partialTick, new MeshSubmission(poseStack, bufferSource, packedLight));
            if (entity.isAlive() && !entity.isSourceRespawning())
                SourcePullGripRenderer.render(entity, poseStack, bufferSource, packedLight);
        }
        finally { dev.capsulearena.showcase.ArenaShowcaseRecorder.endRenderSpan(span); }
    }

    private record MeshSubmission(PoseStack poseStack, MultiBufferSource buffers, int light) {}

    private void renderInternal(UnitEntity entity, float entityYaw, float partialTick, MeshSubmission mesh) {
        // Native parented bodies render with their owner's freshly posed node,
        // not the previous world frame or an independently visited entity pass.
        var parentLink=dev.capsulearena.client.render.SourceCinematicModelParenting.binding(entity);
        if(parentLink!=null&&!dev.capsulearena.client.render.SourceCinematicModelParenting.inChildRender(entity.getId()))return;

        // CUnit message 2 removes the body from the scene; the detached source
        // explosion continues independently. Respawn retains only the carrier,
        // never a corpse playing a nonexistent "death" animation.
        if (!entity.isAlive() || entity.isSourceRespawning()) {
            SourceLiveUnitModelState state = getOrCreateAnimState(entity);
            if (!state.destroyed) {
                state.destroyed = true;
                MechVfx.clearCache(entity.getId());
                ArenaEffectManager.getInstance().cleanup(entity.getId());
            }
            LAST_RENDERED_MODEL.remove(entity.getId());
            LAST_RESOLVED_BODY_UNIT.remove(entity.getId());
            return;
        }
        SourceLiveUnitModelState prior = SourceLiveUnitModelRegistry.peek(entity);
        if (prior != null && prior.destroyed) SourceLiveUnitModelRegistry.retireDestroyedOwner(entity);

        // The local camera and native scene yaw share one source update.
        // Using vanilla's 20-Hz vehicle interpolation here delays the body and
        // every muzzle/booster attachment relative to the already-updated camera.
        // Use live input when the local actor admits view control. The other
        // actors keep their renderer interpolation. Resolve once for all consumers below.
        boolean sourceMouseHeading = dev.capsulearena.client.camera.ArenaMouseInputController.ownsBodyHeading(entity);
        float sourceYaw = dev.capsulearena.client.camera.ArenaMouseInputController.yaw();
        long sourceInputUpdate = dev.capsulearena.client.camera.ArenaMouseInputController.nativeUpdates();
        if (sourceMouseHeading) entityYaw = (float) Math.toDegrees(sourceYaw);
        else if (dev.capsulearena.client.camera.ArenaMouseInputController.ownsOrientation(entity))
            entityYaw += entity.pendingMeleePilotYaw(Minecraft.getInstance().player);
        var localMeleeStart = entity.getLocalMeleeStart();
        if (localMeleeStart != null) entityYaw = localMeleeStart.heading(entity.tickCount);

        var previousWorldDraw=SourceLiveUnitModelRegistry.peek(entity);
        if(inWorldRender&&mesh!=null)entity.beforeSourceAutoFormDraw(partialTick,previousWorldDraw!=null
                &&previousWorldDraw.lastWorldRenderFrame==worldRenderFrame-1);
        UnitDefinition def = resolveUnitDefinition(entity);
        if (def == null) return;
        // The constructor's default model is not an authenticated source form.
        // Do not execute or mark Global initialized before its resource-table
        // metadata fence; otherwise later preloading leaves orphan legacy FX.
        if (!dev.capsulearena.client.audio.SourceUnitAudio.ready(entity)) {
            if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.observeReadinessReturn(entity);
            return;
        }

        // Resolve model
        ResourceLocation modelLoc = def.getModelLocation();
        // A failed reload must not inherit the previous unit's model telemetry.
        // Publish only after getModel succeeds and the production renderer enters.
        LAST_RENDERED_MODEL.remove(entity.getId());
        BakedArenaModel model = ArenaModelManager.getModel(modelLoc);
        if (model == null) return;
        LAST_RENDERED_MODEL.put(entity.getId(), modelLoc);


        // Resolve texture and scale
        ResourceLocation textureLoc = def.getTextureLocation();
        ArenaTextureManager.ensureRegistered(textureLoc);
        // Preserve the live model orientation scale, including BF5540 on R.
        // The active unit-grid initializer is not rewritten on a paired swap. Temporary
        // combat-item scaling is a separate, reversible presentation modifier.
        float scale = entity.getSourceModelBaseScaleBlocks();
        scale *= entity.getSourceCombatItemModelScale();

        // =====================================================================
        // Animation: resolve slot, update mixer, sample pose, apply binding
        // (must happen before translate so we can compute animated floor offset)
        // =====================================================================

        SourceLiveUnitModelState animState = getOrCreateAnimState(entity);
        boolean pairedModelActivation = false;
        animState.lastPlaybackRestore = null;
        if (!def.getUnitId().equals(animState.lastUnitId)) {
            boolean firstModel = animState.lastUnitId == null;
            boolean parkedBankSwap = isSourcePairedFormSwap(animState.lastUnitId, def.getUnitId());
            pairedModelActivation = parkedBankSwap;
            if (!parkedBankSwap && !firstModel) {
                animState.formAppearance.clear(); animState.weaponVisibility.clear();
                animState.skillMaterials.clear();
                animState.parkedPlayback.clear();
                MechVfx.clearCache(entity.getId());
                ArenaEffectManager.getInstance().cleanup(entity.getId());
            }
            animState.resetForUnit(def.getUnitId(), parkedBankSwap);
            LAST_RENDERED_ANIMATION_SLOT.remove(entity.getId());
            LAST_RENDERED_MODEL.remove(entity.getId());
            LAST_RESOLVED_BODY_UNIT.remove(entity.getId());
            LAST_RENDERED_ANIMATION_RATE.remove(entity.getId());
            LAST_RENDERED_ANIMATION_FRAME.remove(entity.getId());
            LAST_RENDERED_ANIMATION.remove(entity.getId());
            LAST_RENDERED_TRANSITION_WEIGHT.remove(entity.getId());
            SOURCE_TRANSITION_FRAME_COUNT.remove(entity.getId());
            LAST_RENDERED_STEALTH_ALPHA.remove(entity.getId());
            LAST_RENDERED_STEALTH_TARGET_ALPHA.remove(entity.getId());
            LAST_RENDERED_HURT_OPACITY_368.remove(entity.getId());
            LAST_RENDERED_DISTANCE_OPACITY_EC.remove(entity.getId());
            LAST_RENDERED_MODEL_OPACITY.remove(entity.getId());
            if (parkedBankSwap) ObsEventProcessor.resetSoundTelemetry(entity.getId());
            else if (!firstModel) ObsEventProcessor.clearSoundTelemetry(entity.getId());
            // resetForUnit() clears history, but this render already loaded
            // the production body model; keep telemetry tied to that model.
            LAST_RENDERED_MODEL.put(entity.getId(), modelLoc);
            LAST_RESOLVED_BODY_UNIT.put(entity.getId(), def.getUnitId());
        }
        // Clear a real unpaired replacement BEFORE preparing its new banks.
        // Load both form Globals before E50/E54, not at first visible draw.
        dev.capsulearena.client.audio.SourceUnitAudio.prepare(entity);
        MechVfx.activateObsModelResources(entity.getId(), def.getUnitId(), model);
        var playbackModel=animState.formAppearance.resolve(def.getUnitId(),model,model::getSourceMaterials);
        // A CModelObs belongs to the live model. The 6798F0 pointer swap does
        // not turn its existing raw animation/OBS clocks into empty slots.
        animState.parkedPlayback.keySet().retainAll(animState.formAppearance.loadedEntries());
        boolean restoredModelPlayback=pairedModelActivation&&animState.restoreModelPlayback(playbackModel, model);
        AnimationBinding binding = null;

        // Consume the retained form's opportunity BEFORE action admission or
        // cursor/control writes. Rendering alone cannot install a new command.
        var ordinaryBank=playbackModel.ordinaryBank();
        boolean logicalModel=ordinaryBank!=null&&ordinaryBank.eligible();
        var logicalFrame=logicalModel?dev.capsulearena.client.SourceReactionClientRuntime.currentLogicalFrame(entity):null;
        if(logicalModel)ordinaryBank.requireCurrent(entity,def,playbackModel,model);
        var modelFrame=inWorldRender?(logicalModel
                ?playbackModel.frameClock().consumeLogical(hostModelFrame,entity.level().tickRateManager().isEntityFrozen(entity),logicalFrame)
                :playbackModel.frameClock().consume(hostModelFrame,entity.level().tickRateManager().isEntityFrozen(entity))):null;
        boolean advancePresentation=modelFrame!=null&&modelFrame.scheduled();
        float deltaTicks=modelFrame==null?0:modelFrame.deltaTicks();
        AnimationState primary=animState.mixer.getPrimary();
        float previousAnimationFrame=primary.getCurrentFrame();
        float consumedPlaybackRate=primary.getSpeed();
        float playbackRate=primary.getSpeed();
        long playbackCommandsBefore=playbackModel.playback().snapshot().commands();
        boolean animationWasFinished=primary.isFinished();
        boolean singleActionDrawClock=false;
        dev.capsulearena.combat.SourceReactionTimeline.Profile reactionClock=null;
        var cinematicVictim=dev.capsulearena.client.render.SourceCinematicVictimReactions.active(entity);
        dev.capsulearena.combat.SourceCinematicVictimContact.Sample cinematicVictimSample=null;
        dev.capsulearena.client.animation.SourceCinematicActionDrawClock.Sample cinematicActionSample=null;

        if(advancePresentation){

        // 6DBB90 TransformInit explicitly passes control0 in BOTH directions.
        // WaitInit6DA740 passes control1: it must not restart a same ANI on R.
        if (entity.getMovementState()==UnitEntity.STATE_TRANSFORM
                && !entity.getTransformAnimationAction().isBlank()
                && (entity.getTransformSourceStartTick()!=animState.lastTransformStartTick
                    ||entity.getActiveSourceFormPresentationSequence()!=animState.lastFormPresentationSequence)) {
            animState.needsInit=true;
            animState.lastTransformStartTick=entity.getTransformSourceStartTick();
            animState.lastFormPresentationSequence=entity.getActiveSourceFormPresentationSequence();
        }

        int combatActionSequence = entity.getCombatActionSequence();
        int combatPlaybackSequence = entity.getCombatPlaybackSequence();
        int reactionSequence = entity.getSourceReactionSequence();
        var reactionPoseOwner=entity.isSourceReactionMovementLocked()?entity.getSourceReactionProfile():null;
        if (reactionSequence != animState.lastSourceReactionSequence) {
            animState.reactionDrawSourceUpdates=0;
            if (reactionSequence > 0 && entity.isSourceReactionMovementLocked()) {
                animState.needsInit = true;
                animState.obsAnimLoc = null; animState.obsSlot = null; animState.obsFrame = -1;
            }
            animState.lastSourceReactionSequence = reactionSequence;
        }
        var authoritativeState = entity.getSyncedAttackFsmState();
        var previousMeleeStart = animState.lastLocalMeleeStart;
        boolean confirmedMeleeStart = previousMeleeStart != null && previousMeleeStart.confirmedBy(entity);
        animState.lastLocalMeleeStart = localMeleeStart;
        if(cinematicVictim!=null){
            dev.capsulearena.client.render.SourceCinematicVictimReactions.verifyCarrier(cinematicVictim,def);
            reactionPoseOwner=null;
            if(!cinematicVictim.receipt.key.equals(animState.lastCinematicVictimKey)
                    ||animState.lastCinematicVictimGeneration!=cinematicVictim.receipt.generation){
                // CUnit event0C -> BE38A0 -> HurtInit control0 is a new play,
                // even when hurt_special is already selected. No HP/status write.
                animState.needsInit=true;
                animState.obsAnimLoc=null;animState.obsSlot=null;animState.obsFrame=-1;
                animState.lastCinematicVictimGeneration=cinematicVictim.receipt.generation;
                animState.lastCinematicVictimKey=cinematicVictim.receipt.key;
            }
        }
        boolean preserveReactionTail = dev.capsulearena.client.animation.SourceAnimationClock.preservesReactionTail(
                animState.lastCombatState != null
                        && animState.lastCombatState.getCategory() == AttackState.Category.HIT_REACTION,
                authoritativeState == AttackState.IDLE,
                animState.lastHitReactionSequence, entity.getHitReactionSequence(),
                (entity.getMovementState() == UnitEntity.STATE_HURT
                        && animState.currentSlot == AnimationSlot.HURT_MELEE)
                    || (entity.getMovementState() == UnitEntity.STATE_KNOCKDOWN
                        && (animState.currentSlot == AnimationSlot.KNOCKDOWN
                            || animState.currentSlot == AnimationSlot.KNOCKDOWN_BACK)));
        if (reactionPoseOwner!=null||authoritativeState == AttackState.HURT_FLINCH || authoritativeState == AttackState.KNOCKDOWN
                || authoritativeState == AttackState.SPECIAL_HURT || authoritativeState == AttackState.STUNNED)
            animState.prediction.clear();
        var expectedState = animState.prediction.expectedState();
        boolean expectedMatched = expectedState == null
                ? entity.getSyncedAttackFsmState() == AttackState.SNIPER_ATTACK
                : entity.getSyncedAttackFsmState() == expectedState;
        var confirmation=animState.prediction.reconcile(combatActionSequence,entity.getCombatAnimationId(),
                expectedMatched,entity.tickCount);
        if (combatActionSequence != animState.lastCombatActionSequence) {
            animState.lastCombatActionSequence = combatActionSequence;
            animState.rangedPreparationDrawSourceUpdates=0;
        }
        if (combatPlaybackSequence != animState.lastCombatPlaybackSequence) {
            animState.lastCombatPlaybackSequence = combatPlaybackSequence;
            if(reactionPoseOwner==null&&!preserveReactionTail
                    && !confirmedMeleeStart
                    && confirmation!=dev.capsulearena.client.animation.PredictedCombatAnimation.Result.CONFIRMED) {
                animState.needsInit = true;
                animState.obsAnimLoc = null;
                animState.obsSlot = null;
                animState.obsFrame = -1;
            }
        }
        int combatItemUseSequence = entity.getSourceCombatItemUseSequence();
        animState.lastCombatState = authoritativeState;
        animState.lastHitReactionSequence = entity.getHitReactionSequence();
        if (combatItemUseSequence != animState.lastCombatItemUseSequence) {
            animState.lastCombatItemUseSequence = combatItemUseSequence;
            if (combatItemUseSequence > 0) animState.needsInit = true;
        }
        if(confirmation==dev.capsulearena.client.animation.PredictedCombatAnimation.Result.REJECTED)animState.needsInit=true;

        // Weapon selection is not an independent presentation state. The old
        // renderer started a fixed swap timer on EVERY selection and decremented
        // it once per render, then restarted the current attack when it expired.
        // Native 006B5FD0 / 006B8A50 conditionally enter a weapon-change state;
        // render only a synchronized WEAPON_CHANGE or actual transform as SWAP01.
        // Do not manufacture swap01/wait_01 over movement, hits or a new special.
        int currentWeapon = entity.getSyncedAttackFsmState() == AttackState.IDLE
                ? entity.getWeaponSlot()
                : entity.getCombatActiveSlot();

        // Resolve which animation slot to play
        AnimationSlot targetSlot = animState.prediction.active()
                ? (animState.prediction.fallbackSlot() != null
                        ? animState.prediction.fallbackSlot()
                        : resolveDetailedCombatSlot(entity, AttackState.SNIPER_ATTACK))
                : resolvePrimarySlot(entity, animState);
        if (localMeleeStart != null) {
            targetSlot = "dash02".equals(localMeleeStart.token())
                    ? AnimationSlot.ATK01_DASH02
                    : resolveMeleeComboSlot(entity);
        }
        if(cinematicVictim!=null)targetSlot=AnimationSlot.HURT_SPECIAL;
        if(reactionPoseOwner!=null){
            // Exact authored action identity, including command-raw3's
            // hurt_special. Do not maintain a shorter second reaction list.
            targetSlot=AnimationSlot.fromId(reactionPoseOwner.action());
            if(targetSlot==null)throw new IllegalStateException("unsupported reaction pose owner "+reactionPoseOwner.action());
        }
        entity.getAuthoritativeSourceJumpSnapshot(); // admit this batch before any presentation cancellation
        if(cinematicVictim!=null||reactionPoseOwner!=null||entity.isSourceJumpPresentationInterrupted())
            entity.discardSourceJumpTerminalPresentation();
        var jumpAuthority=entity.getSourceJumpPresentationSnapshot(partialTick);
        boolean sourceJumpPose=jumpAuthority!=null&&jumpAuthority.available()&&jumpAuthority.rawStartRetained()
                &&jumpAuthority.model().equals(def.getModelId())&&cinematicVictim==null&&reactionPoseOwner==null
                &&!animState.prediction.active()
                &&!entity.isSourceCombatItemActionActive()
                &&(entity.getSyncedAttackFsmState()==AttackState.IDLE||entity.isSourceRangedRawRetained())
                &&entity.getMovementState()!=UnitEntity.STATE_TRANSFORM;
        if(sourceJumpPose)targetSlot=AnimationSlot.JUMP_01;
        animState.jumpDrawSnapshot=sourceJumpPose?jumpAuthority:null;
        boolean shouldLoop = isLoopingSlot(targetSlot);
        ResourceLocation requestedAnim=null;
        dev.capsulearena.combat.SourceTransformActionTimeline.Profile transformClock=null;
        if(sourceJumpPose)requestedAnim=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                (ContentIdentity.root()+"/animations/")+jumpAuthority.animation()+".ani");
        if(cinematicVictim!=null)requestedAnim=ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+cinematicVictim.profile.animation()+".ani");
        if(reactionPoseOwner!=null)requestedAnim=ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+reactionPoseOwner.animation()+".ani");
        if(animState.prediction.active())requestedAnim=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+animState.prediction.animation()+".ani");
        if(localMeleeStart != null)requestedAnim=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                ContentIdentity.root()+"/animations/"+localMeleeStart.animation()+".ani");
        if(cinematicVictim==null&&reactionPoseOwner==null&&entity.getMovementState()==UnitEntity.STATE_TRANSFORM&&!entity.getTransformAnimationAction().isBlank()) {
            transformClock=dev.capsulearena.combat.SourceTransformActionTimeline.get(
                    entity.getTransformSourceUnitId(), entity.getTransformTargetUnitId(), entity.getTransformAnimationAction());
            if(transformClock!=null) {
                UnitDefinition carrier = resolveTransformCarrierDefinition(entity);
                requestedAnim = carrier != null
                        ? carrier.getRuntimeResource("animation."+entity.getTransformAnimationAction())
                        : def.getRuntimeResource("animation."+entity.getTransformAnimationAction());
            }
        }
        boolean nativeNullTransform=targetSlot==AnimationSlot.SWAP01
                &&entity.getMovementState()==UnitEntity.STATE_TRANSFORM
                &&!entity.getTransformAnimationAction().isBlank()&&transformClock==null;
        boolean nativeNullRanged=entity.isSourceRangedRawRetained()||entity.isSourceSpecialMeleeRawRetained();
        boolean noBoostEndWrite=entity.isSourceBoostEndNoNewAnimation()
                &&targetSlot.getId().startsWith("boost_")&&targetSlot.getId().endsWith("_03");
        boolean restoreRetainedJump=nativeNullRanged&&sourceJumpPose
                &&(animState.needsInit||!requestedAnim.equals(animState.currentAnimLoc));
        boolean restoreJumpClock=sourceJumpPose&&(animState.needsInit||!requestedAnim.equals(animState.currentAnimLoc));
        boolean retainRawRequest=noBoostEndWrite||nativeNullTransform||nativeNullRanged&&!restoreRetainedJump;
        // ChangeAni(null) is not permission to borrow SWAP01 or WAIT from
        // another action/form. Keep this live model's existing playback.
        if(requestedAnim==null&&!retainRawRequest)requestedAnim=resolveSourceCombatAnimation(entity,def,targetSlot);

        // Check if we need to switch animations
        if (targetSlot != animState.currentSlot || animState.needsInit
                || requestedAnim!=null&&!requestedAnim.equals(animState.currentAnimLoc)) {
            ResourceLocation animLoc = requestedAnim;

            if (retainRawRequest) {
                animState.needsInit=false;
                if(!noBoostEndWrite){
                String missingKey=nativeNullRanged?entity.getUnitId()+":"+entity.getSourceRangedInitDisposition():entity.getTransformSourceUnitId()+":"
                        +entity.getTransformAnimationAction()+":native-null-handle";
                if(!missingKey.equals(animState.lastMissingAnimationKey)) {
                    LOGGER.info("Unit '{}' exact live-bank transform action '{}' is absent; adapter retains current playback; native null completion remains open",
                            entity.getTransformSourceUnitId(),entity.getTransformAnimationAction());
                    animState.lastMissingAnimationKey=missingKey;
                }
                }
            } else if (animLoc == null && targetSlot == AnimationSlot.SWAP01) {
                animLoc = def.getAnimationLocation(AnimationSlot.WAIT_01);
                String missingKey = def.getUnitId() + ":swap01-source-absent";
                if (!missingKey.equals(animState.lastMissingAnimationKey)) {
                    LOGGER.warn(
                            "Unit '{}' source model has no swap01; using source wait_01 as an explicit "
                                    + "stability adapter while transform animation parity remains open",
                            def.getUnitId());
                    animState.lastMissingAnimationKey = missingKey;
                }
            }

            if (animLoc == null && !retainRawRequest) {
                String missingKey = def.getUnitId() + ":" + targetSlot.getId();
                boolean sourceNullItemAnimation = targetSlot == AnimationSlot.ITEM_THROW
                        && "source-null-item-animation-immediate-release-runtime".equals(
                                def.getMovementRuntime().get("itemUse.claimStatus"));
                if (sourceNullItemAnimation) {
                    // original client 0x00694640 intentionally sets its null-animation
                    // completion flag; keep the already-rendered pose unchanged.
                    animState.needsInit = false;
                    if (!missingKey.equals(animState.lastMissingAnimationKey)) {
                        LOGGER.info("Unit '{}' uses source-null item animation slot '{}'",
                                def.getUnitId(), targetSlot.getId());
                        animState.lastMissingAnimationKey = missingKey;
                    }
                } else if (!missingKey.equals(animState.lastMissingAnimationKey)) {
                    LOGGER.error("Unit '{}' has no generated animation for slot '{}'",
                            def.getUnitId(), targetSlot.getId());
                    animState.lastMissingAnimationKey = missingKey;
                }
            } else if (animLoc != null) {
                if(dev.capsulearena.combat.SourceCombatEventObservation.watches(entity.getUUID()))
                    dev.capsulearena.combat.SourceCombatEventObservation.entity("client","animation-lookup-begin",entity.getUUID(),entity.getOrdinaryReactionContact(),null,
                            entity.level().getGameTime(),entity.tickCount,0,java.util.Map.of("animation",animLoc.toString()));
                AnimationClip clip = ArenaAnimationManager.getClip(animLoc);
                if(dev.capsulearena.combat.SourceCombatEventObservation.watches(entity.getUUID()))
                    dev.capsulearena.combat.SourceCombatEventObservation.entity("client","animation-lookup-end",entity.getUUID(),entity.getOrdinaryReactionContact(),null,
                            entity.level().getGameTime(),entity.tickCount,0,java.util.Map.of("animation",animLoc.toString(),"found",clip!=null));
                if (clip != null && dev.capsulearena.client.animation.SourceAnimationClock.requiresRestart(
                        animState.needsInit, animState.mixer.getPrimary().getClip() == clip,
                        animState.mixer.getPrimary().isLooping(), shouldLoop)) {
                    // BF27B0 admits a blend only from a nonempty raw slot.
                    // CNode current SQT belongs to this live model, not the
                    // temporary clip binding cleared on R. Explicit new plays
                    // may replay the same ANI; control1 retains it instead.
                    // 6C0FB0 calls C55FF0 -> BEAC90 before its preparation
                    // ChangeAni. Raw slots are empty, although CNode world/SQT
                    // history stays owned. BF27B0 does not blend an empty slot.
                    boolean clearedRangedPreparation=entity.getSyncedAttackFsmState()==AttackState.SPECIAL_RANGED_ATTACK
                            &&"sp_ranged_combo".equals(entity.getCombatAnimationToken());
                    boolean returningFromPartition = animState.lastPartitionActive
                            && animState.sourceMovementClock.getClip() == clip
                            && animState.sourcePartition != null
                            && animState.sourcePartition.enabled();
                    float preservedLegFrame = returningFromPartition
                            ? animState.sourceMovementClock.getCurrentFrame() : 0.0f;
                    animState.sourceTransitionSqtSnapshot = clearedRangedPreparation||restoreRetainedJump
                            ||restoreJumpClock&&jumpAuthority.sourceUpdate()>0?null:playbackModel.nodes()
                            .snapshotForAnimationPlay(clip, !animState.needsInit,animState.mixer.getPrimary().getClip());
                    animState.sourceTransitionElapsedSeconds = 0.0f;
                    animState.sourceTransitionDurationSeconds=sourceOrdinaryRangedInit(entity,def)?0.01f:CROSSFADE_DURATION;
                    animState.sourceTransitionActive =
                            animState.sourceTransitionSqtSnapshot != null;
                    animState.mixer.playImmediate(clip, shouldLoop,
                            animationPlaybackRate(entity, def, targetSlot));
                    if (returningFromPartition) {
                        var moveSnap = animState.sourceMovementClock.snapshot();
                        animState.mixer.getPrimary().restore(new dev.capsulearena.client.animation.AnimationState.Snapshot(
                                clip, shouldLoop, animationPlaybackRate(entity, def, targetSlot), 1.0f,
                                preservedLegFrame, !shouldLoop && preservedLegFrame >= clip.getFrameCount() - 1.0f,
                                moveSnap.speedSchedule()));
                        animState.upperOnlyExitTransition = true;
                        animState.legResetPreventedCount++;
                        animState.lastExitPreservedLegFrame = preservedLegFrame;
                    } else {
                        animState.upperOnlyExitTransition = false;
                    }
                    animState.playbackEpoch++;
                    animState.currentSlot = targetSlot;
                    animState.currentAnimLoc = animLoc;
                    animState.needsInit = false;
                }
                if (clip != null) {
                    // STAY -> DASH/RUN can select the same authoritative ANI.
                    // Keep its clock and OBS cursor; only the semantic slot/rate changes.
                    animState.currentSlot = targetSlot;
                    animState.currentAnimLoc = animLoc;
                    animState.mixer.getPrimary().updateRetainedControl(shouldLoop,
                            animationPlaybackRate(entity, def, targetSlot));
                }
            }
        }
        if (animState.currentSlot != null) {
            LAST_RENDERED_ANIMATION_SLOT.put(entity.getId(), animState.currentSlot);
        }
        if (animState.currentAnimLoc != null) {
            LAST_RENDERED_ANIMATION.put(entity.getId(), animState.currentAnimLoc);
        }

        playbackRate = nativeNullRanged||noBoostEndWrite?animState.mixer.getPrimary().getSpeed()
                :cinematicVictim!=null?1f:animationPlaybackRate(entity, def, animState.currentSlot);
        if(advancePresentation&&restoreJumpClock&&primary.getClip()!=null&&animState.currentAnimLoc!=null
                &&animState.currentAnimLoc.getPath().equals((ContentIdentity.root()+"/animations/")+jumpAuthority.animation()+".ani")){
            // Rehydrate the retained server cursor for a late tracker/reset.
            // This is not a new Range ChangeAni and must not replay old OBS
            // sounds/FX from frame zero before its authoritative admission age.
            primary.applySourceClockFrame(jumpAuthority.frame());
        }
        playbackModel.playback().enterOrUpdateExternal(animState.playbackEpoch,playbackRate);
        if(restoredModelPlayback)playbackModel.playback().reenterExternal(playbackRate);
        primary.setSpeed(playbackModel.playback().rate());
        primary.setSpeedSchedule(sourceDynamicPlayback(entity, def, animState));
        previousAnimationFrame = primary.getCurrentFrame();
        animState.obsPreviousAdvanceFrame = previousAnimationFrame;
        consumedPlaybackRate = primary.getSpeed();
        playbackCommandsBefore = playbackModel.playback().snapshot().commands();
        animationWasFinished = primary.isFinished();
        LAST_RENDERED_ANIMATION_RATE.put(entity.getId(), consumedPlaybackRate);
        var itemClock=entity.isSourceCombatItemActionActive()&&animState.currentSlot==AnimationSlot.ITEM_THROW
                ?dev.capsulearena.combat.SourceItemActionTimeline.get(def):null;
        reactionClock = cinematicVictim==null&&entity.isSourceReactionMovementLocked() ? entity.getSourceReactionProfile() : null;
        dev.capsulearena.combat.SourceActionTiming.Plan delayedActionClock=null;
        dev.capsulearena.combat.SourceActionTiming.Profile delayedActionProfile=null;
        int delayedActionFrames=0;
        singleActionDrawClock = false;
        animState.lastSingleActionClock = null;
        animState.loadedActionBinding = null;
        var delayedState=entity.getSyncedAttackFsmState();
        if(!nativeNullRanged&&entity.getAttackFSM()!=null&&reactionClock==null&&transformClock==null&&itemClock==null
                &&!animState.prediction.active()&&(delayedState==AttackState.MELEE_ATTACK
                ||delayedState==AttackState.RANGE_ATTACK||delayedState==AttackState.SNIPER_ATTACK
                ||dev.capsulearena.combat.AttackFSM.isSpecialState(delayedState)&&entity.isSourceRawActionClockOwned())) {
            var slot=entity.getAttackFSM().getWeaponSlot(entity.getCombatActiveSlot());
            delayedActionProfile =
                    dev.capsulearena.combat.SourceActionControlRegistry.get(
                            entity.getCombatPlaybackSourceModel(),
                            entity.getCombatPlaybackSourceAction(),
                            entity.getCombatPlaybackAnimationId());
            delayedActionFrames=entity.getCombatPlaybackSourceFrames();
            if (delayedActionProfile != null && delayedActionFrames > 0 && sourceOrdinaryRangedInit(entity, def)) {
                // Retain the immutable catalog with this renderer lifetime.
                // Cycling >64 concurrently visible models must not turn the
                // process-wide bounded LRU into an all-ANI parse every draw.
                var catalog = animState.loadedActionCatalogs.computeIfAbsent(entity.getCombatPlaybackSourceModel(),
                        dev.capsulearena.combat.SourceModelActionCatalog::packagedUnitModel);
                var selected = catalog.action(entity.getCombatPlaybackSourceAction());
                animState.loadedActionBinding = dev.capsulearena.combat.SourceLoadedActionBinding.verify(catalog, selected,
                        model.loadedAssetIdentity(), primary.getClip() == null ? null : primary.getClip().loadedAssetIdentity(),
                        primary.getClip() == null ? 0 : primary.getClip().getFrameCount(),
                        ArenaModelManager.cacheGeneration(), ArenaAnimationManager.cacheGeneration());
                if (animState.loadedActionBinding.matched()
                        && selected.inclusiveFrames() == delayedActionFrames
                        && selected.animation().equals(entity.getCombatPlaybackAnimationId())) {
                    // Canonical Common identity and the bytes actually parsed by
                    // both live loaders agree. This is still NOT raw authority.
                    delayedActionProfile = selected.profile();
                } else {
                    if (animState.loadedActionBinding.matched())
                        animState.loadedActionBinding = new dev.capsulearena.combat.SourceLoadedActionBinding.Result(
                                dev.capsulearena.combat.SourceLoadedActionBinding.Disposition.TRANSPORT_DOMAIN_DIFFER, null);
                    String key = catalog.modelResourcePath() + ":" + entity.getCombatPlaybackSourceAction()
                            + ":" + animState.loadedActionBinding.disposition() + ":" + animState.assetEpoch;
                    if (!key.equals(animState.lastRejectedLoadedActionKey)) {
                        LOGGER.warn("Unit '{}' cannot project the packaged ordinary action clock onto loaded assets ({}); "
                                + "retaining the noncanonical render adapter, not claiming source timing", entity.getUnitId(), key);
                        animState.lastRejectedLoadedActionKey = key;
                    }
                    delayedActionProfile = null; delayedActionFrames = 0;
                    animState.singleActionDrawClock.clear();
                }
            }
            if(delayedActionProfile!=null&&delayedActionFrames>0) {
                delayedActionClock = dev.capsulearena.combat.AttackFSM.isSpecialState(delayedState)&&entity.isSourceRawActionClockOwned()
                        ?dev.capsulearena.combat.SourceActionTiming.resolveSampled(delayedActionProfile,delayedActionFrames,
                            entity.getSourceCombatPlaybackEntryRate(),true)
                        :delayedActionProfile.hasStopDelays()
                        ? slot.getSourceSingleActionDrawTiming(
                                entity.getCombatPlaybackToken(),
                                entity.getSourceCombatPlaybackEntryRate())
                        : dev.capsulearena.combat.SourceActionTiming.resolveSampled(
                                delayedActionProfile, delayedActionFrames,
                                entity.getSourceCombatPlaybackEntryRate());
            }
            singleActionDrawClock = delayedActionClock != null;
            if (singleActionDrawClock && (primary.isLooping() || primary.getClip() == null
                    || primary.getClip().getFrameCount() != delayedActionFrames
                    || !delayedActionProfile.animation().equals(
                            entity.getCombatPlaybackAnimationId())))
                throw new IllegalStateException("single-action render clock has a different actual ANI/frame/loop domain");
        }
        if(entity.getAttackFSM()!=null&&(delayedState==AttackState.SPECIAL_RUSH_ATTACK||delayedState==AttackState.SPECIAL_RUSH_COMBO)) {
            var slot=entity.getAttackFSM().getWeaponSlot(entity.getCombatActiveSlot());
            var rushPlan=slot.getSourceRushActionTiming(entity.getCombatAnimationToken(),entity.getSourceCombatAnimationPlaybackRate());
            if(rushPlan!=null)delayedActionClock=rushPlan;
        }
        if(entity.getAttackFSM()!=null&&delayedState==AttackState.SPECIAL_RANGED_ATTACK
                &&"sp_ranged_combo".equals(entity.getCombatAnimationToken())){
            var slot=entity.getAttackFSM().getWeaponSlot(entity.getCombatActiveSlot());
            delayedActionClock=slot.getSourceRangedPreparationTiming(entity.getCombatAnimationToken(),entity.getSourceCombatAnimationPlaybackRate());
        }
        if(dev.capsulearena.combat.AttackFSM.isSpecialState(delayedState)&&delayedState!=AttackState.SPECIAL_HURT
                &&primary.getClip()!=null&&animState.currentAnimLoc!=null){
            String animation=animState.currentAnimLoc.getPath().replace((ContentIdentity.root()+"/animations/"),"").replace(".ani","");
            cinematicActionSample=dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sampleHeld(
                    animState.cinematicActionDrawClock,entity.getUnitId(),
                    def.getCombatWeapon(entity.getCombatActiveSlot()),entity.getSourceCinematicClock(),
                    entity.getCombatAnimationToken(),def.getModelId(),animation,primary.getClip().getFrameCount(),partialTick);
        }
        // Only advance from synchronized source updates. A late snapshot can
        // span a ClientLevel partial rollover; hold rather than rewind its age.
        if(advancePresentation)animState.reactionDrawSourceUpdates=Math.max(animState.reactionDrawSourceUpdates,
                dev.capsulearena.combat.SourceActionTiming.clientDrawSourceUpdates(entity.getSourceReactionUpdates(),partialTick));
        if(cinematicVictim!=null){
            if(!cinematicVictim.profile.animation().equals(animState.currentAnimLoc.getPath()
                    .replace((ContentIdentity.root()+"/animations/"),"").replace(".ani",""))
                    ||primary.getClip().getFrameCount()!=cinematicVictim.profile.frames())
                throw new IllegalStateException("captured0C bound ANI/frame domain differs");
            cinematicVictimSample=cinematicVictim.sample(partialTick);
            animState.mixer.update(0);
            primary.applySourceClockFrame(cinematicVictimSample.frame());
            primary.setSpeed(cinematicVictimSample.rate());
            playbackModel.playback().sampleClockRate(cinematicVictimSample.rate());
            animState.sourceTransitionElapsedSeconds=(float)(cinematicVictimSample.sourceUpdates()/60.0);
            LAST_RENDERED_ANIMATION_RATE.put(entity.getId(),cinematicVictimSample.rate());
        } else if (reactionClock != null) {
            if (!reactionClock.animation().equals(animState.currentAnimLoc.getPath().replace((ContentIdentity.root()+"/animations/"), "").replace(".ani", ""))
                    || primary.getClip().getFrameCount() != reactionClock.frames())
                throw new IllegalStateException("reaction source clock/ANI identity mismatch unit="+entity.getUnitId()
                        +" expected="+reactionClock.animation()+" actual="+animState.currentAnimLoc
                        +" fsm="+entity.getSyncedAttackFsmState()+" slot="+animState.currentSlot);
            double updates = animState.reactionDrawSourceUpdates;
            var sample = dev.capsulearena.combat.SourceReactionTimeline.atSourceUpdates(reactionClock,
                    entity.isSourceReactionKnockdown(), updates, entity.getSourceReactionResumeUpdate());
            animState.mixer.update(0);
            primary.applySourceClockFrame(dev.capsulearena.combat.SourceReactionTimeline.frameAtSourceUpdates(reactionClock,
                    entity.isSourceReactionKnockdown(), updates, entity.getSourceReactionResumeUpdate()));
            // Pause/resume is a literal BEAD70 writer after OBS PLAYRATE,
            // not an independent multiplier or a new ChangeAni/get-up clip.
            primary.setSpeed(sample.rate());
            playbackModel.playback().enterOrUpdateExternal(animState.playbackEpoch, sample.rate());
        } else if(transformClock!=null) {
            if(!transformClock.animation().equals(animState.currentAnimLoc.getPath().replace((ContentIdentity.root()+"/animations/"),"").replace(".ani",""))
                    ||primary.getClip().getFrameCount()!=transformClock.frames())throw new IllegalStateException("transform clock/ANI identity mismatch");
            animState.mixer.update(0);
            // Both manual and automatic ChangeAni starts own a client model
            // command. A coalesced server age/end cannot erase that program.
            // Initial/late-join state snapshots still use the replicated age,
            // never replaying an old start as a fresh notification.
            var automaticDraw=entity.sampleSourceAutoFormDraw(partialTick,inWorldRender);
            double updates=automaticDraw==null?dev.capsulearena.combat.SourceActionTiming.clientDrawSourceUpdates(
                    entity.getTransformSourceUpdates(),partialTick):automaticDraw.sourceUpdates();
            primary.applySourceClockFrame(Math.max(primary.getCurrentFrame(),
                    dev.capsulearena.combat.SourceTransformActionTimeline.frameAtSourceUpdates(
                            transformClock,entity.getTransformSourceInitialRate(),updates)));
        } else if(itemClock!=null&&!itemClock.nullHandle()) {
            if(primary.getClip().getFrameCount()!=itemClock.frames())throw new IllegalStateException("exact item clock/ANI frame domain differs");
            animState.mixer.update(0);
            double updates=dev.capsulearena.combat.SourceActionTiming.clientDrawSourceUpdates(
                    entity.getSourceCombatItemActionUpdates(),partialTick);
            primary.applySourceClockFrame(Math.max(primary.getCurrentFrame(),
                    dev.capsulearena.combat.SourceItemActionTimeline.frameAtSourceUpdates(itemClock,updates)));
        } else if(cinematicActionSample!=null){
            // SCP already owns the exact selected-action schedule, including
            // STOPDELAY. Project it; never start another render-delta timer.
            animState.mixer.update(0);
            primary.applySourceClockFrame(cinematicActionSample.frame());
            primary.setSpeed(cinematicActionSample.rate());
            playbackModel.playback().sampleClockRate(cinematicActionSample.rate());
            animState.sourceTransitionElapsedSeconds=(float)(cinematicActionSample.sourceUpdates()/60.0);
            LAST_RENDERED_ANIMATION_RATE.put(entity.getId(),cinematicActionSample.rate());
        } else if(delayedActionClock!=null) {
            var slot=entity.getAttackFSM().getWeaponSlot(entity.getCombatActiveSlot());
            if(delayedActionProfile != null
                    && !delayedActionProfile.animation().equals(
                    animState.currentAnimLoc.getPath().replace((ContentIdentity.root()+"/animations/"),"").replace(".ani","")))
                throw new IllegalStateException("delayed ordinary action/ANI identity mismatch");
            double updates;
            float sampledFrame;
            float rate;
            if (singleActionDrawClock) {
                var snapshot = entity.getReplicatedSourcePlaybackSnapshot();
                if (delayedActionProfile == null || snapshot == null)
                    throw new IllegalStateException("single-action render clock lost its raw playback snapshot");
                var sample = animState.singleActionDrawClock.sampleAuthoritative(
                        new dev.capsulearena.client.animation.SourceActionDrawClock.Epoch(entity.getUnitId(),
                                entity.getCombatPlaybackSequence(), delayedActionProfile.animation()),
                        delayedActionProfile, delayedActionFrames,
                        snapshot, partialTick);
                updates = sample.sourceUpdates(); sampledFrame = sample.frame(); rate = sample.rate();
            } else {
                updates = dev.capsulearena.combat.SourceActionTiming.clientDrawSourceUpdates(
                        entity.getOwnerAxisActionSourceUpdate(), partialTick);
                sampledFrame = delayedActionClock.delayedFrameAtSourceUpdates(updates);
                rate = delayedActionClock.delayedRateAtSourceUpdates(updates);
            }
            if(delayedState==AttackState.SPECIAL_RANGED_ATTACK&&"sp_ranged_combo".equals(entity.getCombatAnimationToken())){
                animState.rangedPreparationDrawSourceUpdates=Math.max(animState.rangedPreparationDrawSourceUpdates,updates);
                updates=animState.rangedPreparationDrawSourceUpdates;
                sampledFrame = delayedActionClock.delayedFrameAtSourceUpdates(updates);
                rate = delayedActionClock.delayedRateAtSourceUpdates(updates);
            }
            animState.mixer.update(0);
            // Local scoped prediction confirmation retains the already drawn
            // clip. Do not rewind it when the first authoritative age is behind.
            boolean predictionLead = singleActionDrawClock && delayedState == AttackState.SNIPER_ATTACK
                    && primary.getCurrentFrame() > sampledFrame;
            primary.applySourceClockFrame(dev.capsulearena.client.animation.SourceActionDrawClock.presentationFrame(
                    primary.getCurrentFrame(), sampledFrame, singleActionDrawClock && delayedState == AttackState.SNIPER_ATTACK));
            if (singleActionDrawClock) {
                animState.lastSingleActionClock = new SingleActionClockProbe(entity.level().getGameTime(), entity.getCombatActionSequence(),
                        animState.currentAnimLoc.getPath().replace((ContentIdentity.root()+"/animations/"), "").replace(".ani", ""),
                        entity.getReplicatedCombatAnimationSourceUpdates(),
                        partialTick, updates, sampledFrame, primary.getCurrentFrame(), rate, predictionLead,
                        animState.sourceTransitionDurationSeconds, animState.sourceTransitionActive);
                // RangeInit's literal .01 blend is already over by the first
                // .01667 source update. Late draws must not restart its blend age.
                animState.sourceTransitionElapsedSeconds =
                        (float) (updates / dev.capsulearena.combat.ArenaTimebase.SOURCE_UPDATES_PER_SECOND);
            }
            primary.setSpeed(rate);playbackModel.playback().sampleClockRate(rate);
            LAST_RENDERED_ANIMATION_RATE.put(entity.getId(),rate);
        } else if(sourceJumpPose||nativeNullRanged&&jumpAuthority!=null&&jumpAuthority.available()
                &&jumpAuthority.rawStartRetained()&&animState.currentAnimLoc!=null
                &&animState.currentAnimLoc.getPath().equals((ContentIdentity.root()+"/animations/")+jumpAuthority.animation()+".ani")){
            var profile=dev.capsulearena.movement.SourceJumpActionTimeline.get(entity.getUnitId());
            var authorityAnimation=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                    (ContentIdentity.root()+"/animations/")+jumpAuthority.animation()+".ani");
            if(profile==null||!profile.model().equals(jumpAuthority.model())
                    ||!profile.animation().equals(jumpAuthority.animation())||primary.getClip()==null
                    ||!authorityAnimation.equals(animState.currentAnimLoc)
                    ||ArenaAnimationManager.getClip(authorityAnimation)!=primary.getClip()
                    ||primary.getClip().getFrameCount()!=profile.frames())
                throw new IllegalStateException("Jump authority renderer ANI/frame binding differs");
            // Sample the server-owned raw cursor, including its retained Start
            // terminal. Never switch to jump_02 just because pending Jump is3,
            // nor extrapolate an unobserved future terminal from render delta.
            animState.mixer.update(0);primary.applySourceClockFrame(jumpAuthority.frame());
            primary.setSpeed(jumpAuthority.rate());
            playbackModel.playback().sampleClockRate(jumpAuthority.rate());
            LAST_RENDERED_ANIMATION_RATE.put(entity.getId(),jumpAuthority.rate());
            entity.acknowledgeSourceJumpPresentation(jumpAuthority);
        } else animState.mixer.update(deltaTicks);
        } // one scheduled MODEL command/clock transaction
        LAST_RENDERED_ANIMATION_FRAME.put(entity.getId(), primary.getCurrentFrame());
        float transitionWeight = 1.0f;
        if (animState.sourceTransitionActive) {
            // The sampled source age already includes this draw's partial
            // interval. Adding renderer delta again would finish .1 melee /
            // sniper blends early, or restart a late-admitted blend at zero.
            if (advancePresentation&&!singleActionDrawClock&&cinematicVictim==null&&cinematicActionSample==null) animState.sourceTransitionElapsedSeconds +=
                    deltaTicks / dev.capsulearena.client.animation.AnimationState.MC_TPS;
            transitionWeight = Math.clamp(
                    animState.sourceTransitionElapsedSeconds / animState.sourceTransitionDurationSeconds,
                    0.0f, 1.0f);
        }
        LAST_RENDERED_TRANSITION_WEIGHT.put(entity.getId(), transitionWeight);

        SourceStealthVisualRuntime.Audience stealthAudience =
                sourceStealthAudience(entity);
        var opacityModel=animState.formAppearance.resolve(def.getUnitId(),model,model::getSourceMaterials);
        var opacityControl=opacityModel.fade();
        boolean phaseEvading = entity.isSourcePhaseEvadeActive();
        float stealthTargetAlpha = phaseEvading
                ? dev.capsulearena.combat.SourcePhaseEvadeRuntime.viewerOpacity(
                        stealthAudience == SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY)
                : SourceStealthVisualRuntime.targetAlpha(entity.getSourceStealthState(), stealthAudience);
        var stealthProducer=entity.getSourceStealthState().producer();
        boolean writesOpacity=entity.getSourceStealthState().active()
                &&stealthProducer!=dev.capsulearena.combat.SourceStealthRuntime.Producer.ITEM_FEATURE_37_LEADER_JAMMING;
        if (phaseEvading) {
            if (advancePresentation) {
                opacityControl.program(stealthTargetAlpha, stealthTargetAlpha, 0.0f);
                animState.phaseEvadeActive = true;
            }
            LAST_RENDERED_PHASE_EVADE_ALPHA.put(entity.getId(), stealthTargetAlpha);
        } else {
            if (advancePresentation && animState.phaseEvadeActive) {
                opacityControl.program(SourceStealthVisualRuntime.OPAQUE_ALPHA,
                        SourceStealthVisualRuntime.OPAQUE_ALPHA, 0.0f);
                animState.phaseEvadeActive = false;
            }
            LAST_RENDERED_PHASE_EVADE_ALPHA.remove(entity.getId());
        }
        if(advancePresentation && !phaseEvading){
        opacityControl.consumeUnitProducer(writesOpacity,stealthProducer+"/"+stealthAudience+"/"+stealthTargetAlpha,
                stealthTargetAlpha,SourceStealthVisualRuntime.ALPHA_PER_SOURCE_UPDATE);
        // Do not fold these event-owned writes into the per-unit stealth key:
        // that would immediately overwrite .1 with the item's base0, or replay
        // a skipped HurtInit when an item/audience changes mid-reaction.
        // Ordinary MC world is the supported host scene adapter, NOT a proved
        // business-name mapping of native497E50. Cinematic/parented scenes stay
        // outside this new admission, and an old form cannot write the new one.
        if(def.getUnitId().equals(entity.getSourceReactionUnit()))
            opacityControl.consumeItemReaction(entity.getSourceReactionSequence(),
                    SourceStealthVisualRuntime.itemReactionRevealing(entity.getSourceReactionStage()),
                    SourceStealthVisualRuntime.itemReactionAdmitted(entity.getSourceStealthState(),stealthAudience,
                            cinematicVictim==null&&parentLink==null,entity.isSourceReactionKnockdown(),
                            entity.getCurrentSourceUnitStatus().getSourceRaw()));
        }
        // Existing 60-Hz opacity/hurt age is a separate writer domain. This
        // MC presentation-clock repair does not relabel it as native time.
        long stealthSourceUpdate = SourceStealthVisualRuntime.sourceUpdateIndex(entity.tickCount, partialTick);
        if (advancePresentation&&animState.lastStealthSourceUpdate < 0L) {
            animState.lastStealthSourceUpdate = stealthSourceUpdate;
        } else if(advancePresentation) {
            long elapsed = Math.max(0L,
                    stealthSourceUpdate - animState.lastStealthSourceUpdate);
            opacityControl.advance(elapsed);
            animState.lastStealthSourceUpdate = stealthSourceUpdate;
        }
        if (advancePresentation && cinematicVictim == null && parentLink == null) {
            sampleStealthDetection(entity, partialTick, animState, opacityControl);
        }
        animState.stealthAlpha=opacityControl.current();
        LAST_RENDERED_STEALTH_ALPHA.put(entity.getId(), animState.stealthAlpha);
        LAST_RENDERED_STEALTH_TARGET_ALPHA.put(entity.getId(), stealthTargetAlpha);
        if(advancePresentation){
        long hurtElapsed = animState.lastHurtOpacitySourceUpdate < 0L ? 0L
                : Math.max(0L, stealthSourceUpdate - animState.lastHurtOpacitySourceUpdate);
        animState.hurtOpacity = SourceModelRootOpacityRuntime.advance(
                animState.hurtOpacity, entity.getCurrentSourceUnitStatus(), hurtElapsed);
        if (entity.getCurrentSourceUnitStatus() == dev.capsulearena.combat.SourceUnitHurtState.KNOCKDOWN
                && entity.isSourceReactionKnockdown() && entity.getSourceReactionProfile() != null) {
            // This is a unit-status owner, not the old ANI's replay. A new
            // Transform can retire that ANI before its pause/get-up terminal.
            int counter = entity.getSourceReactionOpacityCounter();
            animState.hurtOpacity = new SourceModelRootOpacityRuntime.Sample(counter,
                    SourceModelRootOpacityRuntime.factorForCounter(counter), entity.getCurrentSourceUnitStatus());
        }
        animState.lastHurtOpacitySourceUpdate = stealthSourceUpdate;
        }
        Vec3 renderPos = entity.getPosition(partialTick);
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vec3 cameraForward = new Vec3(camera.getLookVector());
        Vec3 cameraDelta = renderPos.subtract(camera.getPosition());
        float projectedDepthRaw = SourceModelDistanceOpacityRuntime.projectedDepthRaw(
                cameraDelta.x, cameraDelta.y, cameraDelta.z,
                cameraForward.x, cameraForward.y, cameraForward.z);
        var distanceOpacity = SourceModelDistanceOpacityRuntime.evaluate(
                projectedDepthRaw, 0, true, false,
                SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE);
        float submittedDistanceOpacity = SourceModelDistanceOpacityRuntime
                .queueEquivalentFactor(distanceOpacity.factorEC());
        LAST_RENDERED_HURT_OPACITY_368.put(entity.getId(), animState.hurtOpacity.factor368());
        LAST_RENDERED_DISTANCE_OPACITY_EC.put(entity.getId(), distanceOpacity.factorEC());
        if(advancePresentation)updateSourceMovementLayer(entity,def,model,animState,deltaTicks,restoredModelPlayback,partialTick,true);

        // Resolve the current model root independently of ANI materialization.
        // Effect first Init must see this root and the PRECEDING cached nodes.
        UnitDefinition originDefinition=UnitRegistry.getUnit(entity.getModelOriginFormId());
        if(originDefinition==null)return;
        BakedArenaModel originModel=ArenaModelManager.getModel(originDefinition.getModelLocation());
        if(originModel==null)return;
        ResourceLocation idleLocation=originDefinition.getAnimationLocation(AnimationSlot.WAIT_01);
        AnimationClip idleReference=idleLocation==null?null:ArenaAnimationManager.getClip(idleLocation);
        if(animState.floorAnchor==null||animState.floorAnchorModel!=originModel||animState.floorAnchorClip!=idleReference){
            animState.floorAnchor=dev.capsulearena.client.animation.SourceModelFloorAnchor.resolve(originModel,idleReference);
            animState.floorAnchorModel=originModel;animState.floorAnchorClip=idleReference;animState.floorAnchorCalculations++;
        }
        float floorMinY=animState.floorAnchor.minimumY();
        String visibilityKey=def.getUnitId()+"/"+modelLoc;
        var visibilityState=animState.weaponVisibility.computeIfAbsent(visibilityKey,ignored->new dev.capsulearena.vfx.SourceWeaponVisibilityState(
                model.getAllBones().stream().map(b->new dev.capsulearena.vfx.SourceWeaponVisibility.Node(b.name,b.parentIdx)).toList()));
        if(advancePresentation&&animState.sourceFormSelectionRefresh){visibilityState.invalidateSelection();animState.sourceFormSelectionRefresh=false;}
        float[] modelRootWorld=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshRoot(scale,entityYaw,floorMinY,renderPos.x,renderPos.y,renderPos.z);
        var suppliedParent=dev.capsulearena.client.render.SourceCinematicModelParenting.parentMatrix(entity.getId());
        if(suppliedParent!=null)modelRootWorld=dev.capsulearena.client.render.SourceCinematicParentMatrix.childMeshRoot(suppliedParent,scale);
        if(advancePresentation)prepareObsModelEvents(entity,def,model,modelLoc,animState);
        else{animState.materials=playbackModel.materials();animState.materialsModel=model;}
        int displayedWeapon=entity.getSourceFormVisualWeaponSlot();
        if(advancePresentation){
            visibilityState.updateShieldCrash(def.getGuardProfile().shieldId(),entity.isActiveFormShieldCrashed());
            var beamMantleRule=dev.capsulearena.combat.SourceCombatMechanics.beamMantle(def.getUnitId());
            visibilityState.updateBeamMantle(beamMantleRule==null?List.of():beamMantleRule.cloakNodes(),
                    entity.isSourceBeamMantleDepleted());
            visibilityState.update(def.getUnitId(),displayedWeapon,entity.getSyncedWeaponHudAmmoCurrent(displayedWeapon),
                    entity.getSyncedWeaponHudAmmoMax(displayedWeapon),entity.getSourceVisualWeaponBanks(),entity.isSourceAlternateCombatMode());
            visibilityState.consumeScript(entity.getSourceWeaponNodeScript(),def.getUnitId());
            if(entity.getSourceCinematicClock()==null)visibilityState.endRoleSelection();
            boolean roleChange=dev.capsulearena.client.render.SourceRoleWeaponNodeCalls.apply(entity,def.getUnitId(),visibilityState);
            MechVfx.consumeWeaponSelectionEffects(entity,visibilityState.takeAbsorbedSelectionChanges(),roleChange);
            animState.skillMaterials.synchronize(entity.getSourceActiveUnitSkillIds(),animState.formAppearance);
        }

        // Sample the pose from the mixer
        AnimationClip activeClip = animState.mixer.getPrimary().getClip();
        float diagnosticPlaybackRate=primary.getSpeed();
        animState.lastPartitionActive=false;
        if(activeClip!=null&&advancePresentation){
            animState.lastPartitionActive=sourceRangedOverlay(entity,def)
                    &&animState.sourcePartition!=null&&animState.sourcePartition.enabled()
                    &&animState.sourceMovementClock.getClip()!=null
                    &&animState.sourceRangedLayers.observe(entity.getCombatActionSequence(),entity.getSourceRangedInitMovementState(),animState.sourceMovementSlot.getId())
                    &&dev.capsulearena.client.animation.SourceAnimationSlotRouting.resolve(3,true,true,false,false).modelPart()==1;
        }
        long preLogicalRev = -1L;
        float[][] preLogicalWorld = null;
        float[][] preLogicalSqt = null;
        if(logicalModel&&advancePresentation){
            if(activeClip!=null&&(animState.binding==null||animState.binding.getClip()!=activeClip||animState.binding.getModel()!=model))
                animState.binding=new AnimationBinding(activeClip,model);
            binding=animState.binding;
            if(binding==null||binding.getModel()!=model)binding=AnimationBinding.sourceModelLoadedPose(model);
            preLogicalRev = playbackModel.nodes().revisions();
            preLogicalWorld = playbackModel.nodes().copyWorld();
            preLogicalSqt = playbackModel.nodes().copySourceSqt();
            binding.restoreCurrentWorldPose(preLogicalWorld);
            binding.restoreCurrentSourceSqtPose(preLogicalSqt);
            binding.setCinematicRenderRoot(suppliedParent==null?null:modelRootWorld);
            MechVfx.setAnimationBinding(entity.getId(),binding,model,scale,floorMinY,visibilityState,playbackModel);
            var upper=selectObsAnimationEvents(entity,def,model,modelLoc,animState);
            var lower=selectSourceMovementEvents(entity,def,model,animState,
                    upper==null?null:upper.currentAction(),upper!=null);
            var selections=new java.util.ArrayList<ObsEventProcessor.FrameSelection>();
            if(upper!=null&&upper.selection()!=null){requireSelectedAnimation(upper.selection(),animState.currentAnimLoc,primary.getClip());selections.add(upper.selection());}
            if(lower!=null&&lower.selection()!=null){requireSelectedAnimation(lower.selection(),animState.sourceMovementAnimation,animState.sourceMovementClock.getClip());selections.add(lower.selection());}
            var pass=MechVfx.prepareObsLogicalPass(entity,ordinaryBank,logicalFrame,selections,renderPos,entityYaw,modelRootWorld);
            try{
                // Publish the already-updated live model factors before its
                // children read the parent. This projection advances no clock.
                MechVfx.publishModelOpacityWithFade(entity.getId(),animState.hurtOpacity.factor368(),submittedDistanceOpacity,
                        opacityControl.current(),stealthSourceUpdate,opacityControl.snapshot().commands());
                pass.beginBase();
                if(upper!=null)upper.execute(entity,pass);
                if(lower!=null)lower.execute(entity,pass);
                pass.finish();
                if(upper!=null)upper.commit().run();
                if(lower!=null)lower.commit().run();
            }catch(RuntimeException|Error failure){ordinaryBank.fault();throw failure;}
        }
        // Preserve the actual preceding model history for the capture-only
        // reaction seam. Do not resample a pending historical journal window.
        float[][] reactionPreviousWorld=null,reactionPreviousSqt=null;
        long reactionHistoryRevisions=0;
        boolean reactionTransitionDraw=animState.sourceTransitionActive;
        if (activeClip != null && advancePresentation) {
            if (animState.pose == null || animState.pose.getBoneCount() < activeClip.getBoneCount()) {
                animState.pose = new SkeletonPose(activeClip.getBoneCount());
            }
            animState.mixer.sample(animState.pose);

            // Get or create the binding for this clip+model pair
            if (animState.binding == null || animState.binding.getClip() != activeClip
                    || animState.binding.getModel() != model) {
                animState.binding = new AnimationBinding(activeClip, model);
            }
            binding = animState.binding;

            // Apply the animation pose through the binding
            // CUnit6798F0 parks existing CModels. Each live model retains its
            // CNode+10 matrices; returning through R is not a new model load.
            // Serialized forward-parent reads must use this form's last update,
            // never another form's matrices or the resetForUnit load baseline.
            long nodeHistoryRevisions = playbackModel.nodes().revisions();
            boolean reusePreLogical = preLogicalWorld != null && nodeHistoryRevisions == preLogicalRev;
            float[][] previousWorld = reusePreLogical ? preLogicalWorld : playbackModel.nodes().copyWorld();
            float[][] previousSqt = reusePreLogical ? preLogicalSqt : playbackModel.nodes().copySourceSqt();
            reactionPreviousWorld=previousWorld;reactionPreviousSqt=previousSqt;
            reactionHistoryRevisions=nodeHistoryRevisions;
            binding.restoreCurrentSourceSqtPose(previousSqt);
            // Current C14080 reads AND writes CNode +1D4/+1E0/+1EC each
            // update. BECD30 supplies elapsed/duration, not a delta weight.
            // Reusing the switch-time snapshot on every draw is not this math.
            boolean sourceTransitionDraw = animState.sourceTransitionActive;
            if (sourceTransitionDraw) animState.sourceTransitionSqtSnapshot = previousSqt;
            if (animState.sourceMovementSnapshot != null) animState.sourceMovementSnapshot = previousSqt;
            boolean lowerTransitionDraw=animState.lastPartitionActive&&animState.sourceMovementSnapshot!=null;
            if(animState.lastPartitionActive){
                var lower=animState.sourceMovementClock.getClip();
                if(animState.sourceMovementPose==null||animState.sourceMovementPose.getBoneCount()!=lower.getBoneCount())
                    animState.sourceMovementPose=new SkeletonPose(lower.getBoneCount());
                animState.sourceMovementPose.computeFromClip(lower,animState.sourceMovementClock.getCurrentFrame());
                float lowerWeight=animState.sourceMovementSnapshot==null?1f:Math.clamp(animState.sourceMovementBlendSeconds/.1f,0f,1f);
                binding.applyPartitionToModel(animState.pose,lower,animState.sourceMovementPose,animState.sourcePartition,
                        previousWorld,animState.sourceTransitionActive?animState.sourceTransitionSqtSnapshot:null,transitionWeight,
                        animState.sourceMovementSnapshot,lowerWeight);
                if(lowerWeight>=1f)animState.sourceMovementSnapshot=null;
                if(transitionWeight>=1f){animState.sourceTransitionActive=false;animState.sourceTransitionSqtSnapshot=null;}
            } else if (animState.sourceTransitionActive && animState.upperOnlyExitTransition
                    && animState.sourcePartition != null && animState.sourcePartition.enabled()) {
                binding.applyPartitionToModel(animState.pose, activeClip, animState.pose, animState.sourcePartition,
                        previousWorld, animState.sourceTransitionSqtSnapshot, transitionWeight, null, 1.0f);
                SOURCE_TRANSITION_FRAME_COUNT.merge(entity.getId(), 1L, Long::sum);
                if (transitionWeight >= 1.0f) {
                    animState.sourceTransitionActive = false;
                    animState.sourceTransitionSqtSnapshot = null;
                    animState.upperOnlyExitTransition = false;
                }
            } else if (animState.sourceTransitionActive) {
                binding.applyTransitionToModel(animState.pose, previousWorld,
                        animState.sourceTransitionSqtSnapshot, transitionWeight);
                SOURCE_TRANSITION_FRAME_COUNT.merge(entity.getId(), 1L, Long::sum);
                if (transitionWeight >= 1.0f) {
                    animState.sourceTransitionActive = false;
                    animState.sourceTransitionSqtSnapshot = null;
                    animState.upperOnlyExitTransition = false;
                }
            } else {
                binding.applyToModel(animState.pose, previousWorld);
            }
            if (!animState.lastPartitionActive && activeClip == animState.sourceMovementClock.getClip()) {
                var moveSnap = animState.sourceMovementClock.snapshot();
                float syncedFrame = primary.getCurrentFrame();
                animState.sourceMovementClock.restore(new dev.capsulearena.client.animation.AnimationState.Snapshot(
                        activeClip, moveSnap.looping(), moveSnap.speed(), moveSnap.weight(),
                        syncedFrame, !moveSnap.looping() && syncedFrame >= activeClip.getFrameCount() - 1.0f,
                        moveSnap.speedSchedule()));
                animState.lastEntryPreservedLegFrame = syncedFrame;
            }
            boolean captureDiag = dev.capsulearena.util.ArenaTestFlags.captureDiagnostics();
            if(captureDiag)dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.observeNodeHistory(
                    entity,def.getUnitId(),playbackModel.id(),model,binding,previousWorld,nodeHistoryRevisions,
                    previousSqt,primary.getCurrentFrame(),sourceTransitionDraw,transitionWeight,animState.lastPartitionActive);
            dev.capsulearena.test.ArenaGlobalInitializationClientTest.observeFirstEvaluation(
                    entity,def,playbackModel,binding,previousWorld,previousSqt,sourceTransitionDraw,lowerTransitionDraw);
            playbackModel.nodes().capturePose(binding.copyCurrentWorldPose(),binding.copyCurrentSourceSqtPose(),activeClip);
        } else {
            // Render the retained cache, never replay ANI/transition evaluation
            // for a duplicate pass or preview. A never-evaluated model uses its
            // serialized load state; a restored form uses its own cached nodes.
            binding=animState.binding;
            if(binding==null||binding.getModel()!=model){
                binding=AnimationBinding.sourceModelLoadedPose(model);
                var retainedWorld=playbackModel.nodes().copyWorld();
                if(retainedWorld!=null)binding.restoreCurrentWorldPose(retainedWorld);
                binding.restoreCurrentSourceSqtPose(playbackModel.nodes().copySourceSqt());
            }
        }

        // =====================================================================
        // Fixed feet-origin from the declared wait_01 ANI. The first visible
        // pose may already be a jump, attack, transform or late tracking state.
        // Sampling this private reference must not advance/displace that pose.
        // =====================================================================

        // 6798F0/BF5540 copies world position as well as scale on R. Keep the
        // original MC feet conversion; measuring the new body here introduces
        // an extra translation that does not exist in the source copy.

        // =====================================================================
        // Extract bone world positions for VFX particle attachment.
        // Transforms bone-local positions through: floor offset → scale → DX→GL Z negate → yaw → entity pos
        // =====================================================================
        // Mutable native flags belong to one entity/form-model, never shared
        // Baked assets. Global initialization precedes weapon and action writes.
        if (binding != null) {
            binding.setCinematicRenderRoot(suppliedParent==null?null:modelRootWorld);
            extractBoosterPositions(entity, binding, scale, entityYaw, floorMinY, partialTick);
            extractWeaponPositions(entity, def, binding, scale, entityYaw, floorMinY, partialTick);
            // Provide binding to MechVfx for ArenaEffect bone attachment
            MechVfx.setAnimationBinding(entity.getId(), binding, model, scale, floorMinY, visibilityState,playbackModel);
        }
        if(advancePresentation&&reactionClock!=null&&binding!=null){
            var head=dev.capsulearena.client.SourceReactionClientRuntime.pendingHead(entity);
            if(head!=null){
                var sample=new dev.capsulearena.combat.SourceReactionRenderCapture.Sample(def.getUnitId(),
                        dev.capsulearena.combat.SourceReactionModelJournal.ProfileId.of(reactionClock),
                        entity.getSourceReactionSequence(),entity.getOrdinaryReactionContact(),animState.reactionDrawSourceUpdates,
                        Float.floatToRawIntBits(previousAnimationFrame),Float.floatToRawIntBits(primary.getCurrentFrame()),
                        Float.floatToRawIntBits(activeClip.getFrameCount()-1f),Float.floatToRawIntBits(diagnosticPlaybackRate));
                final var capturedBinding=binding;final var capturedPreviousWorld=reactionPreviousWorld;
                final var capturedPreviousSqt=reactionPreviousSqt;final long capturedHistoryRevisions=reactionHistoryRevisions;
                final float[] capturedRoot=modelRootWorld;final float capturedTransitionWeight=transitionWeight;
                dev.capsulearena.client.SourceReactionClientRuntime.offerRenderedContext(entity,head,sample,()->{
                    var profile=head.window().profile();
                    var catalog=animState.loadedActionCatalogs.computeIfAbsent(profile.model(),
                            dev.capsulearena.combat.SourceModelActionCatalog::packagedUnitModel);
                    var selected=catalog.action(profile.action());
                    var verified=dev.capsulearena.combat.SourceLoadedActionBinding.verify(catalog,selected,
                            model.loadedAssetIdentity(),activeClip.loadedAssetIdentity(),activeClip.getFrameCount(),
                            ArenaModelManager.cacheGeneration(),ArenaAnimationManager.cacheGeneration());
                    if(!verified.matched()||!selected.animation().equals(profile.animation())
                            ||selected.inclusiveFrames()!=profile.frames())throw new IllegalStateException("loaded reaction binding differs:"+verified.disposition());
                    if(UnitRegistry.contentGeneration()!=animState.assetEpoch.definitions()||!playbackModel.initialized())
                        throw new IllegalStateException("reaction model owner is stale or not initialized");
                    var store=model.getObsDataStore();var action=store.getAnimations().get(profile.action());
                    if(!store.hasCompleteCommonActionTable()||action==null||!action.getAnimationPath().equals(selected.sourceFilename()))
                        throw new IllegalStateException("actual reaction Common/action owner differs");
                    var pose=new dev.capsulearena.combat.SourceReactionRenderCapture.Pose(model.getAllBones().stream()
                            .map(b->new dev.capsulearena.combat.SourceReactionRenderCapture.Node(b.name,b.parentIdx)).toList(),
                            dev.capsulearena.combat.SourceReactionRenderCapture.bits(capturedBinding.copyCurrentWorldPose()),
                            dev.capsulearena.combat.SourceReactionRenderCapture.bits(capturedBinding.copyCurrentSourceSqtPose()),
                            dev.capsulearena.combat.SourceReactionRenderCapture.bits(capturedPreviousWorld),
                            dev.capsulearena.combat.SourceReactionRenderCapture.bits(capturedPreviousSqt),
                            dev.capsulearena.combat.SourceReactionRenderCapture.bits(capturedRoot),capturedHistoryRevisions,
                            reactionTransitionDraw,Float.floatToRawIntBits(capturedTransitionWeight),animState.lastPartitionActive);
                    return new dev.capsulearena.client.SourceReactionClientRuntime.RenderInputs(model,activeClip,store,action,catalog,selected,
                            model.loadedAssetIdentity(),activeClip.loadedAssetIdentity(),ArenaModelManager.cacheGeneration(),
                            ArenaAnimationManager.cacheGeneration(),UnitRegistry.contentGeneration(),animState.assetEpoch.definitions(),
                            animState.ownerGeneration,playbackModel.id(),animState.playbackEpoch,worldModelFrameSerial(),pose,
                            dev.capsulearena.combat.SourceReactionRenderCapture.rows(head.window(),action));
                });
            }
        }

        // Update VFX effect positions at render time (60 FPS) for smooth bone tracking.
        // Must happen AFTER extractBoosterPositions/extractWeaponPositions fill the caches.
        // SCP ChangeWeapon mutates native current selection during a cinematic,
        // but must not change the frozen action/animation owner above.
        // Ordinary C5CFC0 queries belong to a MODEL opportunity, not each
        // renderer invocation. Scheduled zero/baseline still query key zero;
        // no integer-frame dedup, historical replay or journal consumption.
        if (!logicalModel && binding != null && advancePresentation)
            dispatchObsAnimationEvents(entity, def, model, modelLoc, animState);
        if(!logicalModel&&binding!=null&&advancePresentation)dispatchSourceMovementEvents(entity,def,model,animState);
        // ThisUpdate has already advanced the frame. A crossed original
        // PLAYRATE command is the absolute rate for the NEXT advance.
        if(advancePresentation){
            primary.setSpeed(playbackModel.playback().rate());
            animState.sourceMovementClock.setSpeed(animState.sourceMovementPlayback.rate());
            if(binding!=null&&primary.getClip()!=null)animState.parkedPlayback.put(playbackModel,animState.captureModelPlayback());
        }
        if (Boolean.getBoolean("capsulearena.tests.enabled")) {
            animState.lastPlaybackAdvance = new PlaybackAdvanceProbe(animState.playbackEpoch,
                    previousAnimationFrame, primary.getCurrentFrame(), deltaTicks, consumedPlaybackRate,
                    primary.getSpeed(), primary.getClip() == null ? 0 : primary.getClip().getFrameCount() - 1,
                    primary.isLooping(), !animState.dynamicPlaybackSegments.isEmpty(), animationWasFinished,
                    playbackCommandsBefore, playbackModel.playback().snapshot().commands());
        }
        // OBS can change the start opacity in THIS logical update. Publish the
        // final single +388 channel before model and attached-effect submission.
        animState.stealthAlpha=opacityControl.current();
        float modelOpacity=animState.hurtOpacity.factor368()*submittedDistanceOpacity*animState.stealthAlpha;
        LAST_RENDERED_MODEL_OPACITY.put(entity.getId(),modelOpacity);
        LAST_RENDERED_STEALTH_ALPHA.put(entity.getId(),animState.stealthAlpha);
        if(advancePresentation){
        MechVfx.publishModelOpacityWithFade(entity.getId(),animState.hurtOpacity.factor368(),submittedDistanceOpacity,
                animState.stealthAlpha,stealthSourceUpdate,opacityControl.snapshot().commands());
        MechVfx.synchronizeSkillAttachments(entity,animState.formAppearance,renderPos,entityYaw);
        MechVfx.synchronizeSkillActivationFlashes(entity,animState.formAppearance,renderPos,entityYaw);
        MechVfx.synchronizeContactStatusEffects(entity, renderPos, entityYaw);
        MechVfx.synchronizeChargeEffects(entity,renderPos,entityYaw);
        }
        animState.materials.synchronizeDraw(submittedDistanceOpacity,animState.hurtOpacity.factor368(),
                animState.stealthAlpha,1f,1f,1f);
        if (inWorldRender && advancePresentation) {
            int crashSeq = entity.getSourceShieldCrashSequence();
            if (crashSeq != animState.lastShieldCrashSequence) {
                animState.lastShieldCrashSequence = crashSeq;
                if (entity.isAlive() && entity.isActiveFormShieldCrashed()) {
                    spawnShieldCrashEffects(entity, def, model, binding, scale, floorMinY, renderPos, entityYaw);
                }
            }
        }
        var weaponVisibility = visibilityState.snapshot();
        if(advancePresentation && (!phaseEvading || animState.stealthAlpha > 0.01f)){
        MechVfx.updateEffectPositionsFromRender(
                entity, def, model, displayedWeapon,
                renderPos, entityYaw, entity.getSyncedWeaponHudAmmoCurrent(displayedWeapon), weaponVisibility);
        MechVfx.updateDiveEffectFromRender(
                entity, entity.isSourceDiveInputHeld(), renderPos, entityYaw);
        MechVfx.updateTerrainBoostEffectsFromRender(entity, renderPos, entityYaw);
        MechVfx.updateStopEffectFromRender(entity, renderPos, entityYaw);
        MechVfx.updateCombatItemEffectFromRender(entity);
        }
        if (mesh == null) return;
        // Hidden-parent Push admission is independent of this frame's logical
        // Update. Never reuse a stale hide/show bit on a render-only draw.
        boolean captureDiag = dev.capsulearena.util.ArenaTestFlags.captureDiagnostics();
        if(inWorldRender){
            dev.capsulearena.vfx.ArenaSwordLightRuntime.updateRenderVisibility(entity.getId(),def,model,weaponVisibility);
            if(captureDiag)dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.observeQueueInput(entity,model,worldRenderFrame);
        }

        PoseStack poseStack = mesh.poseStack();
        MultiBufferSource bufferSource = mesh.buffers();
        int packedLight = mesh.light();
        poseStack.pushPose();
        if(suppliedParent==null)poseStack.mulPose(Axis.YP.rotationDegrees(-entityYaw));
        animState.lastHeading = new HeadingProbe(
                entity.yRotO, entity.getYRot(), entityYaw, partialTick,
                sourceMouseHeading, sourceYaw, sourceInputUpdate, ++animState.headingDrawSequence);
        if(suppliedParent==null){poseStack.scale(scale, scale, scale);poseStack.translate(0.0f, -floorMinY, 0.0f);}
        else {
            // Dispatcher supplied physical entity translation. Replace only the
            // model root; server collision/AI position is not changed.
            var physical=entity.getPosition(partialTick);poseStack.translate(-physical.x,-physical.y,-physical.z);
            poseStack.mulPose(new org.joml.Matrix4f().set(modelRootWorld));
        }

        // Unit primary texture RenderType for groups without a per-material texture.
        boolean sourceTranslucent = modelOpacity < 1.0f;
        // Source C569D0 derives RGB from the actual original material and its
        // source tint factors; +368 hurt/respawn changes alpha independently.
        // Vanilla hurtTime is an MC HP/event carrier, not an additional source
        // material writer. Do not mix Minecraft's red overlay into that output.
        int overlay = OverlayTexture.NO_OVERLAY;

        boolean shaderPackEmission = ShaderPackCompat.worldPass() && !ShaderPackCompat.shadowPass();

        PoseStack.Pose pose = poseStack.last();

        // =====================================================================
        // Render each bone's mesh groups
        // =====================================================================

        int weaponSlot = displayedWeapon;

        boolean sourceModelQueueEntered = distanceOpacity.factorEC() > 0.01f
                && animState.hurtOpacity.factor368() > 0.01f
                && (!phaseEvading || animState.stealthAlpha > 0.01f);
        if(inWorldRender)MechVfx.admitGlobalChildrenForRender(entity,def,model,playbackModel,weaponVisibility,sourceModelQueueEntered,displayedWeapon);
        java.util.List<String> visibilityDraws = captureDiag &&
                (dev.capsulearena.test.ArenaBareMetalFunnelTest.observesWeaponDraw(entity)
                || dev.capsulearena.test.ArenaFunnelLinkClientChecks.observes(entity)
                || dev.capsulearena.test.ArenaObsVisibilityClientChecks.observes(entity)
                || dev.capsulearena.test.ArenaNodePassClientChecks.observesVisibility(entity)
                || dev.capsulearena.test.ArenaWeaponSelectionClientTest.observes(entity)
                || dev.capsulearena.test.ArenaUnit11063VisibilityClientTest.observes(entity)
                || dev.capsulearena.test.ArenaBareMetalTransformTest.observesProductionDraw(entity)
                || dev.capsulearena.test.ArenaTransformWindowCorpusTest.observesProductionDraw(entity)
                || dev.capsulearena.test.ArenaBareMetalWeaponNodesTest.observes(entity)
                || dev.capsulearena.test.ArenaCinematicSelectionClientTest.observes(entity)
                || dev.capsulearena.test.ArenaCinematicSelectionClientTest.observesTarget(entity))
                        ? new java.util.ArrayList<>() : null;
        int cinematicVictimMeshGroups=0;
        RenderBatchScratch batchScratch = !captureDiag ? RENDER_BATCH_SCRATCH.get().begin() : null;
        for (BakedArenaModel.BakedBone bone : model.getMeshBones()) {
            if(captureDiag && dev.capsulearena.test.ArenaDeliveryClientTest.suppressShieldMeshForDiagnostic(entity)
                    &&java.util.Set.of("SLD_bit1","SLD_bit2","SLD_bit3").contains(bone.name))continue;
            if (!sourceModelQueueEntered
                    || !weaponVisibility.nodeVisible(model.sourceIndex(bone))) {
                continue;
            }

            // Get the world transform for this bone
            float[] worldTM;
            if (binding != null) {
                float[] corrected = binding.getCorrectedWorldTM(bone.name);
                worldTM = (corrected != null) ? corrected : bone.restWorldTM;
            } else {
                worldTM = bone.restWorldTM;
            }
            if (bone.meshGroups == null || bone.meshGroups.isEmpty()) continue;
            var boneNormal = ArenaVertexEmitter.sourceNormalTransform(worldTM);
            var nodePolicy = bone.nodePolicy;

            for (BakedArenaModel.BakedMeshGroup group : bone.meshGroups) {
                var liveMaterial=group.materialIndex>=0&&group.materialIndex<animState.materials.size()
                        ?animState.materials.draw(group.materialIndex):null;
                var projection=liveMaterial==null?null:
                        dev.capsulearena.client.render.SourceModelMaterialState.projectForMinecraftLighting(nodePolicy.submit(liveMaterial));
                // Resolve per-material texture, falling back to unit's primary texture
                boolean materialTranslucent=dev.capsulearena.client.render.SourceModelMaterialAlpha.translucent(
                        liveMaterial==null?group.sourceDiffuseAlpha:liveMaterial.diffuse().a(),liveMaterial==null?modelOpacity:1f);
                ResourceLocation groupTexture = group.resolveExistingGroupTexture();
                if (groupTexture != null) {
                    ArenaTextureManager.ensureRegistered(groupTexture);
                } else {
                    groupTexture = textureLoc;
                }
                ResourceLocation materialTexture=groupTexture;
                var emission=projection==null?dev.capsulearena.client.render.SourceModelMaterialState.Colour.ZERO:projection.emissive();
                if (nodePolicy.blend() != dev.capsulearena.client.render.SourceNodeRenderPolicy.Blend.NORMAL
                        && ShaderPackCompat.shadowPass()) {
                    continue;
                }
                if(captureDiag&&group.materialIndex>=0&&group.materialIndex<animState.materials.size())dev.capsulearena.test.ArenaSkillMaterialClientTest.observeDraw(
                        entity,bone.name,group.materialIndex,animState.materials.original(group.materialIndex),liveMaterial);
                RenderType groupRenderType=dev.capsulearena.client.render.ArenaRenderTypes.sourceModel(materialTexture,materialTranslucent,emission.r(),emission.g(),emission.b(),nodePolicy);

                // Diffuse keeps scene lighting; emission bypasses it in the shader.
                int light = projection==null&&group.emissive ? 0x00F000F0 : packedLight;
                if(captureDiag)
                    dev.capsulearena.test.ArenaDeliveryClientTest.observeShieldMeshDraw(entity,bone,group,worldTM,light);
                if(captureDiag)
                    dev.capsulearena.test.ArenaDeliveryClientTest.observeMaterialAlphaDraw(entity,bone,group,groupRenderType);

                boolean paired=captureDiag
                        &&dev.capsulearena.test.ArenaDeliveryClientTest.drawMaterialEmissionPair(entity,bone,group,worldTM,pose,bufferSource,
                        groupRenderType,dev.capsulearena.client.render.ArenaRenderTypes.sourceModel(materialTexture,materialTranslucent),
                        projection==null?group.color:projection.color(),light,overlay,emission);
                if(!paired&&captureDiag)paired=dev.capsulearena.test.ArenaModelNormalClientTest.drawPair(
                        entity,bone,group,worldTM,pose,bufferSource,groupRenderType,
                        projection==null?group.color:projection.color(),projection==null?modelOpacity:1f,light,overlay);
                boolean handledByShaderPackBlend = !paired && shaderPackEmission && inWorldRender
                        && nodePolicy.blend() != dev.capsulearena.client.render.SourceNodeRenderPolicy.Blend.NORMAL
                        && enqueueShaderPackBlendNode(materialTexture, group, pose, worldTM,
                                liveMaterial, projection == null ? group.color : projection.color(),
                                projection == null ? modelOpacity : liveMaterial.diffuse().a(),
                                emission, light, overlay, nodePolicy);
                if (!handledByShaderPackBlend) {
                    int submitColor = projection==null?group.color:projection.color();
                    float submitAlpha = projection==null?modelOpacity:1f;
                    if (batchScratch != null && !paired && group.faceCount > 0) {
                        if (!materialTranslucent && nodePolicy.blend() == dev.capsulearena.client.render.SourceNodeRenderPolicy.Blend.NORMAL) {
                            batchScratch.addOpaque(groupRenderType, group, worldTM, boneNormal, submitColor, submitAlpha, light);
                        } else {
                            batchScratch.addOrdered(groupRenderType, group, worldTM, boneNormal, submitColor, submitAlpha, light);
                        }
                    } else if(!paired) {
                        if (groupRenderType.mode() == com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES) {
                            ArenaVertexEmitter.emitTriangleGroup(bufferSource.getBuffer(groupRenderType), pose, group, worldTM,
                                    boneNormal, submitColor, submitAlpha, light, overlay);
                        } else {
                            ArenaVertexEmitter.emitGroup(bufferSource.getBuffer(groupRenderType), pose, group, worldTM,
                                    boneNormal, submitColor, submitAlpha, light, overlay);
                        }
                    }
                    if (shaderPackEmission && projection != null) {
                        int emissionColor = SourceModelMaterialAlpha.pack(emission.r(), emission.g(), emission.b(),
                                liveMaterial.diffuse().a());
                        if ((emissionColor & 0x00FFFFFF) != 0
                                && !(inWorldRender && ShaderPackModelEmission.enqueue(materialTexture,
                                        group, pose, worldTM, emissionColor, overlay, nodePolicy))) {
                            if (batchScratch != null) {
                                batchScratch.addOrdered(RenderType.eyes(materialTexture), group, worldTM, boneNormal, emissionColor, 1.0f, LightTexture.FULL_BRIGHT);
                            } else {
                                ArenaVertexEmitter.emitGroup(bufferSource.getBuffer(RenderType.eyes(materialTexture)), pose,
                                        group, worldTM, boneNormal, emissionColor, 1.0f, LightTexture.FULL_BRIGHT, overlay);
                            }
                        }
                    }
                }
                if(captureDiag)dev.capsulearena.test.ArenaStreakSubmissionTrace.model(
                        entity.getId(),def.getUnitId(),bone.name,materialTexture.toString(),group,worldTM,pose,
                        projection==null?group.color:projection.color());
                if(group.faceCount>0)cinematicVictimMeshGroups++;
                if(captureDiag)dev.capsulearena.test.ArenaCreativeMechPlacementClientTest.observeMeshDraw(entity);
                if(captureDiag)
                    dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.observeMaterial(entity, group.materialIndex, liveMaterial);
                if(captureDiag)
                    dev.capsulearena.test.ArenaNodePassClientChecks.observeDraw(entity,bone,group,liveMaterial,
                            projection==null?group.color:projection.color(),groupRenderType,nodePolicy,worldTM,
                            binding==null?"no-active-clip":binding.getBoneBindingStatus(bone.name));
                if(captureDiag)
                    dev.capsulearena.test.ArenaDeliveryClientTest.observeMaterialObsDraw(entity,bone,group,liveMaterial,
                            projection==null?group.color:projection.color(),light);
            }
            if (visibilityDraws != null && !bone.meshGroups.isEmpty())
                visibilityDraws.add(bone.name);
        }
        if (batchScratch != null) {
            batchScratch.flush(bufferSource, pose, overlay);
        }
        if (visibilityDraws != null && dev.capsulearena.test.ArenaBareMetalFunnelTest.observesWeaponDraw(entity))
            dev.capsulearena.test.ArenaBareMetalFunnelTest.observeWeaponDraw(entity, weaponSlot, visibilityDraws);
        if (visibilityDraws != null && dev.capsulearena.test.ArenaFunnelLinkClientChecks.observes(entity))
            dev.capsulearena.test.ArenaFunnelLinkClientChecks.observe(entity, weaponSlot, visibilityDraws);
        if (visibilityDraws != null && dev.capsulearena.test.ArenaObsVisibilityClientChecks.observes(entity))
            dev.capsulearena.test.ArenaObsVisibilityClientChecks.observe(entity, weaponSlot, visibilityDraws, model, weaponVisibility);
        if (visibilityDraws != null && dev.capsulearena.test.ArenaBareMetalWeaponNodesTest.observes(entity))
            dev.capsulearena.test.ArenaBareMetalWeaponNodesTest.observe(entity, visibilityDraws, model, weaponVisibility);
        if(visibilityDraws!=null&&dev.capsulearena.test.ArenaWeaponSelectionClientTest.observes(entity))
            dev.capsulearena.test.ArenaWeaponSelectionClientTest.observe(entity,weaponSlot,visibilityDraws,model,weaponVisibility);
        if(visibilityDraws!=null&&dev.capsulearena.test.ArenaUnit11063VisibilityClientTest.observes(entity))
            dev.capsulearena.test.ArenaUnit11063VisibilityClientTest.observe(entity,visibilityDraws,model,weaponVisibility);
        if(visibilityDraws!=null&&dev.capsulearena.test.ArenaNodePassClientChecks.observesVisibility(entity))
            dev.capsulearena.test.ArenaNodePassClientChecks.observeVisibility(entity,model,weaponVisibility,
                    visibilityDraws,animState.obsActionName,primary.getCurrentFrame());

        poseStack.popPose();
        if(cinematicVictim!=null&&cinematicVictimSample!=null)
            dev.capsulearena.client.render.SourceCinematicVictimReactions.draw(cinematicVictim,
                    new dev.capsulearena.client.render.SourceCinematicVictimReactions.Draw(rendererInstanceId,
                            animState.playbackEpoch,animState.obsPlaybackEpoch,entity.level().getGameTime(),entity.tickCount,
                            cinematicVictimSample.sourceUpdates(),previousAnimationFrame,primary.getCurrentFrame(),
                            cinematicVictimSample.rate(),modelLoc.toString(),animState.currentAnimLoc.toString(),
                            animState.obsActionName,cinematicVictimMeshGroups));
        if(captureDiag)dev.capsulearena.test.ArenaCinematicSelectionClientTest.observeTargetRoot(entity,parentLink,modelRootWorld,suppliedParent,scale,visibilityDraws==null?List.of():visibilityDraws);
        if (captureDiag) {
            animState.recordActionDraw(entity, primary);
            if(dev.capsulearena.combat.SourceCombatEventObservation.watches(entity.getUUID()))
                dev.capsulearena.combat.SourceCombatEventObservation.entity("client","unit-model-submitted",entity.getUUID(),entity.getOrdinaryReactionContact(),null,
                        entity.level().getGameTime(),entity.tickCount,0,java.util.Map.of(
                                "entityId",entity.getId(),"model",modelLoc.toString(),"animation",animState.currentAnimLoc==null?"":animState.currentAnimLoc.toString(),
                                "obsAction",animState.obsActionName==null?"":animState.obsActionName,"frame",primary.getCurrentFrame(),
                                "reactionSequence",entity.getSourceReactionSequence(),"reactionUpdates",entity.getSourceReactionUpdates(),
                                "reactionFrame",entity.getSourceReactionFrame(),"reactionLocked",entity.isSourceReactionMovementLocked()));
            if(visibilityDraws!=null)dev.capsulearena.test.ArenaCinematicSelectionClientTest.observeDraw(entity,model,weaponVisibility,visibilityDraws,binding,modelRootWorld);
            dev.capsulearena.test.ArenaParkedAnimationClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaGlobalInitializationClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaEffectResourceIdentityClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaModelFadeClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaModelPlayRateClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaAssetReloadClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaActionTimingClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaPrimaryBurstClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaAttackMembersClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaRangedLuaClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaCreateFangClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaRangedMultiClientTest.observeDraw(entity);
            dev.capsulearena.test.ArenaBareMetalHitReactionTest.observeReactionDraw(entity,partialTick,binding);
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeDraw(entity,partialTick);
            dev.capsulearena.test.ArenaRushPulseClientTest.observeDraw(entity,partialTick);
            dev.capsulearena.test.ArenaItemActionTimingClientTest.observeDraw(entity);
            if(dev.capsulearena.test.ArenaTransformWindowCorpusTest.observesProductionDraw(entity))
                dev.capsulearena.test.ArenaTransformWindowCorpusTest.observeProductionDraw(entity,def,modelLoc,
                        animState.currentAnimLoc,animState.obsActionName,primary.getCurrentFrame(),
                        binding!=null&&binding.isCurrentRenderedPoseFinite(),weaponSlot,
                        visibilityDraws==null?List.of():visibilityDraws,MechVfx.bindingMatchesModel(entity.getId(),model),partialTick,scale);
            if(dev.capsulearena.test.ArenaBareMetalTransformTest.observesProductionDraw(entity))
                dev.capsulearena.test.ArenaBareMetalTransformTest.observeProductionDraw(entity,def,modelLoc,
                        animState.currentAnimLoc,animState.obsActionName,primary.getCurrentFrame(),
                        binding!=null&&binding.isCurrentRenderedPoseFinite(),weaponSlot,
                        visibilityDraws==null?List.of():visibilityDraws,MechVfx.bindingMatchesModel(entity.getId(),model));
        }
        if(dev.capsulearena.test.ArenaBareMetalSniperMatrixTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios","")) && animState.currentAnimLoc!=null)
            dev.capsulearena.test.ArenaBareMetalSniperMatrixTest.rendered(entity,animState.currentAnimLoc.toString(),consumedPlaybackRate,
                    animState.mixer.getPrimary().getCurrentFrame(),activeClip!=null?activeClip.getFrameCount():0,binding!=null && binding.isCurrentRenderedPoseFinite(),animState.prediction.active());
        super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        if(inWorldRender)animState.lastWorldRenderFrame=worldRenderFrame;
        for(var target:dev.capsulearena.client.render.SourceCinematicModelParenting.children(entity)) {
            var childLink=dev.capsulearena.client.render.SourceCinematicModelParenting.binding(target);
            float[] node=childLink==null?null:binding.getSourceNodeWorldTMExact(childLink.node());if(node==null)continue;
            var nodeWorld=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshNode(modelRootWorld,node);
            var relative=target.getPosition(partialTick).subtract(entity.getPosition(partialTick));
            try(var permit=dev.capsulearena.client.render.SourceCinematicModelParenting.enter(target.getId(),nodeWorld)){
                var dispatcher=Minecraft.getInstance().getEntityRenderDispatcher();
                dispatcher.render(target,relative.x,relative.y,relative.z,target.getYRot(),partialTick,poseStack,bufferSource,dispatcher.getPackedLightCoords(target,partialTick));
            }catch(Exception exception){throw new IllegalStateException("source cinematic target model render failed",exception);}
        }
    }

    @Override public boolean shouldRender(UnitEntity entity,net.minecraft.client.renderer.culling.Frustum frustum,double x,double y,double z){
        if(!dev.capsulearena.client.render.SourceCinematicModelParenting.children(entity).isEmpty())return true;
        return super.shouldRender(entity,frustum,x,y,z);
    }

    private UnitDefinition resolveUnitDefinition(UnitEntity entity) {
        // animationCarrierUnitId is an ANI/OBS resource source, not the body
        // to render.  The committed UNIT_ID owns the actual transformed form.
        // For the native immediate-before-animation branch, however, the
        // source swaps its alternate CUnit controller before the first
        // change_ma frame.  S2C ordering can deliver the movement envelope one
        // frame before UNIT_ID, so resolve the latched target edge explicitly
        // instead of drawing one stale source-form frame.  The source form is
        // latched at request time; never derive it from the current form's
        // reciprocal edge because immediate transforms have already published
        // the target UNIT_ID and that derivation flips the body back.
        String unitId = entity.getUnitId();
        if(!entity.getSourceAutoFormVisualBody().isBlank())unitId=entity.getSourceAutoFormVisualBody();
        if (entity.getMovementState() == UnitEntity.STATE_TRANSFORM) {
            String source = entity.getTransformSourceUnitId();
            String latchedTarget = entity.getTransformTargetUnitId();
            boolean immediateTransform = source != null && !source.isBlank()
                    && entity.getTransformCommitTick() == 0;
            if (immediateTransform && latchedTarget != null && !latchedTarget.isBlank()
                    && (unitId.equals(source) || !unitId.equals(latchedTarget))) {
                unitId = latchedTarget;
            }
        }
        UnitDefinition def = UnitRegistry.getUnit(unitId);
        if (def != null) {
            LAST_RESOLVED_BODY_UNIT.put(entity.getId(), def.getUnitId());
            return def;
        }

        SourceLiveUnitModelState animState = getOrCreateAnimState(entity);
        if (!unitId.equals(animState.lastMissingUnitId)) {
            LOGGER.error("Skipping render for unknown unit id '{}'", unitId);
            animState.lastMissingUnitId = unitId;
        }
        return null;
    }

    private static boolean isSourcePairedFormSwap(String previous, String current) {
        var before = previous == null ? null : dev.capsulearena.combat.SourceWeaponBank.definition(previous);
        var after = dev.capsulearena.combat.SourceWeaponBank.definition(current);
        return (before != null && before.alternateFormId().equals(current))
                || (after != null && after.alternateFormId().equals(previous));
    }

    private static UnitDefinition resolveTransformCarrierDefinition(UnitEntity entity) {
        if (entity == null || entity.getMovementState() != UnitEntity.STATE_TRANSFORM
                || entity.getTransformAnimationAction().isBlank()) return null;
        String carrierId = entity.getTransformVisualUnitId();
        return carrierId == null || carrierId.isBlank()
                ? null : UnitRegistry.getUnit(carrierId);
    }

    private static SourceStealthVisualRuntime.Audience sourceStealthAudience(
            UnitEntity entity) {
        var viewer = Minecraft.getInstance().player;
        if (viewer == null) return SourceStealthVisualRuntime.Audience.ENEMY;
        var pilot = entity.getControllingPassenger();
        if (viewer.getVehicle() == entity || pilot == viewer
                || entity.isAlliedTo(viewer)
                || (pilot != null && pilot.isAlliedTo(viewer))) {
            return SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY;
        }
        return SourceStealthVisualRuntime.Audience.ENEMY;
    }

    private static void sampleStealthDetection(UnitEntity target, float partialTick,
            SourceLiveUnitModelState modelState, dev.capsulearena.client.render.SourceModelFadeState opacity) {
        var player = Minecraft.getInstance().player;
        if (player == null || !(player.getVehicle() instanceof UnitEntity observer)
                || target == observer || observer.isAlliedTo(target)) return;
        // Shared world game time adapts the source scene clock. Several render
        // passes in a single game interval cannot issue additional writes.
        long sourceUpdate = target.level().getGameTime() * SourceStealthRuntime.SOURCE_UPDATES_PER_MINECRAFT_TICK
                + SourceStealthVisualRuntime.sourceUpdateIndex(0, partialTick);
        long scan = SourceStealthVisualRuntime.lastDetectionUpdate(sourceUpdate);
        long previous = modelState.lastStealthDetectionUpdate;
        modelState.lastStealthDetectionUpdate = sourceUpdate;
        if (scan <= previous || (previous < 0L && scan != sourceUpdate)) return;
        boolean customDetection = observer.getSourceCustomGaugeInputs().customFeatures()
                .query(SourceStealthVisualRuntime.CUSTOM_DETECTION_FEATURE) == SourceGaugeRuntime.Truth.YES;
        if ((!observer.hasSourceStealthDetection() && !customDetection)
                || !SourceStealthVisualRuntime.detectionAdmitsTarget(
                        target.getSourceAdmittedActiveFeatureMask(), target.getVisualMovementFsmState())) return;
        double range = SourceStealthVisualRuntime.DETECTION_RANGE_BLOCKS;
        boolean near = observer.getPosition(partialTick).distanceToSqr(target.getPosition(partialTick)) <= range * range;
        float delta = SourceStealthVisualRuntime.ALPHA_PER_SOURCE_UPDATE;
        opacity.program(-1, near ? SourceStealthVisualRuntime.DETECTED_STEALTH_ALPHA : 0.0f, near ? delta : -delta);
    }

    // =========================================================================
    // Per-entity animation state
    // =========================================================================

    /**
     * Holds the animation state for a single entity instance.
     * Tracks the mixer, current slot, and pose buffer.
     */
    /** Borrow the actual world/entity/asset lifetime, independent of renderer identity. */
    private SourceLiveUnitModelState getOrCreateAnimState(UnitEntity entity) {
        return SourceLiveUnitModelRegistry.borrow(entity);
    }

    /** Enqueue SCREEN/ADDITIVE mesh groups directly into the shader-pack post-pass to avoid opaque black quads under entityTranslucentEmissive. */
    private static boolean enqueueShaderPackBlendNode(
            ResourceLocation texture, BakedArenaModel.BakedMeshGroup group, PoseStack.Pose pose, float[] worldTM,
            dev.capsulearena.client.render.SourceModelMaterialState.Material liveMaterial,
            int diffuseArgb, float alpha, dev.capsulearena.client.render.SourceModelMaterialState.Colour emission,
            int packedLight, int overlay, dev.capsulearena.client.render.SourceNodeRenderPolicy nodePolicy) {
        float lightFactor = Math.max(0.15f, Math.max(LightTexture.block(packedLight), LightTexture.sky(packedLight)) / 15.0f);
        float dr, dg, db;
        if (liveMaterial != null) {
            var submitted = nodePolicy.submit(liveMaterial).diffuse();
            dr = submitted.r();
            dg = submitted.g();
            db = submitted.b();
        } else {
            dr = ((diffuseArgb >>> 16) & 0xFF) / 255.0f;
            dg = ((diffuseArgb >>> 8) & 0xFF) / 255.0f;
            db = (diffuseArgb & 0xFF) / 255.0f;
        }
        float r = Math.min(1.0f, dr * lightFactor + emission.r());
        float g = Math.min(1.0f, dg * lightFactor + emission.g());
        float b = Math.min(1.0f, db * lightFactor + emission.b());
        int color = SourceModelMaterialAlpha.pack(r, g, b, alpha);
        return ShaderPackModelEmission.enqueue(texture, group, pose, worldTM, color, overlay, nodePolicy);
    }

    /** Source client 0x0067BC70 / 0x0067BE90: spawn fxrs\0446.zfx (scale 1.0) at each resolved shield bone world origin. */
    private static void spawnShieldCrashEffects(
            UnitEntity entity, UnitDefinition def, BakedArenaModel model, AnimationBinding binding,
            float modelScale, float floorMinY, Vec3 renderPos, float entityYaw) {
        String shieldId = def.getGuardProfile().shieldId();
        if (shieldId == null || shieldId.isBlank()) return;
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        dev.capsulearena.vfx.ArenaEffectDef fxDef = manager.getOrLoadEffectDef("Fxrs\\0446.zfx");
        if (fxDef == null) return;
        double yawRad = Math.toRadians(-entityYaw);
        double cos = Math.cos(yawRad);
        double sin = Math.sin(yawRad);
        for (String token : shieldId.split(";")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) continue;
            BakedArenaModel.BakedBone bone = model.getSourceNodeByExactName(trimmed);
            if (bone == null) continue;
            float[] corrected = binding != null ? binding.getCorrectedWorldTM(bone.name) : null;
            float[] worldTM = corrected != null ? corrected : bone.restWorldTM;
            double bx = worldTM[12] * modelScale;
            double by = (worldTM[13] - floorMinY) * modelScale;
            double bz = -worldTM[14] * modelScale;
            Vec3 pos = renderPos.add(bx * cos + bz * sin, by, -bx * sin + bz * cos);
            int id = manager.createEffect(fxDef, entity.getId(), pos);
            var effect = manager.getEffect(id);
            if (effect != null) {
                effect.setSourceAttachmentTransform(Vec3.ZERO, Vec3.ZERO, new Vec3(1.0, 1.0, 1.0));
            }
            SHIELD_CRASH_EFFECT_COUNT.merge(entity.getId(), 1, Integer::sum);
            LAST_SHIELD_CRASH_EFFECT_ID.put(entity.getId(), id);
        }
    }

    private static void prepareObsModelEvents(UnitEntity entity, UnitDefinition definition, BakedArenaModel model,
                                              ResourceLocation modelLoc, SourceLiveUnitModelState animState) {
        if (!modelLoc.equals(animState.obsModelLoc)||animState.materialsModel!=model) {
            animState.obsModelLoc = modelLoc;
            animState.obsAnimLoc = null;
            animState.obsSlot = null;
            animState.obsActionName = null;
            animState.obsFrame = -1;
            animState.globalObsProcessed = false;
            animState.materialsModel=model;
        }
        var bank = animState.formAppearance.resolve(definition.getUnitId(), model, model::getSourceMaterials);
        animState.materials = bank.materials();
        if (!bank.initialized()) {
            dev.capsulearena.client.audio.SourceUnitAudio.prepare(entity);
            initializeSourceFormModel(entity, definition, model);
        }
        animState.globalObsProcessed = bank.initialized();
    }

    private static void dispatchObsAnimationEvents(UnitEntity entity,UnitDefinition definition,BakedArenaModel model,
                                                   ResourceLocation modelLoc,
                                                   SourceLiveUnitModelState animState) {
        var plan=selectObsAnimationEvents(entity,definition,model,modelLoc,animState);
        if(plan!=null){plan.execute(entity,null);plan.commit().run();}
    }
    private record ObsDispatchPlan(ObsEventProcessor.FrameSelection selection,ObsAnimationData currentAction,String owner,ObsDataStore store,
            boolean stop,List<ObsAnimationData> incoming,
            java.util.function.Consumer<java.util.List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> observer,
            java.util.function.Consumer<List<ObsAnimationData.FrameEvent>> commitRows,Runnable commit) {
        void execute(UnitEntity actor,MechVfx.PreparedObsLogicalPass pass){
            if(stop)MechVfx.stopAnimationEffects(actor.getId(),owner,store,incoming);
            var rows=selection==null?List.<ObsAnimationData.FrameEvent>of()
                    :ObsEventProcessor.INSTANCE.processSelectedFrame(actor,selection,owner,pass,observer);
            commitRows.accept(rows);
        }
    }
    private static ObsDispatchPlan selectObsAnimationEvents(UnitEntity entity,UnitDefinition definition,BakedArenaModel model,
                                                   ResourceLocation modelLoc,SourceLiveUnitModelState animState) {
        animState.lastObsDispatch = null;
        animState.lastObsFrameQuery = null;
        ObsDataStore visualStore = model.getObsDataStore();
        String soundOwnerForm = definition.getUnitId();
        if (animState.currentAnimLoc == null || animState.currentSlot == null) return null;
        boolean transforming=entity.getMovementState()==UnitEntity.STATE_TRANSFORM
                &&!entity.getTransformAnimationAction().isBlank();
        if (transforming) {
            UnitDefinition carrier = resolveTransformCarrierDefinition(entity);
            if (carrier != null) soundOwnerForm = carrier.getUnitId();
            if (carrier != null && !carrier.getModelLocation().equals(modelLoc)) {
                BakedArenaModel carrierModel = ArenaModelManager.getModel(carrier.getModelLocation());
                if (carrierModel != null) visualStore = carrierModel.getObsDataStore();
            }
        }
        if (visualStore.getAnimations().isEmpty()) return null;
        AttackState syncedState = entity.getSyncedAttackFsmState();
        boolean hitReaction = syncedState == AttackState.HURT_FLINCH
                || syncedState == AttackState.KNOCKDOWN
                || syncedState == AttackState.SPECIAL_HURT
                || syncedState == AttackState.STUNNED;
        // Hit reactions are movement/animation slots, not weapon actions. The
        // server intentionally leaves the synchronized combat token at the
        // previous action (normally "idle"), so resolving OBS through the
        // active weapon would bind wait_01 and defer the victim sound until
        // the reaction has already returned to IDLE. Native CModelObs starts
        // the reaction's own action in the same render window as the state
        // packet; use the resolved reaction slot as the exact OBS action key.
        var meleeStart = animState.lastLocalMeleeStart;
        boolean predictedExactAction = !transforming && !hitReaction && meleeStart == null
                && animState.prediction.active() && animState.prediction.fallbackSlot() != null;
        String token=transforming?entity.getTransformAnimationAction():
                hitReaction ? animState.currentSlot.getId()
                : meleeStart != null ? meleeStart.token()
                : predictedExactAction ? animState.prediction.fallbackSlot().getId()
                : animState.prediction.active()?"snipe_fire":entity.getCombatPlaybackToken();
        if(!transforming&&!predictedExactAction&&(token==null||token.isBlank()
                ||meleeStart==null&&entity.getSyncedAttackFsmState()==AttackState.IDLE))token=animState.currentSlot.getId();
        // TransformInit plays the form carrier's change_ma/change_ms OBS action,
        // not the selected weapon's swap/idle action over that ANI.
        UnitDefinition.CombatWeapon weapon=(transforming||predictedExactAction)?null:definition.getCombatWeapon(
                meleeStart == null ? entity.getCombatActiveSlot() : meleeStart.slot());
        UnitDefinition.ClientRushPresentation rush = attributedRushPresentation(entity, definition);
        String actionName = rush != null && "sp_rush".equals(token)
                ? rush.actionNames().get(0)
                : rush != null && "sp_rush_combo".equals(token)
                ? rush.actionNames().get(1)
                : weapon != null ? weapon.getSourceObsAction(token) : null;
        if(entity.isSourceRangedRawRetained()){
            String retained=entity.getCombatPlaybackSourceAction();
            String retainedAnimation=entity.getCombatPlaybackAnimationId();
            actionName=retained!=null&&!retained.isBlank()&&retainedAnimation!=null
                    &&animState.currentAnimLoc.getPath().equals((ContentIdentity.root()+"/animations/")+retainedAnimation+".ani")
                    ?retained:animState.currentSlot.getId();
            // The failed new weapon lookup owns no replacement OBS/carrier.
            weapon=null;
        }
        var itemAction=animState.currentSlot==AnimationSlot.ITEM_THROW&&entity.isSourceCombatItemActionActive()
                ?dev.capsulearena.combat.SourceItemActionTimeline.get(definition):null;
        if(itemAction!=null&&!itemAction.nullHandle())actionName=itemAction.action();
        var movingRanged=sourceMovingRangedAnimation(entity,definition);
        if(movingRanged!=null&&movingRanged.animation().equals(animState.currentAnimLoc))actionName=movingRanged.action();
        var jumpAuthority=animState.jumpDrawSnapshot;
        if(jumpAuthority!=null&&jumpAuthority.available()&&jumpAuthority.rawStartRetained()
                &&animState.currentAnimLoc.getPath().equals((ContentIdentity.root()+"/animations/")+jumpAuthority.animation()+".ani"))
            actionName="jump_01";
        if(actionName==null||actionName.isBlank())actionName=token;
        ObsDataStore actionStore=visualStore;
        String carrier=weapon!=null?weapon.getSourceAnimationCarrierModel(token):null;
        if(carrier!=null&&!carrier.isBlank()&&!carrier.equals(definition.getModelId())) {
            actionStore = ArenaModelManager.getActionCarrier(carrier);
            // A declared source carrier is mandatory. The visual model may
            // carry a different action under the same name; never substitute it.
            if (actionStore == null) return null;
        }

        boolean changedAnimation = animState.playbackEpoch != animState.obsPlaybackEpoch
                || !animState.currentAnimLoc.equals(animState.obsAnimLoc)
                || !actionName.equals(animState.obsActionName);
        float frame = animState.mixer.getPrimary().getCurrentFrame();
        float prevFrame = animState.obsPreviousAdvanceFrame;
        int terminal = animState.mixer.getPrimary().getClip().getNumFrames();
        // C59700 consumes this update's BEFE50 float receipt. A changed action
        // does not imply a rewind; a retained/promoted slot can start above zero.
        // On wrap, C5CFC0 does not dispatch a synthetic tail/head interval.
        ObsAnimationBinding obsBinding = ObsAnimationBinding.getOrCreate(
                animState.currentAnimLoc, actionStore, actionName);
        var programs=new java.util.ArrayList<ObsAnimationData>();
        if (changedAnimation) {
            if(obsBinding.getObsData()!=null)programs.add(obsBinding.getObsData());
            if(animState.lastPartitionActive&&animState.sourceMovementSlot!=null){
                var lower=model.getObsDataStore().getAnimations().get(animState.sourceMovementSlot.getId());if(lower!=null)programs.add(lower);
            }
        }
        String modelOwner = dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(soundOwnerForm);
        boolean repeatedJumpDraw=jumpAuthority!=null&&animState.jumpObsEpoch==jumpAuthority.epoch()
                &&animState.jumpObsSourceStep==jumpAuthority.sourceStep();
        java.util.function.Consumer<java.util.List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> selectionObserver=null;
        if(inWorldRender&&hitReaction){
            final var selectedStore=actionStore;final long selectedEpoch=animState.playbackEpoch;
            final long selectedHostFrame=worldModelFrameSerial();final String selectedForm=soundOwnerForm;
            selectionObserver=rows->{
                dev.capsulearena.client.SourceReactionClientRuntime.inspectActualReactionResources(entity,selectedForm,model,
                        selectedStore,obsBinding.getObsData(),selectedEpoch,selectedHostFrame,rows);
                dev.capsulearena.client.SourceReactionClientRuntime.observeLegacySelection(entity,obsBinding,
                        selectedStore,modelOwner,prevFrame,frame,terminal,selectedEpoch,selectedHostFrame,rows);
            };
        }
        var selection=repeatedJumpDraw?null:ObsEventProcessor.INSTANCE.selectFrame(entity,obsBinding.getObsData(),actionStore,frame,prevFrame,terminal);
        final String selectedActionName=actionName,selectedCarrier=carrier;
        var selectedLocation=animState.currentAnimLoc;var selectedSlot=animState.currentSlot;long selectedPlaybackEpoch=animState.playbackEpoch;
        return new ObsDispatchPlan(selection,obsBinding.getObsData(),modelOwner,actionStore,changedAnimation,List.copyOf(programs),selectionObserver,dispatched->{
        if(dev.capsulearena.combat.SourceCombatEventObservation.watches(entity.getUUID()))
            dev.capsulearena.combat.SourceCombatEventObservation.entity("client","unit-obs-query",entity.getUUID(),entity.getOrdinaryReactionContact(),null,
                    entity.level().getGameTime(),entity.tickCount,0,java.util.Map.of("action",selectedActionName,"animation",selectedLocation.toString(),
                            "previousFrame",prevFrame,"currentFrame",frame,"eventFrames",dispatched.stream().map(ObsAnimationData.FrameEvent::sourceFrame).toList()));
        if (Boolean.getBoolean("capsulearena.tests.enabled")) {
            animState.lastObsDispatch = new ObsDispatchProbe(
                    selectedCarrier == null || selectedCarrier.isBlank() ? definition.getModelId() : selectedCarrier,
                    selectedActionName, selectedLocation, obsBinding.getObsData());
            animState.lastObsFrameQuery = frameQueryProbe(selectedActionName, selectedLocation, modelOwner,
                    prevFrame, frame, terminal, dispatched);
        }

        },()->{
        if(jumpAuthority!=null){animState.jumpObsEpoch=jumpAuthority.epoch();animState.jumpObsSourceStep=jumpAuthority.sourceStep();}
        animState.obsAnimLoc = selectedLocation;
        animState.obsSlot = selectedSlot;
        animState.obsActionName=selectedActionName;
        animState.obsFrame = (int) frame;
        animState.obsPlaybackEpoch = selectedPlaybackEpoch;
        });
    }
    private static void dispatchSourceMovementEvents(UnitEntity entity,UnitDefinition definition,BakedArenaModel model,SourceLiveUnitModelState state){
        var plan=selectSourceMovementEvents(entity,definition,model,state,null,false);
        if(plan!=null){plan.execute(entity,null);plan.commit().run();}
    }
    private static void requireSelectedAnimation(ObsEventProcessor.FrameSelection selection,ResourceLocation location,AnimationClip clip){
        if(selection.action()==null)return; // explicit no-OBS route, no alternate lookup
        String path=location.getPath();String id=path.substring(path.lastIndexOf('/')+1);
        if(clip==null||clip.loadedAssetIdentity()==null||selection.terminal()!=clip.getNumFrames()
                ||!dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(selection.action(),id))
            throw new IllegalStateException("selected live ANI/Common action domains differ: "+location+" "+selection.action().getAnimationName()+" [clip="+(clip!=null)+" identity="+(clip!=null&&clip.loadedAssetIdentity()!=null)+" terminal="+selection.terminal()+" frames="+(clip==null?-1:clip.getNumFrames())+" sameAnimation="+dev.capsulearena.client.render.SourcePreparedModelBank.sameAnimation(selection.action(),id)+"]");
    }
    private static ObsDispatchPlan selectSourceMovementEvents(UnitEntity entity,UnitDefinition definition,BakedArenaModel model,SourceLiveUnitModelState state,ObsAnimationData incomingUpper,boolean primaryPlanned){
        state.lastSourceMovementObsFrameQuery=null;
        float frame=state.sourceMovementClock.getCurrentFrame();
        var location=state.sourceMovementAnimation;var slot=state.sourceMovementSlot;
        String modelOwner=dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(definition.getUnitId());
        var store=model.getObsDataStore();var entry=state.formAppearance.get(definition.getUnitId());
        if(entry==null)throw new IllegalStateException("movement OBS has no live model entry");
        var upper=primaryPlanned?incomingUpper:state.lastObsDispatch!=null?state.lastObsDispatch.data():store.getAnimations().get(state.obsActionName);
        var lower=slot==null?null:store.getAnimations().get(slot.getId());
        boolean lowerActive=location!=null&&slot!=null&&lower!=null&&state.lastPartitionActive&&!location.equals(state.currentAnimLoc);
        var identity=new dev.capsulearena.client.render.SourceModelAppearanceBank.Entry.LowerObsIdentity(lowerActive,
                lowerActive?lower.getAnimationName():"",lowerActive?location.toString():"",lowerActive?state.sourceMovementEpoch:0);
        boolean changed=!identity.equals(entry.lowerObs());
        Runnable commit=()->{state.sourceMovementObsAnimation=location;state.sourceMovementObsFrame=(int)frame;entry.commitLowerObs(identity);};
        var programs=new java.util.ArrayList<ObsAnimationData>();if(upper!=null)programs.add(upper);if(lowerActive)programs.add(lower);
        // BF1F60 emits only one receipt when both raw model animation indices
        // coincide. Never replay the same action through the second slot.
        if(!lowerActive)
            return new ObsDispatchPlan(null,null,modelOwner,store,changed,List.copyOf(programs),null,rows->{},commit);
        float previous=state.sourceMovementObsPreviousAdvanceFrame;
        int terminal=state.sourceMovementClock.getClip().getNumFrames();
        var selection=ObsEventProcessor.INSTANCE.selectFrame(entity,lower,store,frame,previous,terminal);
        return new ObsDispatchPlan(selection,lower,modelOwner,store,changed,List.copyOf(programs),null,dispatched->{
        if(Boolean.getBoolean("capsulearena.tests.enabled"))state.lastSourceMovementObsFrameQuery=frameQueryProbe(
                slot.getId(),location,modelOwner,previous,frame,terminal,dispatched);
        },commit);
    }

    private static UnitDefinition.ClientRushPresentation attributedRushPresentation(
            UnitEntity entity, UnitDefinition definition) {
        if (definition == null || definition.getServerRushProfile() == null
                || !entity.getActiveCombatProfileId().startsWith("server-rush-")) return null;
        UnitDefinition.ServerRushProfile profile = definition.getServerRushProfile();
        UnitDefinition.ClientRushPresentation presentation = profile.clientPresentation();
        return presentation != null
                && presentation.isAttributedClientCarrier(profile.weaponId())
                && presentation.actionNames().size() >= 2 ? presentation : null;
    }

    private static List<AnimationState.SpeedSegment> sourceDynamicPlayback(
            UnitEntity entity, UnitDefinition definition, SourceLiveUnitModelState state) {
        String token = entity.getCombatAnimationToken();
        UnitDefinition.ClientRushPresentation presentation =
                attributedRushPresentation(entity, definition);
        String key = presentation == null ? "" : entity.getActiveCombatProfileId() + "|" + token;
        if (key.equals(state.dynamicPlaybackKey)) return state.dynamicPlaybackSegments;
        state.dynamicPlaybackKey = key;
        if (presentation == null || token == null) {
            state.dynamicPlaybackSegments = List.of();
            return state.dynamicPlaybackSegments;
        }
        state.dynamicPlaybackSegments = presentation.sourceDynamicPlayback()
                .getOrDefault(token, List.of()).stream()
                .map(segment -> new AnimationState.SpeedSegment(
                        segment.firstFrame(), segment.endFrameExclusive(),
                        segment.playRate()))
                .toList();
        return state.dynamicPlaybackSegments;
    }

    // =========================================================================
    // Booster bone position extraction for VFX
    // =========================================================================

    /** Bone names for thruster nozzles (defined in the original skeleton). */
    private static final String[] BOOSTER_BONES = {
            "booster_01", "booster_02", "booster_03",
            "booster_04", "booster_05", "booster_06"
    };

    /**
     * Extract world-space positions and thrust directions for booster bones.
     * Called each render frame; cached positions are read by {@link MechVfx}.
     * <p>
     * Transform chain: bone WorldTM (model space) → floor offset → scale → DX→GL Z negate → yaw rotation → entity position.
     * Thrust direction = bone's local -Z axis (nozzle exit direction), converted DX→GL, rotated by entity yaw.
     */
    private static void extractBoosterPositions(UnitEntity entity, AnimationBinding binding,
                                                 float scale, float entityYaw, float floorMinY,
                                                 float partialTick) {
        double yawRad = Math.toRadians(-entityYaw);
        double cosY = Math.cos(yawRad);
        double sinY = Math.sin(yawRad);

        // Use interpolated entity position for smooth render-time tracking
        Vec3 interpPos = entity.getPosition(partialTick);
        double ex = interpPos.x;
        double ey = interpPos.y;
        double ez = interpPos.z;

        double[][] positions = new double[BOOSTER_BONES.length][];
        int found = 0;

        for (int i = 0; i < BOOSTER_BONES.length; i++) {
            float[] wt = binding.getCorrectedWorldTM(BOOSTER_BONES[i]);
            if (wt == null) continue;

            // Bone position in model space (DX row-major: translation at [12,13,14])
            // DX→GL: negate Z component
            double bx = wt[12] * scale;
            double by = (wt[13] - floorMinY) * scale;
            double bz = -wt[14] * scale;

            // Rotate by entity yaw to get world offset (GL right-handed Y rotation)
            double wx = bx * cosY + bz * sinY;
            double wz = -bx * sinY + bz * cosY;

            // Thrust direction = bone's local -Z axis (DX row-major: Z axis at [8,9,10])
            // Then DX→GL: negate the Z component of the resulting direction
            double dx = -wt[8];
            double dy = -wt[9];
            double dz = wt[10];  // -(-wt[10]) after DX→GL Z negation
            // Normalize
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len > 0.001) { dx /= len; dy /= len; dz /= len; }

            // Rotate direction by entity yaw (GL right-handed Y rotation)
            double wdx = dx * cosY + dz * sinY;
            double wdz = -dx * sinY + dz * cosY;

            positions[i] = new double[]{
                    ex + wx, ey + by, ez + wz,  // world position
                    wdx, dy, wdz                 // thrust direction
            };
            found++;
        }

        if (found > 0) {
            MechVfx.setBoosterPositions(entity.getId(), positions);
        }
        // Diagnostic: log booster bone positions occasionally
        if (LOGGER.isDebugEnabled() && (entity.tickCount == 1 || entity.tickCount % 400 == 0)) {
            LOGGER.debug("[extractBoosters] found={}/{} scale={}", found, BOOSTER_BONES.length, scale);
        }
    }

    /**
     * Extract world-space positions for the four literal 0011.gdt weapon nodes.
     * Used by {@link MechVfx} to position attack effects at the correct bone.
     */
    private static void extractWeaponPositions(UnitEntity entity, UnitDefinition definition,
                                                AnimationBinding binding,
                                                float scale, float entityYaw, float floorMinY,
                                                float partialTick) {
        // Use interpolated entity position for smooth render-time tracking
        Vec3 interpPos = entity.getPosition(partialTick);

        MechVfx.WeaponNodeSample[] positions = new MechVfx.WeaponNodeSample[4];
        var memberPositions = new HashMap<Integer, List<dev.capsulearena.combat.SourceWeaponMemberSnapshot>>();

        for (int i = 0; i < positions.length; i++) {
            float[] wt = null;
            var weapon = definition.getCombatWeapon(i);
            var memberSamples = new ArrayList<dev.capsulearena.combat.SourceWeaponMemberSnapshot>();
            var literalNodes = definition.getSourceWeaponSampleNodesForSlot(i);
            for (int member = 0; member < literalNodes.size(); member++) {
                String name = literalNodes.get(member);var exact = binding.getSourceNodeWorldTMExact(name);
                if (exact == null) continue; // Native exact miss belongs to the server fallback, not a different barrel.
                Vec3 offset = SourceHardpointTransform.worldPosition(exact,scale,entityYaw,floorMinY,interpPos).subtract(interpPos);
                boolean directional = dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(entity.getSyncedWeaponHudSourceWeaponId(i))
                        || (weapon!=null && !weapon.getSourceProfile().rangedScriptFunction().isBlank());
                Vec3 direction = directional ? SourceHardpointTransform.namedLaunchDirection(exact,entityYaw) : Vec3.ZERO;
                var secondary = directional ? dev.capsulearena.combat.SourceRangedAimRuntime.namedNodeSecondary(exact,entityYaw)
                        : dev.capsulearena.combat.SourceRangedAimRuntime.Vec3.ZERO;
                var pose = new dev.capsulearena.combat.SourceHardpointSnapshot(entity.getId(),definition.getUnitId(),i,
                        entity.getSourceHardpointAmmoIdentity(i),offset.x,offset.y,offset.z,directional,direction.x,direction.y,direction.z,
                        directional,secondary.x(),secondary.y(),secondary.z());
                memberSamples.add(new dev.capsulearena.combat.SourceWeaponMemberSnapshot(member,name,pose));
            }
            memberPositions.put(i,List.copyOf(memberSamples));
            boolean funnel = weapon != null && weapon.getDeliveryKind()
                    == dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL;
            var nodes = funnel ? java.util.List.of(dev.capsulearena.combat.SourceFunnelDeployment.node(
                    definition.getUnitId(), i, entity.getSyncedWeaponHudAmmoCurrent(i)))
                    : definition.getRuntimeWeaponAttachmentNodesForSlot(i);
            for (String nodeName : nodes) {
                wt = funnel ? binding.getSourceNodeWorldTMExact(nodeName) : binding.getCorrectedWorldTM(nodeName);
                if (wt != null) break;
            }
            if (wt == null) continue;

            Vec3 worldPosition = SourceHardpointTransform.worldPosition(
                    wt, scale, entityYaw, floorMinY, interpPos);
            // Subtract the SAME interpolated owner position used to render.
            // Subtracting next-tick entity.position() introduces a movement lag.
            Vec3 offset = worldPosition.subtract(interpPos);
            boolean needsDirection = dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(
                    entity.getSyncedWeaponHudSourceWeaponId(i));
            var exactDirectionNode = !needsDirection ? null : nodes.stream().map(binding::getSourceNodeWorldTMExact)
                    .filter(java.util.Objects::nonNull).findFirst().orElse(null);
            Vec3 direction = exactDirectionNode == null ? Vec3.ZERO
                    : SourceHardpointTransform.namedLaunchDirection(exactDirectionNode, entityYaw);
            var secondary=exactDirectionNode==null?dev.capsulearena.combat.SourceRangedAimRuntime.Vec3.ZERO
                    :dev.capsulearena.combat.SourceRangedAimRuntime.namedNodeSecondary(exactDirectionNode,entityYaw);
            var snapshot = new dev.capsulearena.combat.SourceHardpointSnapshot(
                    entity.getId(), definition.getUnitId(), i,
                    funnel ? entity.getSyncedWeaponHudAmmoCurrent(i)
                            : dev.capsulearena.combat.SourceHardpointSnapshot.AMMO_INDEPENDENT,
                    offset.x, offset.y, offset.z, exactDirectionNode != null, direction.x, direction.y, direction.z,
                    exactDirectionNode!=null,secondary.x(),secondary.y(),secondary.z());
            positions[i] = new MechVfx.WeaponNodeSample(snapshot, worldPosition, entity.tickCount);
        }

        // Always replace the cache so a form change with an empty source slot
        // cannot reuse the previous form's hardpoint.
        MechVfx.setWeaponPositions(entity.getId(), positions);
        MechVfx.setWeaponMemberPositions(entity,memberPositions);
    }

    // =========================================================================
    // Animation slot resolution (state machine)
    // =========================================================================

    /**
     * Resolve the animation slot for the entity's current state.
     * Attack state takes priority, then movement state.
     */
    private static ResourceLocation resolveSourceCombatAnimation(
            UnitEntity entity, UnitDefinition definition, AnimationSlot fallbackSlot) {
        AttackState state = entity.getSyncedAttackFsmState();
        var moving=sourceMovingRangedAnimation(entity,definition);
        String synchronizedAnimationId = entity.getCombatPlaybackAnimationId();
        if (state == AttackState.RANGE_ATTACK && moving != null
                && synchronizedAnimationId != null
                && !synchronizedAnimationId.isBlank()) {
            String selectedPath = moving.animation().getPath();
            String prefix = (ContentIdentity.root()+"/animations/");
            String selectedAnimation = selectedPath.startsWith(prefix)
                    && selectedPath.endsWith(".ani")
                    ? selectedPath.substring(
                            prefix.length(), selectedPath.length() - 4)
                    : "";
            if (!moving.action().equals(
                    entity.getCombatPlaybackSourceAction())
                    || !selectedAnimation.equals(synchronizedAnimationId)
                    || entity.getCombatPlaybackSourceFrames()
                    != dev.capsulearena.combat.SourceActionControlRegistry
                            .inclusiveAnimationFrames(selectedAnimation))
                throw new IllegalStateException(
                        "ordinary RangeInit renderer/server source context differs");
        }
        if (synchronizedAnimationId != null && !synchronizedAnimationId.isBlank()
                && state != AttackState.IDLE) {
            return ResourceLocation.fromNamespaceAndPath(
                    ContentIdentity.namespace(), (ContentIdentity.root()+"/animations/")
                            + synchronizedAnimationId + ".ani");
        }
        if(moving!=null)return moving.animation();
        String token = switch (state) {
            case MELEE_ATTACK -> "stay" + Math.clamp(
                    entity.getCombatComboIndex() + 1, 1, 5);
            case RANGE_ATTACK -> "range_fire";
            case SNIPING -> "snipe_loop";
            case SNIPER_ATTACK -> "snipe_fire";
            case SPECIAL_ATTACK -> "special";
            case SPECIAL_MELEE_ATTACK -> "sp_melee";
            case SPECIAL_MELEE_COMBO -> "sp_melee_combo";
            case SPECIAL_RANGED_ATTACK -> "sp_ranged";
            case SPECIAL_RANGED_COMBO -> "sp_ranged_combo";
            case SPECIAL_MAP_WEAPON_ATTACK -> "sp_map";
            case SPECIAL_MAP_WEAPON_COMBO -> "sp_map_combo";
            case SPECIAL_RUSH_ATTACK -> "sp_rush";
            case SPECIAL_RUSH_COMBO -> "sp_rush_combo";
            case FUNNEL_DEPLOY -> "funnel_out";
            case FUNNEL_READY -> "funnel_ready";
            case FUNNEL_RECALL -> "funnel_in";
            default -> null;
        };
        if (token != null) {
            UnitDefinition.CombatWeapon weapon = definition.getCombatWeapon(
                    entity.getCombatActiveSlot());
            String sourceAnimationId = weapon != null ? weapon.getAnimations().get(token) : null;
            if (sourceAnimationId != null && !sourceAnimationId.isBlank()) {
                return ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), (ContentIdentity.root()+"/animations/") + sourceAnimationId + ".ani");
            }
        }
        return definition.getAnimationLocation(fallbackSlot);
    }

    public static dev.capsulearena.client.animation.SourceRangedAnimationSelection sourceMovingRangedAnimation(
            UnitEntity entity,UnitDefinition definition) {
        if(entity.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK
                ||!"range_fire".equals(entity.getCombatAnimationToken()))return null;
        // 694640's BoostDash member is tested before its jump member. An
        // ordinary air jump without that boost carrier must keep its admitted
        // jump ANI, not borrow a live RUN directional program.
        if(!"PLAY".equals(entity.getSourceRangedInitDisposition()))return null;
        String animation=entity.getCombatPlaybackAnimationId();
        String action=entity.getCombatPlaybackSourceAction();
        if(animation==null||animation.isBlank()||action==null||action.isBlank())return null;
        return new dev.capsulearena.client.animation.SourceRangedAnimationSelection(action,
                ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+animation+".ani"),
                entity.getSourceRangedInitCommandType());
    }
    private static boolean sourceOrdinaryRangedInit(UnitEntity entity,UnitDefinition definition){
        if(entity.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK||!"range_fire".equals(entity.getCombatAnimationToken()))return false;
        var w=definition.getCombatWeapon(entity.getCombatActiveSlot());if(w==null||!w.getType().isRanged()
                ||!w.getSourceProfile().rangedScriptFunction().isBlank())return false;
        String carrier=w.getSourceAnimationCarrierModel("range_fire");
        return carrier==null||carrier.isBlank()||carrier.equals(definition.getModelId());
    }
    private static boolean sourceRangedOverlay(UnitEntity entity,UnitDefinition definition){
        return sourceOrdinaryRangedInit(entity,definition)
                &&"PLAY".equals(entity.getSourceRangedInitDisposition())
                &&entity.getSourceRangedInitCommandType()==3;
    }
    /** Independent movement command/clock; no attack-priority selector here. */
    private static void updateSourceMovementLayer(UnitEntity entity,UnitDefinition definition,BakedArenaModel model,SourceLiveUnitModelState state,float deltaTicks,boolean reentered,float partialTick,boolean advancePresentation){
        if(state.partitionModel!=model||!definition.getUnitId().equals(state.partitionUnit)){
            state.partitionModel=model;state.partitionUnit=definition.getUnitId();
            state.sourcePartition=dev.capsulearena.client.animation.SourceModelAnimationPartition.forUnit(definition.getUnitId(),
                    model.getAllBones().stream().map(b->new dev.capsulearena.client.animation.SourceModelAnimationPartition.Node(b.name,b.parentIdx)).toList());
            state.sourceMovementClock.play(null,false,1);state.sourceMovementSnapshot=null;state.sourceMovementAnimation=null;
        }
        var attack=entity.getSyncedAttackFsmState();
        boolean ordinaryMotion=attack==AttackState.IDLE||attack==AttackState.RANGE_RECOVERY||attack==AttackState.MELEE_RECOVERY
                ||sourceRangedOverlay(entity,definition);
        if(!ordinaryMotion||entity.isSourceReactionMovementLocked()||entity.getMovementState()==UnitEntity.STATE_TRANSFORM){
            state.flightLayerWrites.skip(entity.getVisualMovementFsmState());
            state.sourceMovementClock.play(null,false,1);state.sourceMovementAnimation=null;state.sourceMovementSnapshot=null;state.sourceRangedLayers.clear();return;
        }
        if(!sourceRangedOverlay(entity,definition))state.sourceRangedLayers.clear();
        if(entity.isSourceBoostEndNoNewAnimation()){
            state.flightLayerWrites.skip(entity.getVisualMovementFsmState());
            //6DB227 has no movement ANI write. Retain this actual model's
            // current clock; no guessed Jump/boost substitute or new epoch.
            state.sourceMovementObsPreviousAdvanceFrame=state.sourceMovementClock.getCurrentFrame();
            if(advancePresentation)state.sourceMovementClock.update(deltaTicks);
            state.sourceMovementBlendSeconds+=deltaTicks/AnimationState.MC_TPS;
            return;
        }
        // The source MoveFSM and JumpFSM are independent. A coarse ascending/
        // airborne label must not erase an actual boost_<dir>_0N model command.
        MovementState motion=entity.getVisualMovementFsmState();
        boolean boost=motion==MovementState.BOOST_START||motion==MovementState.BOOST_DASH||motion==MovementState.BOOST_END
                ||motion==MovementState.THRUST_START||motion==MovementState.THRUST_DASH||motion==MovementState.THRUST_END;
        AnimationSlot flightSlot=flightTerrainSlot(entity,state.sourceMovementSlot,state.flightLayerWrites);
        var jumpAuthority=entity.getSourceJumpPresentationSnapshot(partialTick);
        boolean retainedJump=jumpAuthority!=null&&jumpAuthority.available()&&jumpAuthority.rawStartRetained()
                &&jumpAuthority.model().equals(definition.getModelId());
        AnimationSlot slot=flightSlot!=null?flightSlot:boost?resolveBoostSlot(entity):retainedJump?AnimationSlot.JUMP_01:switch(entity.getMovementState()){
            case UnitEntity.STATE_WALK -> resolveDirectionalWalk(entity);
            case UnitEntity.STATE_DASH -> resolveBoostSlot(entity);
            case UnitEntity.STATE_HOVER,UnitEntity.STATE_FLIGHT,UnitEntity.STATE_AIRBORNE -> AnimationSlot.JUMP_02;
            case UnitEntity.STATE_JUMP -> AnimationSlot.JUMP_01;
            case UnitEntity.STATE_LANDING -> AnimationSlot.JUMP_03;
            default -> AnimationSlot.WAIT_01;
        };
        ResourceLocation location=definition.getAnimationLocation(slot);var clip=location==null?null:ArenaAnimationManager.getClip(location);
        if(clip==null){state.sourceMovementClock.play(null,false,1);state.sourceMovementAnimation=null;return;}
        float rate=movementPlaybackRate(entity,definition,slot);boolean loop=isLoopingSlot(slot);
        if(state.sourceMovementClock.getClip()!=clip){
            state.sourceMovementSnapshot=state.formAppearance.resolve(definition.getUnitId(),model,model::getSourceMaterials)
                    .nodes().snapshotForAnimationPlay(clip,false,state.sourceMovementClock.getClip());
            state.sourceMovementBlendSeconds=0;state.sourceMovementClock.play(clip,loop,rate);
            state.sourceMovementEpoch++;
        }
        state.sourceMovementAnimation=location;state.sourceMovementSlot=slot;
        state.sourceMovementPlayback.enterOrUpdateExternal(state.sourceMovementEpoch,rate);
        if(reentered)state.sourceMovementPlayback.reenterExternal(rate);
        state.sourceMovementClock.updateRetainedControl(loop,state.sourceMovementPlayback.rate());
        state.sourceMovementObsPreviousAdvanceFrame=state.sourceMovementClock.getCurrentFrame();
        if(retainedJump&&slot==AnimationSlot.JUMP_01){
            state.sourceMovementClock.applySourceClockFrame(jumpAuthority.frame());
            state.sourceMovementClock.setSpeed(jumpAuthority.rate());
        }else if(advancePresentation)state.sourceMovementClock.update(deltaTicks);
        state.sourceMovementBlendSeconds+=deltaTicks/AnimationState.MC_TPS;
    }

    /** The primary slot: combat first, then flight terrain's writes, then {@link #resolveSlot}. */
    private static AnimationSlot resolvePrimarySlot(UnitEntity entity, SourceLiveUnitModelState animState) {
        if (resolveCombatSlot(entity) != null) {
            animState.flightPrimaryWrites.skip(entity.getVisualMovementFsmState());
            return resolveSlot(entity);
        }
        AnimationSlot flight = flightTerrainSlot(entity, animState.currentSlot, animState.flightPrimaryWrites);
        return flight != null ? flight : resolveSlot(entity);
    }

    static AnimationSlot resolveSlot(UnitEntity entity) {
        AnimationSlot combat = resolveCombatSlot(entity);
        if (combat != null) return combat;
        int state = entity.getMovementState();

        return switch (state) {
            case UnitEntity.STATE_WALK -> resolveDirectionalWalk(entity);
            case UnitEntity.STATE_DASH -> resolveBoostSlot(entity);
            case UnitEntity.STATE_HOVER -> AnimationSlot.JUMP_02;
            case UnitEntity.STATE_FLIGHT -> AnimationSlot.JUMP_02;
            case UnitEntity.STATE_JUMP -> AnimationSlot.JUMP_01;
            case UnitEntity.STATE_AIRBORNE -> AnimationSlot.JUMP_02;
            case UnitEntity.STATE_LANDING -> AnimationSlot.JUMP_03;
            case UnitEntity.STATE_HURT -> AnimationSlot.HURT_MELEE;
            case UnitEntity.STATE_KNOCKDOWN -> AnimationSlot.KNOCKDOWN;
            case UnitEntity.STATE_TRANSFORM -> AnimationSlot.SWAP01;
            default -> AnimationSlot.WAIT_01; // STATE_IDLE
        };
    }

    /** The item, detailed combat or attack slot that takes priority over movement, or null. */
    private static AnimationSlot resolveCombatSlot(UnitEntity entity) {
        if (entity.isSourceCombatItemActionActive()) {
            return AnimationSlot.ITEM_THROW;
        }
        AttackState detailedState = entity.getSyncedAttackFsmState();
        AnimationSlot detailedSlot = resolveDetailedCombatSlot(entity, detailedState);
        if (detailedSlot != null) {
            return detailedSlot;
        }

        // Attack animations take priority over movement
        int attackState = entity.getAttackState();
        if (attackState != UnitEntity.ATTACK_NONE) {
            if (attackState == UnitEntity.ATTACK_HEAVY
                    && entity.getActiveCombatProfileId().startsWith("server-rush-")) {
                return resolveSpecialAttackSlot(entity);
            }
            return resolveAttackSlot(entity, attackState);
        }

        return null;
    }

    /**
     * Resolve the attack animation slot based on attack type and movement state.
     * Standing attacks use _STAY variants, moving attacks use _DASH or _RUN variants.
     */
    private static AnimationSlot resolveAttackSlot(UnitEntity entity, int attackState) {
        int moveState = entity.getMovementState();
        boolean moving = moveState == UnitEntity.STATE_WALK
                || moveState == UnitEntity.STATE_DASH
                || moveState == UnitEntity.STATE_FLIGHT
                || moveState == UnitEntity.STATE_HOVER;
        boolean airborne = moveState == UnitEntity.STATE_JUMP
                || moveState == UnitEntity.STATE_AIRBORNE
                || moveState == UnitEntity.STATE_HOVER
                || moveState == UnitEntity.STATE_FLIGHT;

        return switch (attackState) {
            case UnitEntity.ATTACK_MELEE -> moving
                    ? AnimationSlot.ATK01_DASH01
                    : AnimationSlot.ATK01_STAY1;
            case UnitEntity.ATTACK_RANGED -> {
                if (airborne) {
                    yield AnimationSlot.ATK02_JUMP;
                }
                if (moving) {
                    AnimationSlot dir = resolveDirectionalAttack(entity,
                            AnimationSlot.ATK02_DASH_FORWARD, AnimationSlot.ATK02_DASH_BACKWARD,
                            AnimationSlot.ATK02_DASH_LEFT, AnimationSlot.ATK02_DASH_RIGHT);
                    yield dir;
                }
                yield AnimationSlot.ATK02_STAY;
            }
            case UnitEntity.ATTACK_HEAVY -> {
                if (airborne) {
                    yield AnimationSlot.ATK03_JUMP;
                }
                if (moving) {
                    AnimationSlot dir = resolveDirectionalAttack(entity,
                            AnimationSlot.ATK03_DASH_FORWARD, AnimationSlot.ATK03_DASH_BACKWARD,
                            AnimationSlot.ATK03_DASH_LEFT, AnimationSlot.ATK03_DASH_RIGHT);
                    yield dir;
                }
                yield AnimationSlot.ATK03_STAY;
            }
            default -> AnimationSlot.WAIT_01;
        };
    }

    /**
     * Resolve directional attack animation based on rider input.
     */
    private static AnimationSlot resolveDirectionalAttack(UnitEntity entity,
            AnimationSlot fwd, AnimationSlot back, AnimationSlot left, AnimationSlot right) {
        int direction = entity.getMovementDirection();
        if (isBackwardDirection(direction)) return back;
        if (direction == 4) return left;
        if (direction == 3) return right;
        return fwd;
    }

    private static AnimationSlot resolveDetailedCombatSlot(UnitEntity entity, AttackState state) {
        return switch (state) {
            case LOCK_ON -> resolveTrackingSlot(entity, true);
            case MELEE_TRACKING -> resolveTrackingSlot(entity, false);
            case MELEE_ATTACK, RANGE_ATTACK, SNIPER_ATTACK,
                 FUNNEL_DEPLOY, FUNNEL_READY, FUNNEL_RECALL ->
                    resolveActiveWeaponAttackSlot(entity);
            case SPECIAL_ATTACK, SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO ->
                    resolveSpecialAttackSlot(entity);
            case GUARD_START -> AnimationSlot.GUARD_01;
            // GuardInit loads guard_01 (AttackFSM); the native guard_02 branch is the
            // CTutorialPlayer RTTI case only (docs/COMBAT_MIGRATION_ARCHITECTURE.md).
            case GUARDING -> AnimationSlot.GUARD_01;
            case GUARD_REACT -> AnimationSlot.GUARD_02;
            case GUARD_END -> AnimationSlot.GUARD_03;
            case HURT_FLINCH -> AnimationSlot.HURT_MELEE;
            case SPECIAL_HURT -> AnimationSlot.HURT_SPECIAL;
            case KNOCKDOWN -> resolveKnockdownSlot(entity);
            case STUNNED -> AnimationSlot.KNOCKDOWN;
            case WEAPON_CHANGE -> AnimationSlot.SWAP01;
            case IDLE, MELEE_RECOVERY, RANGE_RECOVERY, SPECIAL_RECOVERY, SNIPING -> null;
        };
    }

    private static AnimationSlot resolveKnockdownSlot(UnitEntity entity) {
        if (!entity.isSourceKnockdownBackSelected()) return AnimationSlot.KNOCKDOWN;
        UnitDefinition definition = UnitRegistry.getUnit(entity.getUnitId());
        return definition != null && definition.hasAnimation(AnimationSlot.KNOCKDOWN_BACK)
                ? AnimationSlot.KNOCKDOWN_BACK : AnimationSlot.KNOCKDOWN;
    }

    private static AnimationSlot resolveTrackingSlot(UnitEntity entity, boolean startPhase) {
        int activeSlot = entity.getCombatActiveSlot();
        UnitDefinition definition = entity.getUnitDefinition();
        UnitDefinition.CombatWeapon weapon = definition == null || activeSlot < 0
                ? null : definition.getCombatWeapon(activeSlot);
        if (activeSlot == 3 || (weapon != null
                && weapon.getSpecialAttackFamily() == dev.capsulearena.combat.SpecialAttackFamily.SPECIAL_MELEE)) {
            AnimationSlot primary = startPhase ? AnimationSlot.ATK0_DASH01 : AnimationSlot.ATK0_DASH02;
            if (definition != null && definition.hasAnimation(primary)) {
                return primary;
            }
            AnimationSlot fallback = startPhase ? AnimationSlot.ATK01_DASH01 : AnimationSlot.ATK01_DASH02;
            if (definition != null && definition.hasAnimation(fallback)) {
                return fallback;
            }
            return resolveSpecialAttackSlot(entity);
        }
        if (weapon != null && weapon.getType().isMelee()) {
            AnimationSlot meleeTracking = startPhase ? AnimationSlot.ATK01_DASH01 : AnimationSlot.ATK01_DASH02;
            if (definition != null && definition.hasAnimation(meleeTracking)) {
                return meleeTracking;
            }
        }
        return resolveActiveWeaponAttackSlot(entity);
    }

    private static AnimationSlot resolveActiveWeaponAttackSlot(UnitEntity entity) {
        int activeSlot = entity.getCombatActiveSlot();
        UnitDefinition definition = entity.getUnitDefinition();
        UnitDefinition.CombatWeapon weapon = definition == null || activeSlot < 0
                ? null : definition.getCombatWeapon(activeSlot);
        if (weapon != null) {
            if (weapon.getType().isRanged()) {
                return resolveAttackSlot(entity, UnitEntity.ATTACK_RANGED);
            }
            if (weapon.getType().isMelee()) {
                return resolveMeleeComboSlot(entity);
            }
        }
        // Legacy slot ordering is retained only for unresolved/utility rows;
        // resolved forms must follow the source weapon type, not slot number.
        return switch (activeSlot) {
            case 1 -> resolveAttackSlot(entity, UnitEntity.ATTACK_RANGED);
            case 2 -> resolveAttackSlot(entity, UnitEntity.ATTACK_HEAVY);
            default -> resolveMeleeComboSlot(entity);
        };
    }

    private static AnimationSlot resolveSpecialAttackSlot(UnitEntity entity) {
        int combo = entity.getCombatComboIndex();
        boolean moving = entity.getMovementState() == UnitEntity.STATE_DASH
                || entity.getMovementState() == UnitEntity.STATE_FLIGHT
                || entity.getMovementState() == UnitEntity.STATE_HOVER;
        if (moving) {
            return switch (combo) {
                case 1 -> AnimationSlot.ATK0_DASH02;
                case 2 -> AnimationSlot.ATK0_DASH03;
                default -> AnimationSlot.ATK0_DASH01;
            };
        }
        return switch (combo) {
            case 1 -> AnimationSlot.ATK0_STAY02;
            case 2 -> AnimationSlot.ATK0_STAY03;
            default -> AnimationSlot.ATK0_STAY01;
        };
    }

    private static AnimationSlot resolveMeleeComboSlot(UnitEntity entity) {
        int moveState = entity.getMovementState();
        boolean moving = moveState == UnitEntity.STATE_WALK
                || moveState == UnitEntity.STATE_DASH
                || moveState == UnitEntity.STATE_FLIGHT
                || moveState == UnitEntity.STATE_HOVER
                // AttackFSM can publish RANGE_ATTACK before MovementFSM's
                // coarse state catches up.  The source directional input is
                // still authoritative for choosing the run-fire ANI.
                || entity.getMovementDirection() != 0
                || entity.getDeltaMovement().horizontalDistanceSqr() > 1.0E-5;
        int combo = entity.getCombatComboIndex();
        if (moving) {
            return meleeDashSlot(combo);
        }
        return switch (combo) {
            case 1 -> AnimationSlot.ATK01_STAY2;
            case 2 -> AnimationSlot.ATK01_STAY3;
            default -> AnimationSlot.ATK01_STAY1;
        };
    }

    private static AnimationSlot meleeDashSlot(int combo) {
        return switch (combo) {
            case 1 -> AnimationSlot.ATK01_DASH02;
            case 2 -> AnimationSlot.ATK01_DASH03;
            default -> AnimationSlot.ATK01_DASH01;
        };
    }

    /**
     * The model writers that run while Jump is in its air state on flight terrain
     * ({@link UnitEntity#isSourceFlightTerrainAirState}). Jump itself writes no action there, a hop
     * included; Move's writers do: RUN's update 0x6DE800 plays the input direction's
     * boost_&lt;dir&gt;_02 (rate 1), and Wait's init 0x6DA740 plays jump_02 (loop 1, rate 1, blend
     * 0.1, the call it makes for wait_01 elsewhere) when Move enters Wait there. Nothing else writes
     * while Move stays in Wait, so that jump_02 loops until Move leaves Wait or the terrain changes.
     * Without that write, the Jump-derived movement states keep the current action. Returns the slot
     * these writers leave drawn, or null when flight terrain does not decide it.
     *
     * <p>Open: a Wait entered while an attack action is drawn. 0x6DA740 skips its write in the
     * special and rush attack states (0x68D2D0); for the other attacks the action drawn after the
     * attack is not mapped, so the path keeps no write across a drawn attack.
     */
    private static AnimationSlot flightTerrainSlot(UnitEntity entity, AnimationSlot current,
                                                   SourceLiveUnitModelState.FlightTerrainWrites writes) {
        MovementState previousMove = writes.previousMove;
        MovementState move = entity.getVisualMovementFsmState();
        if (!entity.isSourceFlightTerrainAirState() || move != MovementState.WAIT) {
            writes.skip(move);
            return entity.isSourceFlightTerrainAirState() && move == MovementState.RUN
                    ? flightTerrainRunSlot(entity) : null;
        }
        writes.previousMove = move;
        if (previousMove != null && previousMove != MovementState.WAIT) writes.waitWrite = AnimationSlot.JUMP_02;
        if (writes.waitWrite != null) return writes.waitWrite;
        if (current == null) return null;
        int state = entity.getMovementState();
        boolean jumpDerived = state == UnitEntity.STATE_JUMP || state == UnitEntity.STATE_AIRBORNE
                || state == UnitEntity.STATE_HOVER || state == UnitEntity.STATE_LANDING;
        return jumpDerived ? current : null;
    }

    /** RUN's flight-terrain write: the input direction's boost loop. */
    private static AnimationSlot flightTerrainRunSlot(UnitEntity entity) {
        int direction = entity.getMovementDirection();
        String axis = isBackwardDirection(direction) ? "backward"
                : direction == 4 ? "left" : direction == 3 ? "right" : "forward";
        return AnimationSlot.fromId("boost_" + axis + "_02");
    }

    /**
     * Resolve directional walking animation based on player input direction.
     */
    private static AnimationSlot resolveDirectionalWalk(UnitEntity entity) {
        int direction = entity.getMovementDirection();
        if (isBackwardDirection(direction)) {
            return AnimationSlot.RUN_BACKWARD;
        }
        if (direction == 4) {
            return AnimationSlot.RUN_LEFT;
        }
        if (direction == 3) {
            return AnimationSlot.RUN_RIGHT;
        }
        return AnimationSlot.RUN_FORWARD;
    }

    /**
     * Preserve the literal boost phase, including remote entity publication.
     * Generic airborne presentation without an active boost still uses _02.
     */
    private static AnimationSlot resolveBoostSlot(UnitEntity entity) {
        MovementState state = entity.getVisualMovementFsmState();
        int phase = switch (state) {
            case BOOST_START, THRUST_START -> 1;
            case BOOST_END, THRUST_END -> 3;
            default -> 2;
        };
        int direction = entity.getVisualBoostDirection();
        if (direction == 0) direction = entity.getMovementDirection();
        String axis = isBackwardDirection(direction) ? "backward"
                : direction == 4 ? "left" : direction == 3 ? "right" : "forward";
        return AnimationSlot.fromId("boost_" + axis + "_0" + phase);
    }

    private static boolean isBackwardDirection(int direction) {
        return direction == 2 || direction == 6 || direction == 8;
    }

    /**
     * Determine if an animation slot should loop or play once (clamp).
     */
    static boolean isLoopingSlot(AnimationSlot slot) {
        return switch (slot) {
            // Looping animations
            case WAIT_01,
                 RUN_FORWARD, RUN_BACKWARD, RUN_LEFT, RUN_RIGHT,
                 BOOST_FORWARD_02, BOOST_BACKWARD_02, BOOST_LEFT_02, BOOST_RIGHT_02,
                 GUARD_02,
                 JUMP_02 -> true;

            // One-shot animations (attack, boost start/end, jump start/end, etc.)
            default -> false;
        };
    }

    static float movementPlaybackRate(
            UnitEntity entity, UnitDefinition definition, AnimationSlot slot) {
        if (slot == null || definition.getSourceMovementProfile() == null) return 1.0f;
        String action = slot.getId();
        if (action.startsWith("run_")) {
            double horizontalSpeed = entity.isControlledByLocalInstance()
                    ? entity.getMovementFSM().getVelocity().horizontalDistance()
                    : Math.hypot(entity.getX() - entity.xo, entity.getZ() - entity.zo);
            return SourceMovementAnimationRate.runRateFromMinecraftSpeed(horizontalSpeed);
        }
        float motiveRate = entity.getSourceMovementMotionRate();
        float additiveBonus = entity.getSourceMovementAnimationRateBonus();
        if (action.equals("jump_01") || action.equals("jump_03")
                || entity.getMovementState() == UnitEntity.STATE_TRANSFORM) {
            return SourceMovementAnimationRate.jumpOrTransformRate(
                    motiveRate, additiveBonus);
        }
        if (!action.startsWith("boost_")) return 1.0f;
        // RUN's flight-terrain write (0x6DE800) plays its boost loop at rate 1.
        if (entity.getVisualMovementFsmState() == MovementState.RUN && entity.isSourceFlightTerrainAirState())
            return 1.0f;

        return entity.getSourceBoostAnimationPlaybackRate(action);
    }

    static float animationPlaybackRate(
            UnitEntity entity, UnitDefinition definition, AnimationSlot slot) {
        if (entity.isSourceReactionMovementLocked()) return 1.0f;
        if(entity.getMovementState()==UnitEntity.STATE_TRANSFORM&&!entity.getTransformAnimationAction().isBlank())
            return entity.getTransformSourceInitialRate();
        if(slot==AnimationSlot.ITEM_THROW&&entity.isSourceCombatItemActionActive())return 1.0f;
        var localMeleeStart = entity.getLocalMeleeStart();
        if (localMeleeStart != null) return localMeleeStart.playbackRate();
        var liveState = SourceLiveUnitModelRegistry.peek(entity);
        if (liveState != null && liveState.prediction.active() && liveState.prediction.expectedState() != null)
            return liveState.prediction.playbackRate();
        return entity.getSourceCombatPlaybackRate() != 1.0f ? entity.getSourceCombatPlaybackRate()
                : movementPlaybackRate(entity, definition, slot);
    }

    private static final class QueuedGroupDraw {
        RenderType renderType;
        BakedArenaModel.BakedMeshGroup group;
        float[] worldTM;
        ArenaVertexEmitter.SourceNormalTransform normalTransform;
        int color;
        float alpha;
        int light;

        void set(RenderType rt, BakedArenaModel.BakedMeshGroup g, float[] tm,
                 ArenaVertexEmitter.SourceNormalTransform nt, int c, float a, int l) {
            renderType = rt; group = g; worldTM = tm; normalTransform = nt;
            color = c; alpha = a; light = l;
        }
        void clearRefs() { renderType = null; group = null; worldTM = null; normalTransform = null; }
    }

    private static final class RenderBatchScratch {
        final Map<RenderType, List<QueuedGroupDraw>> opaqueBuckets = new java.util.LinkedHashMap<>();
        final List<RenderType> opaqueOrder = new ArrayList<>();
        final List<QueuedGroupDraw> orderedDraws = new ArrayList<>();
        final List<QueuedGroupDraw> pool = new ArrayList<>();
        final List<List<QueuedGroupDraw>> listPool = new ArrayList<>();
        int poolUsed;
        int listPoolUsed;

        RenderBatchScratch begin() {
            for (int i = 0; i < poolUsed; i++) pool.get(i).clearRefs();
            poolUsed = 0;
            for (int i = 0; i < listPoolUsed; i++) listPool.get(i).clear();
            listPoolUsed = 0;
            opaqueBuckets.clear();
            opaqueOrder.clear();
            orderedDraws.clear();
            return this;
        }

        private QueuedGroupDraw alloc(RenderType rt, BakedArenaModel.BakedMeshGroup g, float[] tm,
                                      ArenaVertexEmitter.SourceNormalTransform nt, int c, float a, int l) {
            QueuedGroupDraw d;
            if (poolUsed < pool.size()) d = pool.get(poolUsed++);
            else { d = new QueuedGroupDraw(); pool.add(d); poolUsed++; }
            d.set(rt, g, tm, nt, c, a, l);
            return d;
        }

        void addOpaque(RenderType rt, BakedArenaModel.BakedMeshGroup g, float[] tm,
                       ArenaVertexEmitter.SourceNormalTransform nt, int c, float a, int l) {
            List<QueuedGroupDraw> bucket = opaqueBuckets.get(rt);
            if (bucket == null) {
                if (listPoolUsed < listPool.size()) {
                    bucket = listPool.get(listPoolUsed++);
                } else {
                    bucket = new ArrayList<>();
                    listPool.add(bucket);
                    listPoolUsed++;
                }
                opaqueBuckets.put(rt, bucket);
                opaqueOrder.add(rt);
            }
            bucket.add(alloc(rt, g, tm, nt, c, a, l));
        }

        void addOrdered(RenderType rt, BakedArenaModel.BakedMeshGroup g, float[] tm,
                        ArenaVertexEmitter.SourceNormalTransform nt, int c, float a, int l) {
            orderedDraws.add(alloc(rt, g, tm, nt, c, a, l));
        }

        void flush(MultiBufferSource bufferSource, PoseStack.Pose pose, int overlay) {
            for (int b = 0, bn = opaqueOrder.size(); b < bn; b++) {
                RenderType rt = opaqueOrder.get(b);
                List<QueuedGroupDraw> list = opaqueBuckets.get(rt);
                VertexConsumer vc = bufferSource.getBuffer(rt);
                boolean tri = rt.mode() == com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES;
                for (int i = 0, n = list.size(); i < n; i++) {
                    QueuedGroupDraw d = list.get(i);
                    if (tri) ArenaVertexEmitter.emitTriangleGroup(vc, pose, d.group, d.worldTM, d.normalTransform, d.color, d.alpha, d.light, overlay);
                    else ArenaVertexEmitter.emitGroup(vc, pose, d.group, d.worldTM, d.normalTransform, d.color, d.alpha, d.light, overlay);
                }
            }
            RenderType prevRt = null;
            VertexConsumer prevVc = null;
            boolean prevTri = false;
            for (int i = 0, n = orderedDraws.size(); i < n; i++) {
                QueuedGroupDraw d = orderedDraws.get(i);
                if (d.renderType != prevRt) {
                    prevRt = d.renderType;
                    prevVc = bufferSource.getBuffer(prevRt);
                    prevTri = prevRt.mode() == com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES;
                }
                if (prevTri) ArenaVertexEmitter.emitTriangleGroup(prevVc, pose, d.group, d.worldTM, d.normalTransform, d.color, d.alpha, d.light, overlay);
                else ArenaVertexEmitter.emitGroup(prevVc, pose, d.group, d.worldTM, d.normalTransform, d.color, d.alpha, d.light, overlay);
            }
        }
    }

    private static final ThreadLocal<RenderBatchScratch> RENDER_BATCH_SCRATCH =
            ThreadLocal.withInitial(RenderBatchScratch::new);

}
