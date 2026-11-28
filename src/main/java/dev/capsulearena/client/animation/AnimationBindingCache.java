package dev.capsulearena.client.animation;

import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.model.BakedArenaModel;

import java.util.HashMap;
import java.util.Map;

/**
 * Caches {@link AnimationBinding} instances keyed by (animationLoc, modelLoc) pairs.
 * <p>
 * This ensures the same animation bound to different models produces separate
 * bindings, fixing the multi-model shared binding bug.
 */
public final class AnimationBindingCache {

    // Key: "animLoc|modelLoc"
    private static final Map<String, AnimationBinding> CACHE = new HashMap<>();

    private AnimationBindingCache() {}

    /**
     * Get or create a binding for the given animation + model pair.
     *
     * @param clip     the animation clip
     * @param model    the baked model
     * @param animLoc  resource location of the animation (for cache key)
     * @param modelLoc resource location of the model (for cache key)
     * @return the cached or newly created binding
     */
    public static AnimationBinding getBinding(
            AnimationClip clip, BakedArenaModel model,
            ResourceLocation animLoc, ResourceLocation modelLoc) {
        String key = animLoc.toString() + "|" + modelLoc.toString();
        AnimationBinding existing = CACHE.get(key);
        if (existing != null && existing.getClip() == clip && existing.getModel() == model) {
            return existing;
        }
        // Cache miss or stale entry (clip/model objects changed after resource reload)
        AnimationBinding binding = new AnimationBinding(clip, model);
        CACHE.put(key, binding);
        return binding;
    }

    /**
     * Clear all cached bindings. Call on resource reload.
     */
    public static void clearCache() {
        CACHE.clear();
    }
}
