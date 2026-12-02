package dev.capsulearena.client.renderer;

import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.animation.*;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.combat.*;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.entity.UnitEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static dev.capsulearena.client.renderer.UnitMeshRenderer.*;

/** The actual legacy mutable unit/form model state, borrowed by the renderer.
 * Moving its lifetime does not add offscreen clocks or historical replay. */
final class SourceLiveUnitModelState {
    final long ownerGeneration;
    SourceLiveUnitModelState(long ownerGeneration,SourceLiveModelAssetEpoch epoch){
        this.ownerGeneration=ownerGeneration;this.assetEpoch=epoch;
    }
    boolean destroyed;
    final SourceLiveModelAssetEpoch assetEpoch;
    java.util.UUID entityUuid;
    final AnimationMixer mixer = new AnimationMixer();
    final dev.capsulearena.client.animation.PredictedCombatAnimation prediction=new dev.capsulearena.client.animation.PredictedCombatAnimation();
    UnitEntity.LocalMeleeStart lastLocalMeleeStart;
    AnimationSlot currentSlot = null;
    ResourceLocation currentAnimLoc = null;
    SkeletonPose pose = null;
    AnimationBinding binding = null;
    float[][] sourceTransitionSqtSnapshot = null;
    float sourceTransitionElapsedSeconds;
    float sourceTransitionDurationSeconds=CROSSFADE_DURATION;
    boolean sourceTransitionActive;
    boolean needsInit = true;
    int lastCombatActionSequence = -1;
    int lastCombatPlaybackSequence = -1;
    AttackState lastCombatState;
    int lastHitReactionSequence = -1;
    int lastSourceReactionSequence = -1;
    int lastShieldCrashSequence = 0;
    long lastCinematicVictimGeneration=-1;
    dev.capsulearena.combat.SourceCinematicVictimContact.Key lastCinematicVictimKey;
    double reactionDrawSourceUpdates;
    double rangedPreparationDrawSourceUpdates;
    final dev.capsulearena.client.animation.SourceActionDrawClock singleActionDrawClock =
            new dev.capsulearena.client.animation.SourceActionDrawClock();
    SingleActionClockProbe lastSingleActionClock;
    final dev.capsulearena.client.animation.SourceActionDrawClock cinematicActionDrawClock =
            new dev.capsulearena.client.animation.SourceActionDrawClock();
    dev.capsulearena.combat.SourceLoadedActionBinding.Result loadedActionBinding;
    String lastRejectedLoadedActionKey;
    final Map<String, dev.capsulearena.combat.SourceModelActionCatalog> loadedActionCatalogs = new HashMap<>();
    int lastCombatItemUseSequence = -1;
    float stealthAlpha = SourceStealthVisualRuntime.OPAQUE_ALPHA;
    boolean phaseEvadeActive;
    long lastStealthSourceUpdate = -1L;
    long lastStealthDetectionUpdate = -1L;
    SourceModelRootOpacityRuntime.Sample hurtOpacity =
            SourceModelRootOpacityRuntime.initial();
    long lastHurtOpacitySourceUpdate = -1L;
    dev.capsulearena.client.animation.SourceModelFloorAnchor.Reference floorAnchor;
    BakedArenaModel floorAnchorModel;
    AnimationClip floorAnchorClip;
    int floorAnchorCalculations;
    final AnimationState sourceMovementClock=new AnimationState();
    ResourceLocation sourceMovementAnimation;
    AnimationSlot sourceMovementSlot;
    /** Move's flight-terrain writes as the movement layer and the primary slot each saw them. */
    final FlightTerrainWrites flightLayerWrites=new FlightTerrainWrites(), flightPrimaryWrites=new FlightTerrainWrites();
    SkeletonPose sourceMovementPose;
    BakedArenaModel partitionModel;
    String partitionUnit;
    dev.capsulearena.client.animation.SourceModelAnimationPartition.Mask sourcePartition;
    float[][] sourceMovementSnapshot;
    float sourceMovementBlendSeconds;
    boolean lastPartitionActive;
    boolean upperOnlyExitTransition;
    long legResetPreventedCount;
    float lastExitPreservedLegFrame;
    float lastEntryPreservedLegFrame;
    final dev.capsulearena.client.animation.SourceRangedLayerState sourceRangedLayers=new dev.capsulearena.client.animation.SourceRangedLayerState();
    final dev.capsulearena.client.render.SourceModelPlaybackState sourceMovementPlayback=new dev.capsulearena.client.render.SourceModelPlaybackState();
    long sourceMovementEpoch;
    ResourceLocation sourceMovementObsAnimation;
    int sourceMovementObsFrame=-1;
    float sourceMovementObsPreviousAdvanceFrame;
    ResourceLocation obsModelLoc = null;
    ResourceLocation obsAnimLoc = null;
    AnimationSlot obsSlot = null;
    String obsActionName = null;
    ObsDispatchProbe lastObsDispatch = null;
    ObsFrameQueryProbe lastObsFrameQuery;
    ObsFrameQueryProbe lastSourceMovementObsFrameQuery;
    float obsPreviousAdvanceFrame;
    dev.capsulearena.movement.SourceJumpAuthoritySnapshot jumpDrawSnapshot;
    long jumpObsEpoch=Long.MIN_VALUE;
    long lastFormPresentationSequence;
    long lastWorldRenderFrame=Long.MIN_VALUE;
    int jumpObsSourceStep=-1;
    HeadingProbe lastHeading;
    long headingDrawSequence;
    ActionDrawProbe lastActionDraw;
    int obsFrame = -1;
    boolean globalObsProcessed = false;
    String lastMissingUnitId = null;
    String lastMissingAnimationKey = null;
    String lastUnitId = null;
    String dynamicPlaybackKey = null;
    List<AnimationState.SpeedSegment> dynamicPlaybackSegments = List.of();
    long playbackEpoch;
    long obsPlaybackEpoch = Long.MIN_VALUE;
    PlaybackAdvanceProbe lastPlaybackAdvance;
    final Map<String, dev.capsulearena.vfx.SourceWeaponVisibilityState> weaponVisibility = new HashMap<>();
    dev.capsulearena.client.render.SourceModelMaterialState materials;
    BakedArenaModel materialsModel;
    final dev.capsulearena.client.render.SourceModelAppearanceBank formAppearance =
            new dev.capsulearena.client.render.SourceModelAppearanceBank();
    final dev.capsulearena.client.render.SourceSkillMaterialState skillMaterials=
            new dev.capsulearena.client.render.SourceSkillMaterialState();
    boolean sourceFormSelectionRefresh;
    long lastTransformStartTick=Long.MIN_VALUE;
    ModelPlaybackRestoreProbe lastPlaybackRestore;
    final Map<dev.capsulearena.client.render.SourceModelAppearanceBank.Entry,ModelPlaybackSnapshot> parkedPlayback=new HashMap<>();

