package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.registries.DeferredHolder;
import dev.capsulearena.ModSounds;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.vfx.ArenaEffectDef;
import dev.capsulearena.vfx.ArenaEffectManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime OBS animation event dispatcher.
 * <p>
 * Called after the actual model animation update, including zero-delta updates. Looks up the
 * per-frame {@link AnimEventDef} list from an {@link ObsAnimationData} and
 * dispatches each event to the appropriate handler.
 * <p>
 * Mirrors {@code CModelObs::Update}, which queries the crossed frame-event
 * map and calls {@code CModelObs::ThisEvent()} or {@code CModelObs::ChildEvent()}
 * depending on {@code AnimEvent.resource_index}.
 *
 * <h2>Frame-skip handling</h2>
 * <p>
 * Ordinary C5CFC0 queries positive integer keys between the previous float frame
 * and the terminal-clamped current float frame. It separately queries key zero
 * when the previous frame is below .001; it does not replay a loop tail/head.
 * <p>
 * Negative ordinary-action keys are never admitted here. All groups of the
 * named Global_Script are initialized once via the separate C5CE40 path in
 * {@link #processGlobalScript(UnitEntity, ObsAnimationData)}.
 *
 * <h2>Thread safety</h2>
 * <p>
 * Authoritative behavior state lives in the entity or dedicated managers. The
 * singleton retains only test-visible sound receipts keyed by entity id; the
 * renderer clears those receipts with its entity state.
 *
 * <p>Current shipped original client consumers: C59700, C5CFC0, C57A20 and C5ABD0/C5CE40.
 * REA observations and unchanged numerical query calls are bound by
 * <research>rea-obs-action-admission-evidence.json and <research>obs-frame-query.json.
 */
public final class ObsEventProcessor {
    private static final ThreadLocal<String> MODEL_OWNER = ThreadLocal.withInitial(() -> "");
    private static final ThreadLocal<MechVfx.PreparedObsLogicalPass> LOGICAL_PASS = new ThreadLocal<>();
    private static String modelOwner(UnitEntity entity) {
        String owner = MODEL_OWNER.get();
        return owner.isBlank() ? dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(entity.getUnitId()) : owner;
    }
    private static final Map<Integer, Integer> SOUND_SEQUENCE = new ConcurrentHashMap<>();
    /** Test-only readback of actual ordinary queries, including empty/zero
     * delta intervals. Counting never suppresses or rewrites dispatch. */
    private static final Map<Integer, Long> FRAME_QUERY_COUNTS = new ConcurrentHashMap<>();
    public static long frameQueryCount(int entityId) { return FRAME_QUERY_COUNTS.getOrDefault(entityId,0L); }
    private static final Map<Integer, String> LAST_SOUND_ID = new ConcurrentHashMap<>();
    private static final Map<Integer, String> LAST_SOUND_PRODUCER = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> LAST_SOUND_TICK = new ConcurrentHashMap<>();
    private static final Map<Integer, String> LAST_SOUND_ACTION = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> LAST_SOUND_FRAME = new ConcurrentHashMap<>();
    private static final Map<Integer, double[]> LAST_SOUND_POSITION = new ConcurrentHashMap<>();
    private static final ThreadLocal<Integer> DISPATCH_FRAME =
            ThreadLocal.withInitial(() -> -1);
    private record DispatchWindow(float previousFrame, float currentFrame, int eventOrdinal) {}
    private static final ThreadLocal<DispatchWindow> DISPATCH_WINDOW =
            ThreadLocal.withInitial(() -> new DispatchWindow(-1, -1, -1));

    public static int soundSequence(int entityId) {
        return SOUND_SEQUENCE.getOrDefault(entityId, 0);
    }

    public static String lastSoundId(int entityId) {
        return LAST_SOUND_ID.getOrDefault(entityId, "");
    }

    public static String lastSoundProducer(int entityId) {
        return LAST_SOUND_PRODUCER.getOrDefault(entityId, "unknown");
    }

    public static long lastSoundTick(int entityId) {
        return LAST_SOUND_TICK.getOrDefault(entityId, -1L);
    }

    public static String lastSoundAction(int entityId) {
        return LAST_SOUND_ACTION.getOrDefault(entityId, "");
    }

    public static int lastSoundFrame(int entityId) {
        return LAST_SOUND_FRAME.getOrDefault(entityId, -1);
    }

    public static double[] lastSoundPosition(int entityId) {
        double[] position = LAST_SOUND_POSITION.get(entityId);
        return position == null ? null : position.clone();
    }

    public static void clearSoundTelemetry(int entityId) {
        resetSoundTelemetry(entityId);
        dev.capsulearena.client.audio.SourceObsSoundInstance.clearEntity(entityId);
    }

    /** A model-bank switch resets observations, not the parked model's live resource IDs. */
    public static void resetSoundTelemetry(int entityId) {
        FRAME_QUERY_COUNTS.remove(entityId);
        SOUND_SEQUENCE.remove(entityId);
        LAST_SOUND_ID.remove(entityId);
        LAST_SOUND_PRODUCER.remove(entityId);
        LAST_SOUND_TICK.remove(entityId);
        LAST_SOUND_ACTION.remove(entityId);
        LAST_SOUND_FRAME.remove(entityId);
        LAST_SOUND_POSITION.remove(entityId);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ObsEventProcessor.class);
    private static final RuntimeBridge INERT_RUNTIME_BRIDGE = new RuntimeBridge() {};

    /** Singleton — processor is stateless, safe to share. */
    public static final ObsEventProcessor INSTANCE = new ObsEventProcessor();

    private RuntimeBridge runtimeBridge = INERT_RUNTIME_BRIDGE;

    private ObsEventProcessor() {}

    /**
     * Runtime hooks for OBS event types whose backing state lives in the renderer,
     * animation mixer, or model instance rather than in this stateless dispatcher.
     */
    public interface RuntimeBridge {
        default void setNodeVisible(UnitEntity entity, String boneName, boolean visible) {}
        default void applyMaterial(UnitEntity entity, int materialIndex,
                                   int channel,float r, float g, float b, float a, float specularPower) {}
        default void applyTexture(UnitEntity entity, int resourceIndex, String texturePath) {}
        default void applyScale(UnitEntity entity, int resourceIndex, float x, float y, float z) {}
        default void applyRotation(UnitEntity entity, int resourceIndex, float yaw, float pitch, float roll) {}
        default void applyPosition(UnitEntity entity, int resourceIndex, float x, float y, float z) {}
        default void applyScopedScale(UnitEntity entity, int resourceIndex,
                                      float x, float y, float z, boolean globalScope) {}
        default void applyScopedRotation(UnitEntity entity, int resourceIndex,
                                         float yaw, float pitch, float roll,
                                         boolean globalScope) {}
        default void applyScopedPosition(UnitEntity entity, int resourceIndex,
                                         float x, float y, float z, boolean globalScope) {}
        default void applyDirectionalMove(UnitEntity entity, AnimEventType type, int resourceIndex, float distance) {}
        default void applyFade(UnitEntity entity, float currentAlpha, float targetAlpha, float speed) {}
        default void applySourceModelFade(UnitEntity entity,float start,float target,float delta,
                                         ObsDataStore store,String modelOwner,String action,int sourceFrame) { applyFade(entity,start,target,delta); }
        default void setPlayRate(UnitEntity entity, float playRate) {}
        default void setSourceModelPlayRate(UnitEntity entity,float rate,ObsDataStore store,String owner,String action,int frame){setPlayRate(entity,rate);}
        default void scheduleStop(UnitEntity entity, int delayFrames) {}
        default void resetEffect(UnitEntity entity, int resourceIndex, String effectPath) {}
        default void setSoundVolume(UnitEntity entity, int resourceIndex, AnimEventType type, float value,
                                    ObsDataStore store, ObsAnimationData action, String modelOwner) {}
        default void setSoundDistance(UnitEntity entity, int resourceIndex,
                                      float nearRaw, float farRaw, ObsDataStore store, ObsAnimationData action, String modelOwner) {}
        default void addEventDelay(UnitEntity entity, float delayFrames) {}
    }

    /** Sets the renderer/mixer bridge used by OBS event handlers. */
    public void setRuntimeBridge(RuntimeBridge bridge) {
        this.runtimeBridge = bridge != null ? bridge : INERT_RUNTIME_BRIDGE;
    }

    // =========================================================================
    // Main entry points
    // =========================================================================

    /** Dispatch C59700's actual BEFE50 previous/current/terminal receipt. No
     * synthetic -1 restart or loop replay; Global_Script is initialized separately.
     * Returns the exact rows dispatched, for read-only client observation. */
    public List<ObsAnimationData.FrameEvent> processFrame(UnitEntity entity, ObsAnimationData obsData,
                             ObsDataStore store, float frame, float prevFrame, float terminal) {
        return processFrameObserved(entity,obsData,store,frame,prevFrame,terminal,null);
    }
    private List<ObsAnimationData.FrameEvent> processFrameObserved(UnitEntity entity,ObsAnimationData obsData,
            ObsDataStore store,float frame,float prevFrame,float terminal,
            java.util.function.Consumer<List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> beforeRowDispatch){
        return dispatchSelected(entity, selectFrame(entity,obsData,store,frame,prevFrame,terminal),beforeRowDispatch);
    }

    /** Immutable result of ONE actual ordinary query. The private constructor
     * prevents a caller from substituting replayed/authored rows. Selection has
     * no gameplay side effects; both model slots may be preflighted together. */
    public static final class FrameSelection {
        private final ObsAnimationData action;
        private final ObsDataStore store;
        private final float frame, previous, terminal;
        private final List<ObsAnimationData.FrameEvent> rows;
        private FrameSelection(ObsAnimationData action,ObsDataStore store,float frame,float previous,float terminal,
                               List<ObsAnimationData.FrameEvent> rows) {
            this.action=action;this.store=store;this.frame=frame;this.previous=previous;this.terminal=terminal;
            this.rows=List.copyOf(rows);
        }
        public ObsAnimationData action(){return action;}
        public ObsDataStore store(){return store;}
        public float frame(){return frame;}
        public float previous(){return previous;}
        public float terminal(){return terminal;}
        public List<ObsAnimationData.FrameEvent> rows(){return rows;}
    }

    public FrameSelection selectFrame(UnitEntity entity,ObsAnimationData action,ObsDataStore store,
                                     float frame,float previous,float terminal) {
        if(action!=null&&entity!=null&&Boolean.getBoolean("capsulearena.tests.enabled"))
            FRAME_QUERY_COUNTS.merge(entity.getId(),1L,Long::sum);
        return new FrameSelection(action,store,frame,previous,terminal,
                action==null||entity==null?List.of():action.queryFrameEvents(previous,frame,terminal));
    }

    public List<ObsAnimationData.FrameEvent> processSelectedFrame(UnitEntity entity,FrameSelection selection,
            String owner,MechVfx.PreparedObsLogicalPass pass,
            java.util.function.Consumer<List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> beforeRows) {
        String previousOwner=MODEL_OWNER.get();var previousPass=LOGICAL_PASS.get();
        try {
            MODEL_OWNER.set(owner);LOGICAL_PASS.set(pass);
            if(pass!=null)pass.requireSelection(entity,selection,owner);
            return dispatchSelected(entity,selection,beforeRows);
        } finally {MODEL_OWNER.set(previousOwner);LOGICAL_PASS.set(previousPass);}
    }

    private List<ObsAnimationData.FrameEvent> dispatchSelected(UnitEntity entity,FrameSelection selection,
            java.util.function.Consumer<List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> beforeRowDispatch){
        var obsData=selection.action();if(obsData==null||entity==null)return List.of();
        var store=selection.store();float prevFrame=selection.previous(),frame=selection.frame();

        // Iterate source entries, not empty frame numbers. The former 16-frame
        // cap permanently dropped sounds/attachments whenever render caught up
        // more than 16 frames and the caller then committed the new frame.
        int previousFrame = DISPATCH_FRAME.get();
        DispatchWindow previousWindow = DISPATCH_WINDOW.get();
        try {
            var rows = selection.rows();
            // Read-only capture of the ACTUAL query before any row side effect.
            // A diagnostic rejection must not skip/rewrite legacy playback.
            if(beforeRowDispatch!=null)try{beforeRowDispatch.accept(
                    dev.capsulearena.combat.SourceReactionRenderCapture.freezeSelectedRows(obsData,rows));}
            catch(RuntimeException rejected){LOGGER.warn("OBS selection observation rejected",rejected);}
            for (var row : rows) {
                DISPATCH_FRAME.set(row.sourceFrame());
                DISPATCH_WINDOW.set(new DispatchWindow(prevFrame, frame, row.ordinal()));
                AnimEventDef event = row.event();
                if(LOGICAL_PASS.get()==null&&event.rawEventType==12&&event.resourceIndex<0&&(int)Math.rint(event.paramX)==1)
                    dev.capsulearena.client.render.SourceCinematicTargetEffects.attackPoint(entity,obsData,row.sourceFrame(),row.ordinal());
                else if(LOGICAL_PASS.get()==null&&event.rawEventType==12&&event.resourceIndex<0&&(int)Math.rint(event.paramX)==5)
                    dev.capsulearena.client.render.SourceCinematicTargetEffects.terminalMessage(entity,obsData,row.sourceFrame(),row.ordinal());
                dispatchEvent(entity, event, obsData, store, false);
            }
            return rows;
        } finally {
            DISPATCH_FRAME.set(previousFrame);
            DISPATCH_WINDOW.set(previousWindow);
        }
    }

    /** The bank owns a live CModelObs, even when its asset is shared with another form. */
    public List<ObsAnimationData.FrameEvent> processFrame(UnitEntity entity, ObsAnimationData obsData, ObsDataStore store,
                             float frame, float prevFrame, float terminal, String modelOwner) {
        String previous = MODEL_OWNER.get();
        try { MODEL_OWNER.set(modelOwner); return processFrame(entity, obsData, store, frame, prevFrame, terminal); }
        finally { MODEL_OWNER.set(previous); }
    }
    public List<ObsAnimationData.FrameEvent> processFrame(UnitEntity entity,ObsAnimationData obsData,ObsDataStore store,
            float frame,float prevFrame,float terminal,String modelOwner,
            java.util.function.Consumer<List<dev.capsulearena.combat.SourceReactionRenderCapture.Row>> beforeRowDispatch){
        String previous=MODEL_OWNER.get();
        try{MODEL_OWNER.set(modelOwner);return processFrameObserved(entity,obsData,store,frame,prevFrame,terminal,beforeRowDispatch);}
        finally{MODEL_OWNER.set(previous);}
    }

    /**
     * Fire every frame group in the named Global_Script once at model initialization.
     * <p>
     * In the engine these run immediately when the {@code CFrameEventSys} is loaded
     * for the {@code "Global_Script"} pseudo-animation entry.
     *
     * @param entity  the entity being initialized
     * @param obsData the {@code "Global_Script"} {@link ObsAnimationData}; no-op if null
     * @param store   the model's resource table
     */
    public void processGlobalScript(UnitEntity entity, ObsAnimationData obsData,
                                    ObsDataStore store) {
        if (obsData == null || entity == null) return;

        int previousFrame = DISPATCH_FRAME.get();
        DispatchWindow previousWindow = DISPATCH_WINDOW.get();
        try {
            for (var event : obsData.initializationEvents()) {
                DISPATCH_FRAME.set(event.sourceFrame());
                DISPATCH_WINDOW.set(new DispatchWindow(event.sourceFrame(), event.sourceFrame(), event.ordinal()));
                dispatchEvent(entity, event.event(), obsData, store, true);
            }
        } finally {
            DISPATCH_FRAME.set(previousFrame);
            DISPATCH_WINDOW.set(previousWindow);
        }
    }

    public void processGlobalScript(UnitEntity entity, ObsAnimationData obsData, ObsDataStore store,
                                    String modelOwner) {
        String previous = MODEL_OWNER.get();
        try { MODEL_OWNER.set(modelOwner); processGlobalScript(entity, obsData, store); }
        finally { MODEL_OWNER.set(previous); }
    }

    // =========================================================================
    // Event dispatcher
    // =========================================================================

    /**
     * Dispatch a single {@link AnimEventDef} to the appropriate handler.
     * <p>
     * Mirrors the switch table in {@code CModelObs::ThisEvent} ({@code 0x10003F00})
     * and {@code CModelObs::ChildEvent} ({@code 0x10004A00}).
     */
    private void dispatchEvent(UnitEntity entity, AnimEventDef event,
                               ObsAnimationData obsData, ObsDataStore store,
                               boolean globalScope) {
        var exactPass=LOGICAL_PASS.get();
        if(exactPass!=null){
            if(globalScope)throw new IllegalStateException("Global cannot enter an ordinary logical pass");
            exactPass.requireRow(entity,obsData,store,event);
            if(event.rawEventType==11)handleSound(entity,event,obsData,store);
            else exactPass.executeRow(entity,obsData,store,event,DISPATCH_FRAME.get());
            return;
        }
        AnimEventType type = event.resolvedType();
        if (type == null) {
            // Unknown or unused type (4, 5, 14, 25, 26) — no-op, matching engine behaviour
            return;
        }

        switch (type) {
            case ATTACH_EFFECT:
            case ATTACH_EFFECT_FORCED:
                handleAttachEffect(entity, event, obsData, store,
                        type == AnimEventType.ATTACH_EFFECT_FORCED, globalScope);
                break;

            case DETACH_EFFECT:
            case DETACH_EFFECT_ALT:
                handleDetachEffect(entity, event, obsData, store, globalScope);
                break;

            case SOUND:
                handleSound(entity, event, obsData, store);
                break;

            case HIDE:
                handleHide(entity, event);
                break;

            case SHOW:
                handleShow(entity, event);
                break;

            case MATERIAL:
                handleMaterial(entity, event);
                break;

            case SCALE:
                handleScale(entity, event);
                setPreparedResourceTransform(entity, event, obsData, store, type);
                runtimeBridge.applyScopedScale(
                        entity, event.resourceIndex,
                        event.paramX, event.paramY, event.paramZ, globalScope);
                break;

            case ROTATION:
                handleRotation(entity, event);
                setPreparedResourceTransform(entity, event, obsData, store, type);
                runtimeBridge.applyScopedRotation(
                        entity, event.resourceIndex,
                        event.paramX, event.paramY, event.paramZ, globalScope);
                break;

            case POSITION:
                handlePosition(entity, event);
                setPreparedResourceTransform(entity, event, obsData, store, type);
                runtimeBridge.applyScopedPosition(
                        entity, event.resourceIndex,
                        event.paramX, event.paramY, event.paramZ, globalScope);
                break;

            case FORWARD:
            case RIGHT:
            case UP:
                handleDirectionalMove(entity, event, type);
                break;

            case FADE:
                // Current ThisEvent and named GlobalEvent own +388. ChildEvent
                // has no FADE case; do not reinterpret it as a particle fade.
                if (event.resourceIndex < 0) runtimeBridge.applySourceModelFade(entity,event.paramX,event.paramY,event.paramZ,
                        store,modelOwner(entity),obsData==null?"":obsData.getAnimationName(),DISPATCH_FRAME.get());
                break;

            case PLAYRATE:
                // Current ThisEvent writes an absolute model rate. Positive
                // child targets have no PLAYRATE case in C56400.
                if(event.resourceIndex<0)runtimeBridge.setSourceModelPlayRate(entity,event.paramX,store,modelOwner(entity),
                        obsData==null?"":obsData.getAnimationName(),DISPATCH_FRAME.get());
                break;

            case STOPDELAY:
                handleStopDelay(entity, event);
                break;

            case RESET:
                handleReset(entity, event, obsData, store);
                break;

            case TEXTURE:
                handleTexture(entity, event, obsData, store);
                break;

            case DELAY:
                handleDelay(entity, event);
                break;

            case VOLUME:
            case VOLUME_DIST:
                handleVolume(entity, event, type, store, obsData);
                break;

            default:
                // UNKNOWN_0E and any future unmapped types fall through silently
                break;
        }
    }

    // =========================================================================
    // Effect handlers
    // =========================================================================

    /**
     * Handle ATTACH_EFFECT (type 2) and ATTACH_EFFECT_FORCED (type 6).
     * <p>
     * Engine flow ({@code CModelObs::ThisEvent} case 2/6 at {@code 0x10003F00}):
     * <ol>
     *   <li>Resolve the target {@code CEffect*} from the resource table using
     *       {@code (int)event.param_x} as the resource slot index.</li>
     *   <li>If the effect is currently attached somewhere, detach it first.</li>
     *   <li>Type 6 only: call {@code CEffect::ForcedRestore()} to reset the
     *       particle system, unless {@code DetachOption == 3} and still active.</li>
     *   <li>Check effect-level threshold ({@code m_nEffectLevel_exref > 3} or
     *       {@code boneName == "Skj01"}) — skip attachment if below threshold.</li>
     *   <li>Call {@code CModel::AttachSceneObject(this, effect, boneName)} to
     *       parent the effect to the named bone in the skeleton hierarchy.</li>
     *   <li>Register the attachment in the frame event tracking list.</li>
     * </ol>
     *
     * <p>Example from an original unit model (frame 0):
     * <pre>
     *   ATTACH_EFFECT_FORCED res=-1 slot=0 bone="booster_01"  // effect[0]
     *   ATTACH_EFFECT_FORCED res=-1 slot=1 bone="booster_02"  // effect[1]
     *   ATTACH_EFFECT_FORCED res=-1 slot=2 bone="booster_03"  // effect[2]
     * </pre>
     *
     * @param entity    the entity to attach the effect to
     * @param event     the parsed AnimEvent
     * @param store     resource store for path resolution
     * @param forced    {@code true} if ATTACH_EFFECT_FORCED (calls ForcedRestore first)
     */
    public void handleAttachEffect(UnitEntity entity, AnimEventDef event,
                                   ObsDataStore store, boolean forced) {
        handleAttachEffect(entity, event, null, store, forced, false);
    }
    private void setPreparedResourceTransform(UnitEntity entity, AnimEventDef event,
            ObsAnimationData action, ObsDataStore store, AnimEventType type) {
        if (!entity.level().isClientSide || store == null) return;
        var resource = store.getSourceResource(action, event.resourceIndex);
        if (resource != null && resource.type() == ObsDataStore.RES_TYPE_EFFECT)
            MechVfx.setPreparedObsEffectTransform(entity.getId(), MODEL_OWNER.get(), resource.index(), store, type,
                    new net.minecraft.world.phys.Vec3(event.paramX, event.paramY, event.paramZ));
    }

    private void handleAttachEffect(UnitEntity entity, AnimEventDef event,
                                    ObsAnimationData obsData, ObsDataStore store, boolean forced,
                                    boolean globalScope) {
        if (!entity.level().isClientSide) {
            return;
        }
        var pass=LOGICAL_PASS.get();
        if(pass!=null){
            if(globalScope)throw new IllegalStateException("Global is not an ordinary admitted model pass");
            pass.attach(entity,obsData,store,event,forced);
            return;
        }
        int slot = event.effectSlotIndex(); // (int) param_x
        String effectPath = resolveResourcePath(obsData, store, slot);
        if (effectPath == null) {
            LOGGER.warn("handleAttachEffect: resource slot {} out of range for entity {}",
                    slot, entity.getId());
            return;
        }

        ArenaEffectDef effectDef = MechVfx.loadObsEffectDefinition(
                entity.getId(), MODEL_OWNER.get(), store, effectPath);
        if (effectDef == null) {
            LOGGER.warn("handleAttachEffect: no generated ZFX effect resource for path='{}' entity={}",
                    effectPath, entity.getId());
            return;
        }
        var descriptor = store == null ? null : store.getSourceResource(obsData, slot);
        int effectId = descriptor == null ? MechVfx.attachObsEffect(entity, effectDef, effectPath, event.boneName, forced, globalScope, slot)
                : MechVfx.attachPreparedObsEffect(entity, effectDef, effectPath, event.boneName, forced, globalScope,
                        slot, MODEL_OWNER.get(), descriptor.index(), store);
        LOGGER.debug("handleAttachEffect: entity={} slot={} path='{}' bone='{}' forced={} global={} effectId={}",
                entity.getId(), slot, effectPath, event.boneName, forced, globalScope, effectId);
    }

    /**
     * Handle DETACH_EFFECT (type 3) and DETACH_EFFECT_ALT (type 7).
     * <p>
     * Engine flow ({@code CModelObs::ThisEvent} case 3/7):
     * <ol>
     *   <li>Resolve the {@code CSceneObject*} from the resource table.</li>
     *   <li>If currently attached (parent pointer != null):
     *       call {@code CModel::DetachSceneObject(this, sceneObject, boneName)}.</li>
     *   <li>Remove from the frame event's attachment tracking list.</li>
     * </ol>
     *
     * <p>Note: In the analyzed files no explicit DETACH events were
     * observed. Effects are typically detached implicitly on animation change or
     * model destruction.
     *
     * @param entity the entity to detach the effect from
     * @param event  the parsed AnimEvent
     * @param store  resource store for path resolution
     */
    public void handleDetachEffect(UnitEntity entity, AnimEventDef event, ObsDataStore store) {
        handleDetachEffect(entity, event, null, store, false);
    }

    private void handleDetachEffect(UnitEntity entity, AnimEventDef event,
                                    ObsAnimationData obsData, ObsDataStore store, boolean initialization) {
        if (!entity.level().isClientSide) {
            return;
        }
        if (!dev.capsulearena.vfx.SourceObsEffectDetachPolicy.isModelEvent(event.resourceIndex, initialization)) return;
        int slot = event.effectSlotIndex();
        String effectPath = resolveResourcePath(obsData, store, slot);
        if (effectPath == null) {
            LOGGER.warn("handleDetachEffect: resource slot {} out of range for entity {}",
                    slot, entity.getId());
            return;
        }

        var descriptor = store == null ? null : store.getSourceResource(obsData, slot);
        Integer selected = descriptor != null && descriptor.type() == ObsDataStore.RES_TYPE_EFFECT
                ? MechVfx.detachPreparedObsEffect(entity, modelOwner(entity), descriptor.index(), store, event.boneName) : null;
        // Only an unconstructed carrier uses the explicit legacy adapter.
        // A known resource with a failed exact-node lookup is a source no-op,
        // not permission to delete another object sharing its filename.
        int detached = selected != null ? selected : MechVfx.detachObsEffect(entity, effectPath, event.boneName);
        LOGGER.debug("handleDetachEffect: entity={} slot={} path='{}' bone='{}' detached={}",
                entity.getId(), slot, effectPath, event.boneName, detached);
    }

    // =========================================================================
    // Sound handler
    // =========================================================================

    /**
     * Handle SOUND (type 11) — play a 3D positional sound.
     * <p>
     * Engine: resolves the {@code sdrs\*.zsd} sound resource at
     * {@code (int)event.param_x} and plays it via {@code CSoundSystem} at the
     * entity's world position.
     *
     * @param entity the entity at whose position the sound plays
     * @param event  the parsed AnimEvent (paramX = sound slot)
     * @param store  resource store for path resolution
     */
    public void handleSound(UnitEntity entity, AnimEventDef event, ObsDataStore store) {
        handleSound(entity, event, null, store);
    }

    private void handleSound(UnitEntity entity, AnimEventDef event,
                             ObsAnimationData obsData, ObsDataStore store) {
        int slot=event.resourceSlotIndex();
        var prepared=LOGICAL_PASS.get()==null?null:LOGICAL_PASS.get().preparedSound(obsData,store,slot);
        String soundPath = prepared==null?resolveResourcePath(obsData, store, slot):prepared.descriptor().path();
        if (soundPath == null) {
            LOGGER.warn("handleSound: resource slot {} out of range for entity {}",
                    slot, entity.getId());
            return;
        }

        String soundId = prepared==null?soundEventIdFromPath(soundPath):prepared.soundId();
        SoundEvent soundEvent = prepared==null?resolveSoundEvent(soundId):prepared.event();
        if (soundEvent == null) {
            LOGGER.warn("handleSound: no generated SoundEvent for path='{}' id='{}' entity={}",
                    soundPath, soundId, entity.getId());
            return;
        }

        String action = obsData == null ? "" : obsData.getAnimationName();
        String producer = action.startsWith("hurt_") || action.startsWith("knockdown")
                ? "victim-hurt-obs"
                : action.startsWith("atk") || action.startsWith("sp_")
                ? "attack-obs" : "model-obs";
        int sourceFrame = DISPATCH_FRAME.get();
        double x = entity.getX(), y = entity.getY(), z = entity.getZ();
        // Native Update visits every crossed event in order in THIS update.
        // Catch-up is not a license to insert future wall-clock playback:
        // doing so delays SOUND relative to its ATTACH_EFFECT / hit presentation.
        DispatchWindow window = DISPATCH_WINDOW.get();
        var sourceEvent = new dev.capsulearena.client.audio.SourceObsSoundInstance.SourceEvent(
                entity.getId(), modelOwner(entity), producer, action, obsData == null ? "" : obsData.getAnimationPath(),
                sourceFrame, window.eventOrdinal(), window.previousFrame(), window.currentFrame(),
                entity.level().getGameTime(), System.nanoTime(),
                entity.getCombatActionSequence(), entity.getHitReactionSequence(), x, y, z,
                producer.equals("victim-hurt-obs")?entity.getOrdinaryReactionContact():null);
        if (!dev.capsulearena.client.SourceReactionClientRuntime.claimLocalOnsetAudio(entity, sourceEvent)) return;
        playSoundNow(entity, soundEvent, slot, soundId, action,
                producer, sourceFrame, x, y, z, sourceEvent, store, obsData);
    }

    private static void playSoundNow(UnitEntity entity, SoundEvent soundEvent, int slot,
                                     String soundId, String action,
                                     String producer, int sourceFrame,
                                     double x, double y, double z,
                                     dev.capsulearena.client.audio.SourceObsSoundInstance.SourceEvent sourceEvent,
                                     ObsDataStore store, ObsAnimationData obsData) {
        if (entity.level().isClientSide) {
            // OBS owns an independent Sound3D resource. 0008.gdt is a
            // CDestroyableBlock table, not a mech or weapon audio profile.
            if(LOGICAL_PASS.get()!=null)dev.capsulearena.client.audio.SourceObsSoundInstance.playPreparedResource(
                    LOGICAL_PASS.get().preparedSound(obsData,store,slot),x,y,z,sourceEvent);
            else dev.capsulearena.client.audio.SourceObsSoundInstance.playResource(
                    soundEvent, x, y, z, sourceEvent, store, obsData, slot);
        }
        LAST_SOUND_ID.put(entity.getId(), soundId);
        SOUND_SEQUENCE.merge(entity.getId(), 1, Integer::sum);
        LAST_SOUND_PRODUCER.put(entity.getId(), producer);
        LAST_SOUND_TICK.put(entity.getId(), entity.level().getGameTime());
        LAST_SOUND_ACTION.put(entity.getId(), action);
        LAST_SOUND_FRAME.put(entity.getId(), sourceFrame);
        LAST_SOUND_POSITION.put(entity.getId(), new double[]{x, y, z});
        LOGGER.debug("handleSound: entity={} soundId='{}' sourceFrame={} action={} position=({}, {}, {})",
                entity.getId(), soundId, sourceFrame, action, x, y, z);
    }
    /** Pure generated SoundEvent + exact preallocated Sound3D identity receipt.
     * Resolves before beginBase; a missing registry event cannot be skipped
     * after earlier rows mutated state or an OBS cursor was committed. */
    public static dev.capsulearena.client.audio.SourceObsSoundInstance.PreparedSoundPlay preflightPreparedSound(
            int actor,String owner,ObsDataStore store,ObsAnimationData action,int local){
        var view=dev.capsulearena.client.audio.SourceObsSoundInstance.inspectPreparedModelSound(actor,owner,store,action,local);
        if(view.status()!=dev.capsulearena.client.audio.SourceSoundResources.LookupStatus.READY)throw new IllegalStateException("prepared Sound3D not ready: "+view.status());
        String id=soundEventIdFromPath(view.descriptor().path());var event=INSTANCE.resolveSoundEvent(id);
        if(event==null)throw new IllegalStateException("no generated SoundEvent for exact prepared descriptor "+view.descriptor().path());
        return new dev.capsulearena.client.audio.SourceObsSoundInstance.PreparedSoundPlay(actor,owner,store,action,local,
                view.descriptor(),view.identity(),id,event);
    }

    /**
     * Convert an OBS sound resource path such as {@code sdrs\NNNN.zsd} to the
     * generated sound event id {@code <root>.sfx.NNNN}.
     */
    public static String soundEventIdFromPath(String soundPath) {
        if (soundPath == null || soundPath.isBlank()) {
            return "";
        }
        String normalized = soundPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        int slash = normalized.lastIndexOf('/');
        String filename = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        return (ContentIdentity.root()+".sfx.") + base.replaceAll("[^a-z0-9._-]", "_");
    }

    private SoundEvent resolveSoundEvent(String soundId) {
        if (soundId == null || soundId.isBlank()) {
            return null;
        }
        DeferredHolder<SoundEvent, SoundEvent> holder = ModSounds.SOURCE_SOUNDS.get(soundId);
        if (holder == null) {
            return null;
        }
        try {
            return holder.get();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    private String resolveResourcePath(ObsAnimationData obsData, ObsDataStore store, int index) {
        String path = obsData != null ? obsData.getResourcePath(index) : null;
        if (path != null) return path;
        return store != null ? store.getResourcePath(index) : null;
    }

    // =========================================================================
    // Visibility handlers
    // =========================================================================

    /**
     * Handle HIDE (type 20) — hide a named skeleton node.
     * <p>
     * Engine: {@code CModel::SetVisible(boneName, false)} sets the node's
     * render flag to invisible. The node continues to participate in
     * skinning/transforms but is not submitted to the draw call.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent; {@code event.boneName} is the node to hide
     */
    public void handleHide(UnitEntity entity, AnimEventDef event) {
        if (event.boneName.isEmpty()) return;

        runtimeBridge.setNodeVisible(entity, event.boneName, false);

        LOGGER.debug("handleHide: entity={} bone='{}'", entity.getId(), event.boneName);
    }

    /**
     * Handle SHOW (type 21) — show a named skeleton node.
     * <p>
     * Engine: {@code CModel::SetVisible(boneName, true)}.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent; {@code event.boneName} is the node to show
     */
    public void handleShow(UnitEntity entity, AnimEventDef event) {
        if (event.boneName.isEmpty()) return;

        runtimeBridge.setNodeVisible(entity, event.boneName, true);

        LOGGER.debug("handleShow: entity={} bone='{}'", entity.getId(), event.boneName);
    }

    // =========================================================================
    // Material / texture handlers
    // =========================================================================

    /**
     * Handle MATERIAL (type 1) — override material colour and specular power.
     * <p>
     * Engine ({@code CModelObs::ThisEvent} case 1):
     * index=paramY; channel=paramZ (0 ambient,1 diffuse,2 emissive).
     * Extras are ARGB and paramW always changes original-table power. There
     * is NO RestoreMaterial call here; CheckLOD later synchronizes draw fields.
     * A positive resource index dispatches ChildEvent, which has no type1 case.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent
     */
    public void handleMaterial(UnitEntity entity, AnimEventDef event) {
        if(event.resourceIndex>=0)return;
        runtimeBridge.applyMaterial(entity, (int)event.paramY,(int)event.paramZ,
                event.extraFloats[1], event.extraFloats[2],
                event.extraFloats[3], event.extraFloats[0],
                event.paramW);
    }

    /**
     * Handle TEXTURE (type 13) — swap a material's texture at runtime.
     * <p>
     * Engine: {@code CMaterial::SetTexture(materialIndex, texturePath, slotIndex)}.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent (resourceIndex = texture resource slot)
     * @param store  resource store for path resolution
     */
    public void handleTexture(UnitEntity entity, AnimEventDef event, ObsDataStore store) {
        handleTexture(entity, event, null, store);
    }

    private void handleTexture(UnitEntity entity, AnimEventDef event,
                               ObsAnimationData obsData, ObsDataStore store) {
        String texPath = resolveResourcePath(obsData, store, event.resourceIndex);
        runtimeBridge.applyTexture(entity, event.resourceIndex, texPath);
        LOGGER.debug("handleTexture: entity={} texPath='{}'", entity.getId(), texPath);
    }

    // =========================================================================
    // Transform handlers
    // =========================================================================

    /**
     * Handle SCALE (type 10) — set entity/node scale.
     * <p>
     * Engine: sets {@code CModel} node scale to {@code (paramX, paramY, paramZ)}.
     * If {@code event.resourceIndex >= 0}, targets the child resource at that index.
     *
     * @param entity the entity whose scale to set
     * @param event  the parsed AnimEvent; param_xyz = scale (x, y, z)
     */
    public void handleScale(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.applyScale(entity, event.resourceIndex, event.paramX, event.paramY, event.paramZ);
        LOGGER.debug("handleScale: entity={} scale=({},{},{})",
                entity.getId(), event.paramX, event.paramY, event.paramZ);
    }

    /**
     * Handle ROTATION (type 8) — set entity/node rotation.
     * <p>
     * Engine: yaw/pitch/roll in DEGREES applied to the model node or child resource.
     * {@code CModelObs+0x380} stores the current rotation angles (3 floats).
     *
     * @param entity the entity whose rotation to set
     * @param event  the parsed AnimEvent; param_xyz = yaw/pitch/roll (degrees)
     */
    public void handleRotation(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.applyRotation(entity, event.resourceIndex, event.paramX, event.paramY, event.paramZ);
        LOGGER.debug("handleRotation: entity={} yaw/pitch/roll=({},{},{})",
                entity.getId(), event.paramX, event.paramY, event.paramZ);
    }

    /**
     * Handle POSITION (type 9) — set entity/node world position.
     * <p>
     * Engine: applies {@code (paramX, paramY, paramZ)} as world-space position
     * to the model node or child resource.
     *
     * @param entity the entity whose position to set
     * @param event  the parsed AnimEvent; param_xyz = world position (x, y, z)
     */
    public void handlePosition(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.applyPosition(entity, event.resourceIndex, event.paramX, event.paramY, event.paramZ);
        LOGGER.debug("handlePosition: entity={} pos=({},{},{})",
                entity.getId(), event.paramX, event.paramY, event.paramZ);
    }

    /**
     * Handle directional movement events: FORWARD (15), RIGHT (16), UP (27).
     * <p>
     * Engine: moves the entity or child resource {@code param_x} ZOA units along the
     * specified local-space axis vector of the model. Handled by both
     * {@code ThisEvent} and {@code ChildEvent}.
     *
     * @param entity the entity to move
     * @param event  the parsed AnimEvent; param_x = distance
     * @param type   FORWARD, RIGHT, or UP
     */
    public void handleDirectionalMove(UnitEntity entity, AnimEventDef event, AnimEventType type) {
        runtimeBridge.applyDirectionalMove(entity, type, event.resourceIndex, event.paramX);
        LOGGER.debug("handleDirectionalMove: entity={} type={} dist={}",
                entity.getId(), type, event.paramX);
    }

    // =========================================================================
    // Fade handler
    // =========================================================================

    /**
     * Handle FADE (type 24) — animate model alpha transparency.
     * <p>
     * Engine ({@code CModelObs::ThisEvent} case 24):
     * sets three floats on the {@code CModelObs} instance:
     * <ul>
     *   <li>{@code +0x384}: fade_alpha_current = {@code event.paramX}</li>
     *   <li>{@code +0x388}: fade_alpha_target   = {@code event.paramY}</li>
     *   <li>{@code +0x38C}: fade_alpha_speed    = {@code event.paramZ}</li>
     * </ul>
     * The alpha is interpolated toward the target each frame at the given speed.
     *
     * @param entity the entity whose alpha to fade
     * @param event  the parsed AnimEvent; paramX=current, paramY=target, paramZ=speed
     */
    public void handleFade(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.applyFade(entity, event.paramX, event.paramY, event.paramZ);
        LOGGER.debug("handleFade: entity={} current={} target={} speed={}",
                entity.getId(), event.paramX, event.paramY, event.paramZ);
    }

    // =========================================================================
    // Playback-control handlers
    // =========================================================================

    /**
     * Handle PLAYRATE (type 17) — change animation playback speed.
     * <p>
     * Engine: sets the animation playback rate multiplier. 1.0 = normal speed.
     *
     * @param entity the entity whose animation rate to change
     * @param event  the parsed AnimEvent; param_x = playback speed multiplier
     */
    public void handlePlayrate(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.setPlayRate(entity, event.paramX);
        LOGGER.debug("handlePlayrate: entity={} rate={}", entity.getId(), event.paramX);
    }

    /**
     * Handle STOPDELAY (type 18) — stop animation after a delay.
     * <p>
     * Engine: sets {@code CModelObs+0x456} (ani_stop_delay u16) to
     * {@code (int)event.paramX} and arms {@code CModelObs+0x458} (ani_stop_counter).
     * The animation stops when the counter expires.
     *
     * @param entity the entity whose animation to schedule for stop
     * @param event  the parsed AnimEvent; param_x = frames to wait before stop
     */
    public void handleStopDelay(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.scheduleStop(entity, (int) event.paramX);
        LOGGER.debug("handleStopDelay: entity={} delayFrames={}", entity.getId(), (int) event.paramX);
    }

    // =========================================================================
    // Child resource handlers
    // =========================================================================

    /**
     * Handle RESET (type 19) — reset a child CEffect particle system.
     * <p>
     * Engine ({@code CModelObs::ChildEvent} case 19):
     * calls {@code CEffect::Reset()} on the child resource at
     * {@code event.resourceIndex}. This replays the particle emitter from the
     * beginning without re-attaching.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent (resourceIndex = child resource slot)
     * @param store  resource store for path resolution
     */
    public void handleReset(UnitEntity entity, AnimEventDef event, ObsDataStore store) {
        handleReset(entity, event, null, store);
    }

    private void handleReset(UnitEntity entity, AnimEventDef event,
                             ObsAnimationData obsData, ObsDataStore store) {
        String effectPath = resolveResourcePath(obsData, store, event.resourceIndex);
        runtimeBridge.resetEffect(entity, event.resourceIndex, effectPath);
        LOGGER.debug("handleReset: entity={} path='{}'", entity.getId(), effectPath);
    }

    /**
     * Handle VOLUME (type 22) / VOLUME_DIST (type 23) — set sound volume or distance.
     * <p>
     * Engine ({@code 0x00C56400} cases 22 at 0x00C566B3 and 23 at 0x00C56720): only records whose
     * first field is non-negative reach these cases (routed at 0x00C5A18E). The sound is the action
     * resource selected by the truncated first float (as a sound event selects it), and that same
     * float is the volume (22) or the minimum distance (23); the maximum distance is the second float.
     *
     * @param entity the entity owning the model
     * @param event  the parsed AnimEvent; param_x = slot and volume (22) or min distance (23), param_y = max distance (23)
     * @param type   VOLUME or VOLUME_DIST
     */
    public void handleVolume(UnitEntity entity, AnimEventDef event, AnimEventType type,
                             ObsDataStore store, ObsAnimationData obsData) {
        if (event.resourceIndex < 0) return;
        if (type == AnimEventType.VOLUME_DIST) {
            runtimeBridge.setSoundDistance(entity, event.resourceSlotIndex(),
                    event.paramX, event.paramY, store, obsData, modelOwner(entity));
        } else {
            runtimeBridge.setSoundVolume(entity, event.resourceSlotIndex(), type, event.paramX, store, obsData, modelOwner(entity));
        }
        LOGGER.debug("handleVolume: entity={} type={} value={} secondary={}",
                entity.getId(), type, event.paramX, event.paramY);
    }

    /**
     * Handle DELAY (type 12) — internal event timing delay.
     * <p>
     * Engine ({@code CModelObs::ThisEvent} case 12) appends the integer value of
     * {@code event.paramX} to the active AnimEvent's message vector at +0x38.
     * Combat FSMs consume these message IDs (e.g. attack point 1, clear 5).
     * This is not a sleep or a delay of subsequent SOUND/effect events.
     * <p>
     * In the Minecraft port this is routed to the animation runtime bridge.
     *
     * @param entity the entity (unused currently)
     * @param event  the parsed AnimEvent; param_x = delay value
     */
    public void handleDelay(UnitEntity entity, AnimEventDef event) {
        runtimeBridge.addEventDelay(entity, event.paramX);
        LOGGER.debug("handleDelay: entity={} delay={}", entity.getId(), event.paramX);
    }
}
