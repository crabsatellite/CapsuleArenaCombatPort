package dev.capsulearena.animation.obs;

import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.animation.AnimationClip;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Links an {@link AnimationClip} (a parsed {@code .ani} file) to its
 * {@link ObsAnimationData} (per-action OBS event data from the {@code .mod} Kudiz
 * section).
 * <p>
 * Not all animations have OBS events — static prop models and simple move cycles
 * often carry no {@code CFrameEventSys} data. The {@link #obsData} field is
 * {@code null} in those cases and callers must null-check before dispatching.
 * <p>
 * Bindings are created and cached by
 * {@link #getOrCreate(ResourceLocation, ObsDataStore, String)} and kept for the
 * lifetime of the mod session. The cache is keyed by the
 * {@link ResourceLocation} of the {@code .ani} asset, which uniquely identifies
 * one {@link AnimationClip}.
 *
 * <h2>Usage pattern</h2>
 * <pre>
 * // On animation start, resolve the binding:
 * ObsAnimationBinding binding = ObsAnimationBinding.getOrCreate(
 *         animLoc, obsStore, actionName);
 *
 * // On each tick, fire events:
 * ObsEventProcessor.INSTANCE.processFrame(
 *         entity, binding.getObsData(), obsStore, currentFrame, prevFrame);
 * </pre>
 *
 * <p>Source context: {@code CModelObsCommon+0x40} maps action names to
 * {@code CFrameEventSys*} instances; this class is the Java analogue of that map
 * entry paired with its corresponding animation file reference.
 */
public final class ObsAnimationBinding {

    // =========================================================================
    // Static cache
    // =========================================================================

    /**
     * Cache of all resolved bindings, keyed by the {@link ResourceLocation} of the
     * {@code .ani} asset (e.g. {@code <namespace>:anrs/2937}).
     * <p>
     * Thread-safe: may be populated from the resource reload thread and read from
     * the render thread. {@link ConcurrentHashMap} provides the necessary visibility
     * guarantee without locking on reads.
     */
    private record Key(ResourceLocation animation,ObsDataStore store,String action) {}
    private static final Map<Key, ObsAnimationBinding> CACHE =
            new ConcurrentHashMap<>();

    // =========================================================================
    // Instance fields
    // =========================================================================

    /**
     * The {@link ResourceLocation} identifying the {@code .ani} asset this binding
     * is associated with, e.g. {@code <namespace>:anrs/2937}.
     * Used as the cache key and for diagnostic logging.
     */
    private final ResourceLocation animLoc;

    /**
     * The action name key used in {@code CModelObs::ChangeAni()} to select this
     * animation, e.g. {@code "atk01_dash01"} or {@code "wait_01"}.
     * Stored for correlation when multiple action names share one {@code .ani} file.
     */
    private final String actionName;

    /**
     * The OBS event data for this animation action.
     * {@code null} if the action has no {@code CFrameEventSys} data (no events).
     * Callers must null-check before passing to {@link ObsEventProcessor}.
     */
    private final ObsAnimationData obsData;

    // =========================================================================
    // Constructor (private — use getOrCreate)
    // =========================================================================

    private ObsAnimationBinding(ResourceLocation animLoc, String actionName,
                                 ObsAnimationData obsData) {
        this.animLoc    = animLoc;
        this.actionName = actionName;
        this.obsData    = obsData; // nullable
    }

    // =========================================================================
    // Factory / cache
    // =========================================================================

    /**
     * Retrieve a cached binding or create a new one.
     * <p>
     * Looks up the {@link ObsAnimationData} for {@code actionName} in
     * {@code store.getAnimations()}, then associates it with the given
     * {@link ResourceLocation}. The result is cached so repeated calls for the
     * same {@code animLoc} return the same instance without re-resolving.
     *
     * @param animLoc    resource location of the {@code .ani} asset
     *                   (e.g. {@code <namespace>:anrs/2937})
     * @param store      the {@link ObsDataStore} for the model that owns this animation
     * @param actionName the action name key in the Kudiz animation entry table
     *                   (e.g. {@code "atk01_dash01"}, {@code "Global_Script"})
     * @return the binding (cached or newly created); never {@code null}
     */
    public static ObsAnimationBinding getOrCreate(ResourceLocation animLoc,
                                                   ObsDataStore store,
                                                   String actionName) {
        Key key=new Key(animLoc,store,actionName);
        return CACHE.computeIfAbsent(key, unused -> {
            ObsAnimationData obsData = store != null ? store.getAnimation(actionName) : null;
            return new ObsAnimationBinding(animLoc, actionName, obsData);
        });
    }

    /**
     * Remove a specific binding from the cache, e.g. when a resource pack is
     * reloaded and the underlying {@link ObsDataStore} is invalidated.
     *
     * @param animLoc resource location to evict
     */
    public static void invalidate(ResourceLocation animLoc) {
        CACHE.keySet().removeIf(key->key.animation().equals(animLoc));
    }

    /**
     * Clear the entire binding cache. Call on resource pack reload to force
     * all bindings to be re-resolved against the new {@link ObsDataStore} data.
     */
    public static void invalidateAll() {
        CACHE.clear();
    }

    /**
     * Returns an unmodifiable view of the current cache contents.
     * Intended for diagnostics and debug commands only.
     */
    public static Map<String, ObsAnimationBinding> getCacheView() {
        Map<String,ObsAnimationBinding> result=new java.util.LinkedHashMap<>();
        CACHE.forEach((key,value)->result.put(key.animation()+"\u0000"+key.action()+"\u0000"+System.identityHashCode(key.store()),value));
        return Collections.unmodifiableMap(result);
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * The {@link ResourceLocation} of the {@code .ani} asset this binding covers.
     * e.g. {@code <namespace>:anrs/2937}.
     */
    public ResourceLocation getAnimLoc() {
        return animLoc;
    }

    /**
     * The action name key this binding was resolved for, as stored in the Kudiz
     * animation entry table (e.g. {@code "atk01_dash01"}).
     */
    public String getActionName() {
        return actionName;
    }

    /**
     * The resolved {@link ObsAnimationData} for this action, or {@code null} if
     * the action carries no OBS events.
     * <p>
     * Callers must null-check before passing to
     * {@link ObsEventProcessor#processFrame}.
     */
    public ObsAnimationData getObsData() {
        return obsData;
    }

    /**
     * Returns {@code true} if this binding has associated OBS event data.
     * Equivalent to {@code getObsData() != null}.
     */
    public boolean hasEvents() {
        return obsData != null;
    }

    /**
     * Returns {@code true} if this binding's OBS data contains at least one
     * effect attachment event (ATTACH_EFFECT or ATTACH_EFFECT_FORCED).
     * Returns {@code false} if {@link #obsData} is null.
     */
    public boolean hasEffectEvents() {
        return obsData != null && obsData.hasEffectEvents();
    }

    // =========================================================================
    // Object overrides
    // =========================================================================

    @Override
    public String toString() {
        return String.format("ObsAnimationBinding{loc=%s action='%s' hasEvents=%b}",
                animLoc, actionName, hasEvents());
    }
}
