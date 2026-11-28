package dev.capsulearena.client.animation;

/**
 * Manages animation playback and crossfading for a single entity, matching the
 * CModelObs 3-slot animation system from the original engine.
 * <p>
 * CModelObs layout (from decompiled zoa_obs.dll):
 * <ul>
 *   <li>+0x3B4: Primary slot (full body or lower body)</li>
 *   <li>+0x3E0: Secondary slot (upper body overlay)</li>
 *   <li>+0x40C: Tertiary slot (additive layer)</li>
 * </ul>
 * Each slot has: animIndex, startTick, playRate, blendTime, eModelAnimPart.
 * <p>
 * When the primary slot changes, dependent slots (secondary) are cleared,
 * matching CModelObs::ChangeAni behavior at 0x10007770.
 */
public final class AnimationMixer {

    /** original default blend time: 0.1 seconds (hex 0x3dcccccd). ~3 frames at 30fps. */
    private static final float DEFAULT_TRANSITION_DURATION = 0.1f;

    // =========================================================================
    // Body part classification for animation masking
    // =========================================================================

    /**
     * Body part mask matching CModelObs eModelAnimPart values.
     * Determines which bones a given animation slot controls.
     */
    public enum AnimPartMask {
        /** All bones (eModelAnimPart=0). */
        FULL_BODY(0),
        /** Spine and above: shoulders, arms, head (eModelAnimPart=1). */
        UPPER_BODY(1),
        /** Hips and below: legs, feet (eModelAnimPart=2). */
        LOWER_BODY(2),
        /** Forced/override — tertiary slot priority (eModelAnimPart=3). */
        FORCED(3);

        final int id;

        AnimPartMask(int id) {
            this.id = id;
        }

        /** Get the engine eModelAnimPart integer value. */
        public int getId() {
            return id;
        }
    }

    // =========================================================================
    // 3 animation slots matching CModelObs layout
    // =========================================================================

    // Active states per slot
    private final AnimationState slotPrimary = new AnimationState();     // +0x3B4
    private final AnimationState slotSecondary = new AnimationState();   // +0x3E0
    private final AnimationState slotTertiary = new AnimationState();    // +0x40C

    // Outgoing states for crossfade (one per slot)
    private final AnimationState outgoingPrimary = new AnimationState();
    private final AnimationState outgoingSecondary = new AnimationState();
    private final AnimationState outgoingTertiary = new AnimationState();

    // Blend progress per slot [0..1], 1.0 = fully transitioned to new state
    private float blendProgressPrimary = 1.0f;
    private float blendProgressSecondary = 1.0f;
    private float blendProgressTertiary = 1.0f;

    // Transition duration per slot (seconds)
    private float transitionDurPrimary = DEFAULT_TRANSITION_DURATION;
    private float transitionDurSecondary = DEFAULT_TRANSITION_DURATION;
    private float transitionDurTertiary = DEFAULT_TRANSITION_DURATION;

    // Whether each slot is in a crossfade transition
    private boolean inTransitionPrimary;
    private boolean inTransitionSecondary;
    private boolean inTransitionTertiary;

    // Body part assignment per slot
    private AnimPartMask primaryMask = AnimPartMask.FULL_BODY;
    private AnimPartMask secondaryMask = AnimPartMask.UPPER_BODY;
    private AnimPartMask tertiaryMask = AnimPartMask.FORCED;

    // Pose buffers for blending (lazily allocated)
    private SkeletonPose poseBufferA;
    private SkeletonPose poseBufferB;
    private SkeletonPose poseBufferC;

    // =========================================================================
    // Public API -- backward compatible play() methods
    // =========================================================================

    /**
     * Switch to a new animation with crossfade on the primary (full body) slot.
     * This is the backward-compatible entry point; delegates to
     * {@link #playOnSlot(int, AnimationClip, boolean, float, float, AnimPartMask)}.
     *
     * @param clip         new animation clip
     * @param looping      whether the new animation loops
     * @param speed        playback speed
     * @param fadeDuration crossfade duration in seconds (0 = instant)
     */
    public void play(AnimationClip clip, boolean looping, float speed, float fadeDuration) {
        playOnSlot(0, clip, looping, speed, fadeDuration, AnimPartMask.FULL_BODY);
    }