    record ModelPlaybackSnapshot(AnimationState.Snapshot primary,AnimationState.Snapshot movement,
            AnimationSlot slot,ResourceLocation animation,boolean needsInit,
            float transitionElapsed,float transitionDuration,boolean transitionActive,
            ResourceLocation movementAnimation,AnimationSlot movementSlot,float movementBlend,boolean movementSnapshot,
            long movementEpoch,dev.capsulearena.client.render.SourceModelPlaybackState.Snapshot movementRate,
            dev.capsulearena.client.animation.SourceRangedLayerState.Snapshot rangedLayers,
            ResourceLocation movementObsAnimation,int movementObsFrame,
            ResourceLocation obsModel,ResourceLocation obsAnimation,AnimationSlot obsSlot,String obsAction,int obsFrame,
            long playbackEpoch,long obsEpoch,String dynamicKey,List<AnimationState.SpeedSegment> dynamicSegments) { }

    ModelPlaybackSnapshot captureModelPlayback() {
        return new ModelPlaybackSnapshot(mixer.getPrimary().snapshot(),sourceMovementClock.snapshot(),
                currentSlot,currentAnimLoc,needsInit,sourceTransitionElapsedSeconds,sourceTransitionDurationSeconds,
                sourceTransitionActive,sourceMovementAnimation,sourceMovementSlot,sourceMovementBlendSeconds,
                sourceMovementSnapshot!=null,sourceMovementEpoch,sourceMovementPlayback.snapshot(),sourceRangedLayers.snapshot(),
                sourceMovementObsAnimation,sourceMovementObsFrame,obsModelLoc,obsAnimLoc,obsSlot,obsActionName,obsFrame,
                playbackEpoch,obsPlaybackEpoch,dynamicPlaybackKey,List.copyOf(dynamicPlaybackSegments));
    }
    boolean restoreModelPlayback(dev.capsulearena.client.render.SourceModelAppearanceBank.Entry bank,BakedArenaModel model) {
        var s=parkedPlayback.get(bank);if(s==null)return false;
        mixer.getPrimary().restore(s.primary());sourceMovementClock.restore(s.movement());
        currentSlot=s.slot();currentAnimLoc=s.animation();needsInit=s.needsInit();
        sourceTransitionElapsedSeconds=s.transitionElapsed();sourceTransitionDurationSeconds=s.transitionDuration();
        sourceTransitionActive=s.transitionActive();sourceTransitionSqtSnapshot=sourceTransitionActive?bank.nodes().copySourceSqt():null;
        sourceMovementAnimation=s.movementAnimation();sourceMovementSlot=s.movementSlot();sourceMovementBlendSeconds=s.movementBlend();
        sourceMovementSnapshot=s.movementSnapshot()?bank.nodes().copySourceSqt():null;sourceMovementEpoch=s.movementEpoch();
        sourceMovementPlayback.restore(s.movementRate());sourceRangedLayers.restore(s.rangedLayers());
        sourceMovementObsAnimation=s.movementObsAnimation();sourceMovementObsFrame=s.movementObsFrame();
        obsModelLoc=s.obsModel();obsAnimLoc=s.obsAnimation();obsSlot=s.obsSlot();obsActionName=s.obsAction();obsFrame=s.obsFrame();
        playbackEpoch=s.playbackEpoch();obsPlaybackEpoch=s.obsEpoch();dynamicPlaybackKey=s.dynamicKey();dynamicPlaybackSegments=s.dynamicSegments();
        // prepareObsModelEvents must not clear the restored event cursor
        // just because the previous form's transient binding was cleared.
        materialsModel=model;materials=bank.materials();globalObsProcessed=bank.initialized();
        lastPlaybackRestore=new ModelPlaybackRestoreProbe(bank.id(),s.primary().clip().getFilename(),s.primary().currentFrame(),
                s.movement().currentFrame(),s.obsFrame(),s.playbackEpoch(),s.obsEpoch(),s.transitionActive(),s.transitionElapsed());
        return true;
    }

