package dev.capsulearena.client.animation;

import dev.capsulearena.format.ZoaAniFile;

/**
 * Legacy compatibility wrapper around the new animation system.
 * <p>
 * The actual animation processing is now handled by:
 * <ul>
 *   <li>{@link AnimationClip} -- processed, immutable animation data</li>
 *   <li>{@link AnimationBinding} -- per-(animation, model) binding</li>
 *   <li>{@link SkeletonPose} -- runtime pose computation</li>
 *   <li>{@link AnimationMixer} -- crossfade and playback management</li>
 * </ul>
 * <p>
 * This class exists only to maintain the public constructor signature
 * used by {@link ArenaAnimationManager}. New code should use
 * {@link AnimationClip} directly.
 *
 * @deprecated Use {@link AnimationClip} instead. This wrapper will be removed
 *             in a future version.
 */
@Deprecated
public final class ArenaAnimation {

    private final AnimationClip clip;

    /**
     * Create a processed animation from a parsed .ani file.
     * Delegates all processing to {@link AnimationClip}.
     *
     * @param aniFile the parsed animation
     */
    public ArenaAnimation(ZoaAniFile aniFile) {
        this.clip = new AnimationClip(aniFile);
    }

    /**
     * Get the underlying {@link AnimationClip}.
     */
    public AnimationClip getClip() {
        return clip;
    }

    /** Total frame count of the animation (last frame index). */
    public int getNumFrames() {
        return clip.getNumFrames();
    }

    /**
     * Check if this animation has data for a given bone (case-insensitive).
     */
    public boolean hasBone(String boneName) {
        return clip.hasBone(boneName);
    }
}