    /**
     * Instant switch to a new animation on the primary slot (no crossfade).
     */
    public void playImmediate(AnimationClip clip, boolean looping, float speed) {
        playOnSlot(0, clip, looping, speed, 0.0f, AnimPartMask.FULL_BODY);
    }

    // =========================================================================
    // 3-slot API
    // =========================================================================

    /**
     * Play an animation on a specific slot with crossfade and body-part masking.
     * <p>
     * Matches CModelObs::ChangeAni behavior:
     * <ul>
     *   <li>Slot 0 (primary): main body animation. When changed, clears the
     *       secondary slot (original behavior: primary clears dependent slots).</li>
     *   <li>Slot 1 (secondary): upper body overlay.</li>
     *   <li>Slot 2 (tertiary): additive layer.</li>
     * </ul>
     *
     * @param slot         0=primary, 1=secondary, 2=tertiary
     * @param clip         the animation clip
     * @param looping      whether to loop
     * @param speed        playback speed
     * @param fadeDuration crossfade duration in seconds (0 = instant)
     * @param mask         body part mask for this slot
     */
    public void playOnSlot(int slot, AnimationClip clip, boolean looping, float speed,
                           float fadeDuration, AnimPartMask mask) {
        switch (slot) {
            case 0:
                startTransition(slotPrimary, outgoingPrimary, clip, looping, speed, fadeDuration);
                blendProgressPrimary = (fadeDuration <= 0.0f || !outgoingPrimary.isActive()) ? 1.0f : 0.0f;
                transitionDurPrimary = Math.max(fadeDuration, 0.001f);
                inTransitionPrimary = blendProgressPrimary < 1.0f;
                primaryMask = mask;
                // original behavior: when primary changes, clear secondary slot
                clearSlot(1);
                break;
            case 1:
                startTransition(slotSecondary, outgoingSecondary, clip, looping, speed, fadeDuration);
                blendProgressSecondary = (fadeDuration <= 0.0f || !outgoingSecondary.isActive()) ? 1.0f : 0.0f;
                transitionDurSecondary = Math.max(fadeDuration, 0.001f);
                inTransitionSecondary = blendProgressSecondary < 1.0f;
                secondaryMask = mask;
                // UNCONFIRMED: secondary change may cascade to clear tertiary slot.
                // R4 review cited CModelObs offsets for this behavior, but R6 review
                // found no direct evidence in the decompiled source. Kept as defensive
                // behavior — removing this line is safe if decompile confirms no cascade.
                clearSlot(2);
                break;
            case 2:
                startTransition(slotTertiary, outgoingTertiary, clip, looping, speed, fadeDuration);
                blendProgressTertiary = (fadeDuration <= 0.0f || !outgoingTertiary.isActive()) ? 1.0f : 0.0f;
                transitionDurTertiary = Math.max(fadeDuration, 0.001f);
                inTransitionTertiary = blendProgressTertiary < 1.0f;
                tertiaryMask = mask;
                break;
            default:
                throw new IllegalArgumentException("Invalid animation slot: " + slot + " (must be 0-2)");
        }
    }

    /**
     * Clear a specific animation slot, stopping its animation immediately.
     *
     * @param slot 0=primary, 1=secondary, 2=tertiary
     */
    public void clearSlot(int slot) {
        switch (slot) {
            case 0:
                slotPrimary.play(null, false, 1.0f);
                outgoingPrimary.play(null, false, 1.0f);
                inTransitionPrimary = false;
                blendProgressPrimary = 1.0f;
                break;
            case 1:
                slotSecondary.play(null, false, 1.0f);
                outgoingSecondary.play(null, false, 1.0f);
                inTransitionSecondary = false;
                blendProgressSecondary = 1.0f;
                break;
            case 2:
                slotTertiary.play(null, false, 1.0f);
                outgoingTertiary.play(null, false, 1.0f);
                inTransitionTertiary = false;
                blendProgressTertiary = 1.0f;
                break;
            default:
                break;
        }
    }

    // =========================================================================
    // Update
    // =========================================================================