    void resetForUnit(String unitId,boolean retainEntityEvents) {
        prediction.clear();
        mixer.clearSlot(0);
        mixer.clearSlot(1);
        mixer.clearSlot(2);
        currentSlot = null;
        currentAnimLoc = null;
        pose = null;
        binding = null;
        sourceTransitionSqtSnapshot = null;
        sourceTransitionElapsedSeconds = 0.0f;
        sourceTransitionDurationSeconds=CROSSFADE_DURATION;
        sourceTransitionActive = false;
        needsInit = true;
        // CUnit event sequence is not CModel state. A paired pointer swap
        // must not manufacture another AttackInit/ItemInit/HurtInit.
        if(!retainEntityEvents) {
            loadedActionCatalogs.clear();
            lastCombatActionSequence = -1;lastCombatPlaybackSequence = -1;
            lastCombatState = null;lastHitReactionSequence = -1;
            lastSourceReactionSequence = -1;lastCombatItemUseSequence = -1;lastTransformStartTick=Long.MIN_VALUE;
            reactionDrawSourceUpdates=0;
        }
        lastActionDraw = null;
        singleActionDrawClock.clear(); lastSingleActionClock = null;
        cinematicActionDrawClock.clear();
        loadedActionBinding = null; lastRejectedLoadedActionKey = null;
        stealthAlpha = SourceStealthVisualRuntime.OPAQUE_ALPHA;
        lastStealthSourceUpdate = -1L;
        lastStealthDetectionUpdate = -1L;
        hurtOpacity = SourceModelRootOpacityRuntime.initial();
        lastHurtOpacitySourceUpdate = -1L;
        if(!retainEntityEvents) {
            floorAnchor=null;floorAnchorModel=null;floorAnchorClip=null;
            floorAnchorCalculations=0;
        }
        sourceMovementClock.play(null,false,1);sourceMovementAnimation=null;sourceMovementSlot=null;
        sourceMovementPose=null;partitionModel=null;partitionUnit=null;sourcePartition=null;sourceMovementSnapshot=null;
        sourceMovementBlendSeconds=0;lastPartitionActive=false;
        sourceRangedLayers.clear();
        sourceMovementEpoch++;sourceMovementObsAnimation=null;sourceMovementObsFrame=-1;
        obsModelLoc = null;
        obsAnimLoc = null;
        obsSlot = null;
        obsActionName = null;
        lastObsDispatch = null;
        obsPlaybackEpoch = Long.MIN_VALUE;
        lastPlaybackAdvance = null;
        obsFrame = -1;
        globalObsProcessed = false;
        sourceFormSelectionRefresh = true;
        materials=null;
        materialsModel=null;
        lastMissingAnimationKey = null;
        lastUnitId = unitId;
        dynamicPlaybackKey = null;
        dynamicPlaybackSegments = List.of();
    }

