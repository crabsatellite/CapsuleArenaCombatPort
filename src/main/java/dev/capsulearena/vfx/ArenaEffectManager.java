package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.animation.AnimationBinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Global singleton managing all active {@link ArenaEffect} instances.
 * <p>
 * Responsibilities:
 * <ul>
 *   <li>Create, track, and destroy effect instances.</li>
 *   <li>Attach effects to entity bones for live transform tracking.</li>
 *   <li>Tick all active effects each client frame.</li>
 *   <li>Delegate rendering to {@link ArenaEffectRenderer}.</li>
 *   <li>Clean up all effects associated with a given entity on despawn.</li>
 * </ul>
 * <p>
 * Thread safety: all methods must be called from the client thread.
 * The manager is entirely client-side; it is never ticked on the server.
 * <p>
 * Reference: {@code CEffectManager} in ZOA engine (inferred from
 * {@code CEffect::LoadCommon @ 0x10035DC0} resource pool usage).
 */
public final class ArenaEffectManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(ArenaEffectManager.class);

    // =========================================================================
    // Singleton
    // =========================================================================

    private static final ArenaEffectManager INSTANCE = new ArenaEffectManager();

    public static ArenaEffectManager getInstance() {
        return INSTANCE;
    }

    private ArenaEffectManager() {}

    // =========================================================================
    // State
    // =========================================================================

    /** Auto-incrementing effect ID counter. */
    private final AtomicInteger nextEffectId = new AtomicInteger(1);

    /** All active effects keyed by effectId. */
    /** Native manager vector order is insertion order; it also fixes shared CRT call order. */
    private final Map<Integer, ArenaEffect> effectsById = new LinkedHashMap<>();
    /** Exact existing object only; a missing ID never constructs an effect. */
    public java.util.Optional<ArenaEffect.StateSnapshot> effectStateSnapshot(int effectId){
        var effect=effectsById.get(effectId);return effect==null?java.util.Optional.empty():java.util.Optional.of(effect.stateSnapshot());
    }
    public boolean isCurrentSnapshot(ArenaEffect.StateSnapshot snapshot){
        if(snapshot==null)return false;var effect=effectsById.get(snapshot.effectId());
        return effect!=null&&snapshot.identity().matches(effect)&&snapshot.equals(effect.stateSnapshot());
    }
    private final SourceCrtRandom particleRandom = new SourceCrtRandom(
            (int)Long.decode(System.getProperty("capsulearena.sourceCrtSeed","1")).longValue());

    /** Parsed ZFX definitions keyed by normalized resource path, e.g. <root>/fxrs/NNNN.zfx. */
    private final Map<String, ArenaEffectDef> effectDefsByPath = new HashMap<>();
    private final Map<String,ArenaEffectRenderer.DirectAssetPreparation> directAssetsByPath=new HashMap<>();
    public ArenaEffectRenderer.DirectAssetPreparation directAssetPreparation(String effectPath) {
        return directAssetsByPath.get(effectResourcePathFromObsPath(effectPath));
    }
    /** Resource reload invalidates immutable definitions, not the live
     * instance clocks that still own their old definitions until cleanup. */
    public void invalidateDefinitions() {effectDefsByPath.clear();directAssetsByPath.clear();}

    /**
     * Secondary index: entity ID → list of effectIds attached to that entity.
     * Used by {@link #cleanup(int)} to efficiently remove all effects for a despawning entity.
     */
    private final Map<Integer, List<Integer>> effectsByEntity = new HashMap<>();
    private long createdEffectCount;
    private long attachmentBindCount;
    private long attachmentRefreshCount;
    public record Birth(int id,int parent,String path,Vec3 position) {}
    private java.util.function.Consumer<Birth> birthObserver;
    /** Bounded scenario-owned observer, not a production effect history. */
    public void setBirthObserver(java.util.function.Consumer<Birth> value){birthObserver=value;}

    // =========================================================================
    // Effect creation
    // =========================================================================

    /**
     * Spawn a new free-standing effect at a world position.
     * <p>
     * The effect begins ticking immediately on the next {@link #tick(float)} call.
     *
     * @param def      the immutable effect definition (from {@link ZfxParser})
     * @param position world-space spawn position
     * @return the newly assigned effect ID (use for subsequent attach/destroy calls)
     */
    public int createEffect(ArenaEffectDef def, Vec3 position) {
        int id = nextEffectId.getAndIncrement();
        ArenaEffect effect = new ArenaEffect(id, -1, def, position,particleRandom);
        effectsById.put(id, effect);
        createdEffectCount++;
        if(birthObserver!=null)birthObserver.accept(new Birth(id,-1,def.sourcePath,position));
        LOGGER.debug("ArenaEffectManager: created effect {} from '{}' at {}",
                id, def.sourcePath, position);
        return id;
    }

    /**
     * Spawn a new effect owned by a specific entity at a world position.
     * <p>
     * The entity association allows bulk removal via {@link #cleanup(int)}.
     *
     * @param def      the immutable effect definition
     * @param entityId Minecraft entity ID of the owning entity
     * @param position initial world-space position
     * @return the newly assigned effect ID
     */
    public int createEffect(ArenaEffectDef def, int entityId, Vec3 position) {
        int id = nextEffectId.getAndIncrement();
        ArenaEffect effect = new ArenaEffect(id, entityId, def, position,particleRandom);
        effectsById.put(id, effect);
        effectsByEntity.computeIfAbsent(entityId, k -> new ArrayList<>()).add(id);
        createdEffectCount++;
        if(birthObserver!=null)birthObserver.accept(new Birth(id,entityId,def.sourcePath,position));
        LOGGER.debug("ArenaEffectManager: created effect {} for entity {} at {}", id, entityId, position);
        return id;
    }

    /**
     * Resolve and parse a ZFX effect definition from an OBS resource table path.
     *
     * @param effectPath OBS path such as {@code fxrs\NNNN.zfx}
     * @return parsed effect definition, or {@code null} if the resource is unavailable
     */
    public ArenaEffectDef getOrLoadEffectDef(String effectPath) {
        String resourcePath = effectResourcePathFromObsPath(effectPath);
        if (resourcePath.isEmpty()) {
            return null;
        }
        return effectDefsByPath.computeIfAbsent(resourcePath, this::loadEffectDef);
    }

    /** Only a model-owned OBS resource inherits the model's bank. Other
     * producers continue to use their own explicitly attributed identity. */
    public ArenaEffectDef getOrLoadEffectDefForModel(String modelKey, String nativeEffectPath) {
        if (!dev.capsulearena.data.SourceAssetNamespace.historicalModel(modelKey))
            return getOrLoadEffectDef(nativeEffectPath);
        String path = dev.capsulearena.data.SourceAssetNamespace.effectPath(modelKey, nativeEffectPath);
        return effectDefsByPath.computeIfAbsent(path, this::loadEffectDef);
    }

    /**
     * Convert an OBS effect resource path to the generated mod resource path.
     */
    public static String effectResourcePathFromObsPath(String effectPath) {
        if (effectPath == null || effectPath.isBlank()) {
            return "";
        }
        String normalized = effectPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        int fxrsIndex = normalized.lastIndexOf("fxrs/");
        if (fxrsIndex >= 0) {
            normalized = normalized.substring(fxrsIndex + "fxrs/".length());
        }
        normalized = normalized.replaceAll("[^a-z0-9/._-]", "_");
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        normalized = normalized.replace("..", "");
        if (normalized.isBlank()) {
            return "";
        }
        if (!normalized.endsWith(".zfx")) {
            normalized = normalized + ".zfx";
        }
        return (ContentIdentity.root()+"/fxrs/") + normalized;
    }

    private ArenaEffectDef loadEffectDef(String resourcePath) {
        ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), resourcePath);
        try {
            Optional<Resource> optResource = Minecraft.getInstance()
                    .getResourceManager()
                    .getResource(loc);
            if (optResource.isEmpty()) {
                LOGGER.warn("ArenaEffectManager: ZFX resource not found: {}", loc);
                return null;
            }
            try (InputStream stream = optResource.get().open()) {
                ArenaEffectDef def = ZfxParser.parse(stream, resourcePath);
                directAssetsByPath.put(resourcePath,ArenaEffectRenderer.prepareDirectAssets(def));
                LOGGER.debug("ArenaEffectManager: loaded ZFX {} emitters={} version={}",
                        loc, def.emitterCount(), def.version);
                return def;
            }
        } catch (Exception exc) {
            LOGGER.warn("ArenaEffectManager: failed to load ZFX {}", loc, exc);
            return null;
        }
    }

    // =========================================================================
    // Bone attachment
    // =========================================================================

    /**
     * Attach an existing effect to a named bone on an animated entity.
     * <p>
     * Once attached, the effect's world position is updated from the bone's live
     * world TM on every {@link #tick} call via {@link ArenaEffect#updateBoneTransform}.
     * <p>
     * The caller (typically {@link dev.capsulearena.client.renderer.UnitMeshRenderer})
     * must call {@link #updateBoneTransform(int, Vec3, float)} each render frame to
     * keep the bone position current.
     *
     * @param effectId   ID returned by {@link #createEffect}
     * @param binding    the entity's live {@link AnimationBinding}
     * @param boneName   bone name to attach to (case-insensitive)
     * @param modelScale renderer scale factor matching the entity's rendered scale
     * @param floorMinY  idle-pose floor Y offset matching the entity's rendered offset
     * @param entityPos  current entity world position
     * @param entityYaw  current entity yaw in degrees
     */
    public void attachEffect(int effectId, AnimationBinding binding, String boneName,
                             float modelScale, float floorMinY,
                             Vec3 entityPos, float entityYaw) {
        ArenaEffect effect = effectsById.get(effectId);
        if (effect == null) {
            LOGGER.warn("ArenaEffectManager: attachEffect called for unknown effectId {}", effectId);
            return;
        }
        boolean changed = effect.attachToBone(
                binding, boneName, modelScale, floorMinY, entityPos, entityYaw);
        if (changed) {
            attachmentBindCount++;
            LOGGER.debug("ArenaEffectManager: effect {} attached to bone '{}' on entity {}",
                    effectId, boneName, effect.entityId);
        } else {
            attachmentRefreshCount++;
        }
    }

    /**
     * Update the world-space transform for a bone-attached effect.
     * <p>
     * Call this each render frame for every bone-attached effect to keep the
     * particle spawn origin in sync with the animated skeleton.
     *
     * @param effectId  the effect to update
     * @param entityPos current entity world position
     * @param entityYaw current entity yaw in degrees
     */
    public void updateBoneTransform(int effectId, Vec3 entityPos, float entityYaw) {
        ArenaEffect effect = effectsById.get(effectId);
        if (effect != null) {
            effect.updateBoneTransform(entityPos, entityYaw);
        }
    }

    // =========================================================================
    // Effect destruction
    // =========================================================================

    /**
     * Immediately destroy and remove an effect by ID.
     * Particles are discarded without finishing their lifetime.
     *
     * @param effectId the effect to destroy
     */
    public void destroyEffect(int effectId) {
        ArenaEffect effect = effectsById.remove(effectId);
        if (effect == null) return;
        if (effect.entityId >= 0) {
            List<Integer> entityEffects = effectsByEntity.get(effect.entityId);
            if (entityEffects != null) {
                entityEffects.remove(Integer.valueOf(effectId));
                if (entityEffects.isEmpty()) {
                    effectsByEntity.remove(effect.entityId);
                }
            }
        }
        LOGGER.debug("ArenaEffectManager: destroyed effect {}", effectId);
    }

    /**
     * Gracefully stop an effect: no new particle spawns, existing particles
     * finish their remaining lifetime, then the effect is auto-removed.
     *
     * @param effectId the effect to stop
     */
    public void stopEffect(int effectId) {
        ArenaEffect effect = effectsById.get(effectId);
        if (effect != null) effect.stop();
    }

    /**
     * Remove all active effects associated with a given entity.
     * Called when an entity despawns or is unloaded.
     *
     * @param entityId Minecraft entity ID of the despawning entity
     */
    public void cleanup(int entityId) {
        List<Integer> ids = effectsByEntity.remove(entityId);
        if (ids == null) return;
        for (int id : ids) {
            effectsById.remove(id);
        }
        LOGGER.debug("ArenaEffectManager: cleaned up {} effect(s) for entity {}", ids.size(), entityId);
    }

    /**
     * Remove all active effects. Called on world unload or disconnect.
     */
    public void clearAll() {
        int count = effectsById.size();
        effectsById.clear();
        effectsByEntity.clear();
        invalidateDefinitions();
        createdEffectCount = 0;
        attachmentBindCount = 0;
        attachmentRefreshCount = 0;
        LOGGER.debug("ArenaEffectManager: cleared {} effect(s)", count);
    }

    /** Reset scenario-owned live state while retaining parsed immutable ZFX definitions. */
    public void resetTestRuntimeInstances() {
        if (!Boolean.getBoolean("capsulearena.tests.enabled")) {
            throw new IllegalStateException("test-only effect reset is disabled");
        }
        effectsById.clear();
        effectsByEntity.clear();
        nextEffectId.set(1);
        particleRandom.seed((int) Long.decode(System.getProperty(
                "capsulearena.sourceCrtSeed", "1")).longValue());
        createdEffectCount = 0;
        attachmentBindCount = 0;
        attachmentRefreshCount = 0;
        renderDiagCount = 0;
    }

    /** Stop owned effects without discarding their already-live particles. */
    public void stopAllForEntity(int entityId) {
        List<Integer> ids = effectsByEntity.get(entityId);
        if (ids == null) return;
        for (int id : List.copyOf(ids)) stopEffect(id);
    }

    // =========================================================================
    // Simulation tick
    // Called each client tick (20 Hz) or from RenderLevelStageEvent for smooth motion.
    // =========================================================================

    /**
     * Advance all active effects by {@code deltaSeconds}.
     * <p>
     * Effects that are finished (all autoDestroy emitters exhausted) are automatically
     * removed from the active set.
     * <p>
     * Single supplied TruthUpdate step for explicit simulation/tests. Production
     * world rendering uses {@link #advanceRenderFrame(float)} instead.
     *
     * @param deltaSeconds seconds since last tick
     */
    public void tick(float deltaSeconds) {
        advanceEffects(deltaSeconds, false);
    }

    /** Source CEffect queue order: finish each effect's substeps before the next effect. */
    public void advanceRenderFrame(float deltaSeconds) {
        var span = dev.capsulearena.showcase.ArenaShowcaseRecorder.beginRenderSpan("vfx-update", -1);
        try { advanceEffects(deltaSeconds, true); }
        finally { dev.capsulearena.showcase.ArenaShowcaseRecorder.endRenderSpan(span); }
    }

    /** One scene/world Push scope. Reset only authenticated parent-mediated
     * resources; independent world/projectile effects retain their own route. */
    public void beginSourceParentPushFrame(){
        for(var effect:effectsById.values())effect.beginSourceParentPushFrame();
    }

    private void advanceEffects(float deltaSeconds, boolean renderFrame) {
        Iterator<Map.Entry<Integer, ArenaEffect>> it = effectsById.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ArenaEffect> entry = it.next();
            ArenaEffect effect = entry.getValue();
            if (effect.isSourceModelParked()) continue;
            if (effect.hasSourceModelLogicalOwner()) {
                // Shared by ordinary and cinematic render entrypoints. A missing
                // model opportunity is NOT permission to restore legacy logical
                // time. The existing raw MC render delta is queue-only here;
                // it is not SourceWorldLogicalClock.renderPublicationBits.
                if (renderFrame) effect.advanceRenderQueue(deltaSeconds);
                else effect.tick(deltaSeconds);
            } else if (renderFrame) effect.advanceRenderFrame(deltaSeconds);
            else { effect.advanceSourceLogicalLifetime(deltaSeconds); effect.tick(deltaSeconds); }
            if (effect.isFinished()) {
                it.remove();
                // Remove from entity index
                if (effect.entityId >= 0) {
                    List<Integer> entityEffects = effectsByEntity.get(effect.entityId);
                    if (entityEffects != null) {
                        entityEffects.remove(Integer.valueOf(effect.effectId));
                        if (entityEffects.isEmpty()) {
                            effectsByEntity.remove(effect.entityId);
                        }
                    }
                }
                LOGGER.debug("ArenaEffectManager: auto-removed finished effect {} (src={}, stopped={}, particles={})",
                        effect.effectId, effect.def.sourcePath, effect.isStopped(), effect.activeParticleCount());
            }
        }
    }

    // =========================================================================
    // Render
    // =========================================================================

    /**
     * Render all active effects.
     * <p>
     * Delegates to {@link ArenaEffectRenderer#render}. Must be called from the
     * client render thread, typically from a {@code RenderLevelStageEvent}
     * at the {@code AFTER_PARTICLES} stage.
     *
     * @param buffers     buffer source (passed through to renderer)
     * @param camera      active camera for billboard orientation
     * @param partialTick interpolation factor [0..1]
     */
    private int renderDiagCount = 0;

    public void render(MultiBufferSource buffers, Camera camera, float partialTick) {
        var span = dev.capsulearena.showcase.ArenaShowcaseRecorder.beginRenderSpan("vfx-draw", -1);
        try { renderInternal(buffers, camera, partialTick); }
        finally { dev.capsulearena.showcase.ArenaShowcaseRecorder.endRenderSpan(span); }
    }

    private void renderInternal(MultiBufferSource buffers, Camera camera, float partialTick) {
        if (effectsById.isEmpty()) return;

        renderDiagCount++;
        if (LOGGER.isDebugEnabled() && (renderDiagCount <= 3 || renderDiagCount % 100 == 0)) {
            LOGGER.debug("ArenaEffectManager.render(): effects={} particles={} frame={}",
                    effectsById.size(), totalParticleCount(), renderDiagCount);
        }

        Collection<ArenaEffect> snapshot = effectsById.values();
        ArenaEffectRenderer.render(snapshot, camera, partialTick);
    }

    // =========================================================================
    // Accessors / diagnostics
    // =========================================================================

    /** Number of currently active effects. */
    public int activeEffectCount() {
        return effectsById.size();
    }

    /** Total live particles across all active effects. */
    public int totalParticleCount() {
        int total = 0;
        for (ArenaEffect e : effectsById.values()) total += e.activeParticleCount();
        return total;
    }

    /** Live particles currently eligible for a draw submission for one entity. */
    public int renderableParticleCountForEntity(int entityId) {
        int total = 0;
        List<Integer> ids = effectsByEntity.get(entityId);
        if (ids == null) return 0;
        for (int id : ids) {
            ArenaEffect effect = effectsById.get(id);
            if (effect != null && effect.isRenderEnabled()) {
                total += effect.activeParticleCount();
            }
        }
        return total;
    }

    /** Simulating particles suppressed only by source node/weapon visibility. */
    public int hiddenParticleCountForEntity(int entityId) {
        int total = 0;
        List<Integer> ids = effectsByEntity.get(entityId);
        if (ids == null) return 0;
        for (int id : ids) {
            ArenaEffect effect = effectsById.get(id);
            if (effect != null && !effect.isRenderEnabled()) {
                total += effect.activeParticleCount();
            }
        }
        return total;
    }

    /**
     * Get an active effect by ID, or {@code null} if it does not exist or has finished.
     *
     * @param effectId the effect ID
     * @return the effect, or null
     */
    public ArenaEffect getEffect(int effectId) {
        return effectsById.get(effectId);
    }

    /**
     * Get all effect IDs currently attached to a given entity.
     * Returns an empty list if the entity has no effects.
     *
     * @param entityId Minecraft entity ID
     * @return unmodifiable snapshot of effect IDs for this entity
     */
    public List<Integer> getEffectsForEntity(int entityId) {
        List<Integer> ids = effectsByEntity.get(entityId);
        return (ids != null) ? List.copyOf(ids) : List.of();
    }

    public long createdEffectCount() { return createdEffectCount; }
    public long attachmentBindCount() { return attachmentBindCount; }
    public long attachmentRefreshCount() { return attachmentRefreshCount; }
}