    /**
     * Update playback by the given time delta (in MC ticks, fractional).
     * Advances all 3 slots and their blend timers.
     */
    public void update(float deltaTicks) {
        float deltaSeconds = deltaTicks / AnimationState.MC_TPS;

        // Update primary slot
        slotPrimary.update(deltaTicks);
        if (inTransitionPrimary) {
            outgoingPrimary.update(deltaTicks);
            blendProgressPrimary += deltaSeconds / transitionDurPrimary;
            if (blendProgressPrimary >= 1.0f) {
                blendProgressPrimary = 1.0f;
                inTransitionPrimary = false;
                outgoingPrimary.play(null, false, 1.0f);
            }
            slotPrimary.setWeight(blendProgressPrimary);
            outgoingPrimary.setWeight(1.0f - blendProgressPrimary);
        } else {
            slotPrimary.setWeight(1.0f);
        }

        // Update secondary slot
        if (slotSecondary.isActive()) {
            slotSecondary.update(deltaTicks);
            if (inTransitionSecondary) {
                outgoingSecondary.update(deltaTicks);
                blendProgressSecondary += deltaSeconds / transitionDurSecondary;
                if (blendProgressSecondary >= 1.0f) {
                    blendProgressSecondary = 1.0f;
                    inTransitionSecondary = false;
                    outgoingSecondary.play(null, false, 1.0f);
                }
                slotSecondary.setWeight(blendProgressSecondary);
                outgoingSecondary.setWeight(1.0f - blendProgressSecondary);
            } else {
                slotSecondary.setWeight(1.0f);
            }
        }

        // Update tertiary slot
        if (slotTertiary.isActive()) {
            slotTertiary.update(deltaTicks);
            if (inTransitionTertiary) {
                outgoingTertiary.update(deltaTicks);
                blendProgressTertiary += deltaSeconds / transitionDurTertiary;
                if (blendProgressTertiary >= 1.0f) {
                    blendProgressTertiary = 1.0f;
                    inTransitionTertiary = false;
                    outgoingTertiary.play(null, false, 1.0f);
                }
                slotTertiary.setWeight(blendProgressTertiary);
                outgoingTertiary.setWeight(1.0f - blendProgressTertiary);
            } else {
                slotTertiary.setWeight(1.0f);
            }
        }
    }

    // =========================================================================
    // Pose sampling
    // =========================================================================

    /**
     * Sample the current blended pose into the provided SkeletonPose.
     * <p>
     * Applies all 3 slots with body-part masking:
     * <ol>
     *   <li>Apply primary to all bones (or masked subset)</li>
     *   <li>Override with secondary for upper body bones</li>
     *   <li>Blend/add tertiary for its masked bones</li>
     * </ol>
     *
     * @param pose output skeleton pose
     */
    public void sample(SkeletonPose pose) {
        AnimationClip primaryClip = slotPrimary.getClip();
        if (primaryClip == null) return;

        int maxBones = primaryClip.getBoneCount();

        // --- Sample primary slot (with crossfade if transitioning) ---
        // original: when tertiary is active, primary controls only lower body (eModelAnimPart=2)
        boolean tertiaryActive = slotTertiary.isActive() && slotTertiary.getClip() != null;
        if (tertiaryActive) {
            // Tertiary is active — primary must only write lower body bones.
            // Sample primary into temp buffer, then selectively copy lower-body bones.
            ensurePoseBuffer(maxBones);
            sampleSlotIntoPose(poseBufferA, slotPrimary, outgoingPrimary, inTransitionPrimary,
                    blendProgressPrimary, maxBones);
            String[] boneNames = primaryClip.getBoneNames();
            for (int b = 0; b < maxBones; b++) {
                if (b < boneNames.length && isBoneInMask(boneNames[b], AnimPartMask.LOWER_BODY)) {
                    System.arraycopy(poseBufferA.getLocalTM(b), 0, pose.getLocalTM(b), 0, 16);
                }
            }
            pose.propagateHierarchy(primaryClip.getParentIndex(), maxBones);
        } else {
            // No tertiary — primary writes all bones directly.
            sampleSlotIntoPose(pose, slotPrimary, outgoingPrimary, inTransitionPrimary,
                    blendProgressPrimary, maxBones);
        }

        // --- Overlay secondary slot (upper body) ---
        if (slotSecondary.isActive() && slotSecondary.getClip() != null) {
            AnimationClip secClip = slotSecondary.getClip();
            int secBones = Math.min(secClip.getBoneCount(), pose.getBoneCount());
            ensurePoseBuffer(secBones);

            // Sample secondary into a temp buffer
            sampleSlotIntoPose(poseBufferA, slotSecondary, outgoingSecondary,
                    inTransitionSecondary, blendProgressSecondary, secBones);

            // Override only the bones matching the secondary mask
            String[] boneNames = secClip.getBoneNames();
            int[] parents = secClip.getParentIndex();
            int blendBones = Math.min(secBones, pose.getBoneCount());
            for (int b = 0; b < blendBones; b++) {
                if (b < boneNames.length && isBoneInMask(boneNames[b], secondaryMask)) {
                    System.arraycopy(poseBufferA.getLocalTM(b), 0, pose.getLocalTM(b), 0, 16);
                }
            }
            // Re-propagate hierarchy after overriding local TMs
            pose.propagateHierarchy(parents, blendBones);
        }

        // --- Overlay tertiary slot (additive) ---
        if (slotTertiary.isActive() && slotTertiary.getClip() != null) {
            AnimationClip terClip = slotTertiary.getClip();
            int terBones = Math.min(terClip.getBoneCount(), pose.getBoneCount());
            ensurePoseBuffer(terBones);

            // Sample tertiary into a temp buffer
            sampleSlotIntoPose(poseBufferA, slotTertiary, outgoingTertiary,
                    inTransitionTertiary, blendProgressTertiary, terBones);

            // Override only the bones matching the tertiary mask
            String[] boneNames = terClip.getBoneNames();
            int[] parents = terClip.getParentIndex();
            int blendBones = Math.min(terBones, pose.getBoneCount());
            for (int b = 0; b < blendBones; b++) {
                if (b < boneNames.length && isBoneInMask(boneNames[b], tertiaryMask)) {
                    System.arraycopy(poseBufferA.getLocalTM(b), 0, pose.getLocalTM(b), 0, 16);
                }
            }
            // Re-propagate hierarchy after overriding local TMs
            pose.propagateHierarchy(parents, blendBones);
        }
    }