    void recordActionDraw(UnitEntity entity, AnimationState primary) {
        int sequence = entity.getCombatActionSequence();
        AttackState state = entity.getSyncedAttackFsmState();
        boolean same = lastActionDraw != null
                && lastActionDraw.sequence() == sequence
                && lastActionDraw.state() == state;
        boolean unexpectedSwap = currentSlot == AnimationSlot.SWAP01
                && state != AttackState.WEAPON_CHANGE
                && entity.getMovementState() != UnitEntity.STATE_TRANSFORM;
        boolean rewind = same && currentAnimLoc != null
                && currentAnimLoc.equals(lastActionDraw.animation())
                && !primary.isLooping() && !prediction.active()
                && primary.getCurrentFrame() + 0.001f < lastActionDraw.frame();
        lastActionDraw = new ActionDrawProbe(sequence, state,
                (same ? lastActionDraw.draws() : 0) + 1,
                (same ? lastActionDraw.unexpectedSwapDraws() : 0) + (unexpectedSwap ? 1 : 0),
                (same ? lastActionDraw.rewinds() : 0) + (rewind ? 1 : 0),
                same ? lastActionDraw.firstSlot() : currentSlot,
                same ? lastActionDraw.firstAnimation() : currentAnimLoc,
                currentAnimLoc, primary.getCurrentFrame(),entity.level().getGameTime(),
                entity.getMovementDirection(),entity.getVisualMovementFsmState(),
                entity.getCombatActiveSlot(),obsActionName,primary.getClip()==null?null:primary.getClip().curveInput());
    }
    /** Move's flight-terrain model writes, tracked per drawing path (UnitMeshRenderer#flightTerrainSlot). */
    static final class FlightTerrainWrites {
        /** The visual Move state this path saw on its last frame. */
        dev.capsulearena.movement.MovementState previousMove;
        /** The action Wait's init wrote on flight terrain (0x6DA740, loop 1), held while Move stays in Wait. */
        AnimationSlot waitWrite;

        /** A frame on which this path draws no flight-terrain action: Move is still followed, and
         * Wait's write is not held across it. */
        void skip(dev.capsulearena.movement.MovementState move) {
            previousMove = move;
            waitWrite = null;
        }
    }
}