    /**
     * Sample a single slot (with optional crossfade from its outgoing state) into a pose.
     */
    private void sampleSlotIntoPose(SkeletonPose targetPose,
                                    AnimationState active, AnimationState outgoing,
                                    boolean inTransition, float blendProgress,
                                    int maxBones) {
        AnimationClip activeClip = active.getClip();
        if (activeClip == null) return;

        if (inTransition && outgoing.isActive() && outgoing.getClip() != null) {
            AnimationClip outClip = outgoing.getClip();
            int boneCount = Math.max(activeClip.getBoneCount(), outClip.getBoneCount());
            ensurePoseBufferBC(boneCount);

            poseBufferB.computeFromClip(activeClip, active.getCurrentFrame());
            poseBufferC.computeFromClip(outClip, outgoing.getCurrentFrame());

            // Blend: lerp(outgoing, active, blendProgress)
            targetPose.blendFromByBoneName(poseBufferC,outClip,poseBufferB,blendProgress,activeClip);
        } else {
            targetPose.computeFromClip(activeClip, active.getCurrentFrame());
        }
    }

    // =========================================================================
    // Bone classification for body-part masking
    // =========================================================================

    /**
     * Check if a bone belongs to the given body-part mask.
     * <p>
     * Classification based on bone naming conventions in the original .ani files:
     * <ul>
     *   <li><b>Upper body</b>: Spine, Chest, Shoulder, Arm, Hand, Head, Neck,
     *       Finger, Clavicle</li>
     *   <li><b>Lower body</b>: Hip, Leg, Knee, Foot, Toe, Thigh</li>
     *   <li><b>Full body</b>: matches everything</li>
     *   <li><b>Additive</b>: matches everything (additive layer applies to all)</li>
     * </ul>
     * Bones that don't match any upper/lower keyword are treated as full-body
     * (controlled by primary slot only).
     *
     * @param boneName the bone's name from the .ani file
     * @param mask     the body-part mask to check against
     * @return true if this bone should be affected by the given mask
     */
    static boolean isBoneInMask(String boneName, AnimPartMask mask) {
        if (mask == AnimPartMask.FULL_BODY || mask == AnimPartMask.FORCED) {
            return true;
        }

        BodyPart part = classifyBone(boneName);

        if (mask == AnimPartMask.UPPER_BODY) {
            // Upper body mask: affect upper body bones and unclassified bones
            return part == BodyPart.UPPER || part == BodyPart.UNCLASSIFIED;
        }
        if (mask == AnimPartMask.LOWER_BODY) {
            // Lower body mask: only affect lower body bones
            return part == BodyPart.LOWER;
        }
        return true;
    }

    /** Internal body part classification result. */
    private enum BodyPart {
        UPPER, LOWER, UNCLASSIFIED
    }

    /** Upper body keyword fragments (case-insensitive). */
    private static final String[] UPPER_BODY_KEYWORDS = {
            "spine", "chest", "shoulder", "arm", "hand", "head",
            "neck", "finger", "clavicle"
    };

    /** Lower body keyword fragments (case-insensitive). */
    private static final String[] LOWER_BODY_KEYWORDS = {
            "hip", "leg", "knee", "foot", "toe", "thigh"
    };

    /**
     * Classify a bone into upper body, lower body, or unclassified.
     */
    static BodyPart classifyBone(String boneName) {
        String lower = boneName.toLowerCase(java.util.Locale.ROOT);
        for (String kw : UPPER_BODY_KEYWORDS) {
            if (lower.contains(kw)) return BodyPart.UPPER;
        }
        for (String kw : LOWER_BODY_KEYWORDS) {
            if (lower.contains(kw)) return BodyPart.LOWER;
        }
        return BodyPart.UNCLASSIFIED;
    }

    // =========================================================================
    // Internal helpers
    // =========================================================================

    /**
     * Move the current active state to outgoing and start the new animation.
     */
    private void startTransition(AnimationState active, AnimationState outgoing,
                                 AnimationClip clip, boolean looping, float speed,
                                 float fadeDuration) {
        if (fadeDuration <= 0.0f || !active.isActive()) {
            // Instant switch -- no crossfade
            active.play(clip, looping, speed);
            outgoing.play(null, false, 1.0f);
            return;
        }

        // Transfer current active state to outgoing (preserve playback position)
        float currentFrame = active.getCurrentFrame();
        outgoing.play(active.getClip(), active.isLooping(), active.getSpeed());
        if (active.getClip() != null && active.getClip().getFrameCount() > 0) {
            float timeForFrame = currentFrame / (AnimationState.SOURCE_FPS * active.getSpeed());
            outgoing.update(timeForFrame * AnimationState.MC_TPS);
        }

        // Start new active state
        active.play(clip, looping, speed);
    }

    /**
     * Ensure pose buffer A is allocated with sufficient bone count.
     */
    private void ensurePoseBuffer(int boneCount) {
        if (poseBufferA == null || poseBufferA.getBoneCount() < boneCount) {
            poseBufferA = new SkeletonPose(boneCount);
        }
    }

    /**
     * Ensure pose buffers B and C are allocated with sufficient bone count.
     */
    private void ensurePoseBufferBC(int boneCount) {
        if (poseBufferB == null || poseBufferB.getBoneCount() < boneCount) {
            poseBufferB = new SkeletonPose(boneCount);
        }
        if (poseBufferC == null || poseBufferC.getBoneCount() < boneCount) {
            poseBufferC = new SkeletonPose(boneCount);
        }
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /** Get the primary animation state (slot 0). */
    public AnimationState getPrimary() {
        return slotPrimary;
    }

    /** Get the secondary animation state (slot 1). */
    public AnimationState getSecondary() {
        return slotSecondary;
    }

    /** Get the tertiary animation state (slot 2). */
    public AnimationState getTertiary() {
        return slotTertiary;
    }

    /** Get the outgoing animation state for primary (may have null clip if not in transition). */
    public AnimationState getOutgoing() {
        return outgoingPrimary;
    }

    /** Get the animation state for a specific slot. */
    public AnimationState getSlot(int slot) {
        switch (slot) {
            case 0: return slotPrimary;
            case 1: return slotSecondary;
            case 2: return slotTertiary;
            default: throw new IllegalArgumentException("Invalid slot: " + slot);
        }
    }

    /** Get the body-part mask for a specific slot. */
    public AnimPartMask getSlotMask(int slot) {
        switch (slot) {
            case 0: return primaryMask;
            case 1: return secondaryMask;
            case 2: return tertiaryMask;
            default: throw new IllegalArgumentException("Invalid slot: " + slot);
        }
    }

    /** Check if the primary animation has finished. */
    public boolean isFinished() {
        return slotPrimary.isFinished();
    }

    /** Check if the primary slot is currently in a crossfade transition. */
    public boolean isTransitioning() {
        return inTransitionPrimary;
    }

    /** Get the default transition duration in seconds (0.1s = original default). */
    public static float getDefaultTransitionDuration() {
        return DEFAULT_TRANSITION_DURATION;
    }
}
