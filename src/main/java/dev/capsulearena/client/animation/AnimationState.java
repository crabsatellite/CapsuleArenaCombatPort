package dev.capsulearena.client.animation;

import java.util.List;

/**
 * Tracks the playback state of a single animation for a single entity.
 * Manages time progression, looping, speed control, and blend weight.
 * <p>
 * This is a mutable runtime class -- one per active animation slot per entity.
 */
public final class AnimationState {

    // ---- Constants ----
    public static final float SOURCE_FPS = 30.0f;
    public static final float MC_TPS = 20.0f;
    public static final float FRAME_RATE_RATIO = SOURCE_FPS / MC_TPS;

    // ---- Configuration ----
    private AnimationClip clip;       // The animation being played (null = none)
    private boolean looping;          // true = loop, false = clamp at last frame
    private float speed;              // Playback speed multiplier (1.0 = normal)
    private float weight;             // Blend weight [0, 1] (for AnimationMixer)

    // ---- Playback state ----
    private float currentFrame;       // Integrated source frame; speed changes are not retroactive
    private boolean finished;         // True if one-shot animation has reached the end
    private List<SpeedSegment> speedSchedule = List.of();

    /** Internal live-model parking, not a public pose seek or a fresh play. */
    public record Snapshot(AnimationClip clip, boolean looping, float speed, float weight,
            float currentFrame, boolean finished, List<SpeedSegment> speedSchedule) {
        public Snapshot { speedSchedule=List.copyOf(speedSchedule); }
    }
    public Snapshot snapshot() {
        return new Snapshot(clip,looping,speed,weight,currentFrame,finished,speedSchedule);
    }
    public void restore(Snapshot value) {
        if(value==null)throw new IllegalArgumentException("live animation state required");
        clip=value.clip();looping=value.looping();speed=value.speed();weight=value.weight();
        currentFrame=value.currentFrame();finished=value.finished();speedSchedule=value.speedSchedule();
    }

    /** Literal half-open source frame interval and its absolute playback rate. */
    public record SpeedSegment(float firstFrame, float endFrameExclusive, float speed) {
        public SpeedSegment {
            if (!Float.isFinite(firstFrame) || !Float.isFinite(endFrameExclusive)
                    || firstFrame < 0.0f || endFrameExclusive <= firstFrame
                    || !Float.isFinite(speed) || speed <= 0.0f) {
                throw new IllegalArgumentException("invalid animation speed segment");
            }
        }
    }

    // =========================================================================
    // Constructor
    // =========================================================================

    public AnimationState() {
        this.speed = 1.0f;
        this.weight = 1.0f;
    }

    // =========================================================================
    // Configuration
    // =========================================================================

    /**
     * Start playing a new animation clip. Resets time to 0.
     *
     * @param clip    the animation clip to play (null to clear)
     * @param looping whether to loop the animation
     * @param speed   playback speed multiplier
     */
    public void play(AnimationClip clip, boolean looping, float speed) {
        this.clip = clip;
        this.looping = looping;
        this.speed = speed;
        this.currentFrame = 0.0f;
        this.finished = false;
        this.weight = 1.0f;
        this.speedSchedule = List.of();
    }

    /**
     * Set blend weight (used by AnimationMixer).
     */
    public void setWeight(float weight) {
        this.weight = weight;
    }

    /**
     * Set playback speed.
     */
    public void setSpeed(float speed) {
        this.speed = speed;
    }

    /** BF27B0 same-index control1 changes only loop/rate; no seek, new action,
     * snapshot, blend reset or OBS cursor rewind. A loop can resume from a
     * formerly terminal one-shot because BEFE50 advances that slot normally. */
    public void updateRetainedControl(boolean looping, float speed) {
        this.looping = looping;
        this.speed = speed;
        if (looping) this.finished = false;
    }

    /** Install absolute OBS PLAYRATE segments for the current clip. */
    public void setSpeedSchedule(List<SpeedSegment> segments) {
        speedSchedule = segments == null || segments.isEmpty()
                ? List.of() : List.copyOf(segments);
    }

    // =========================================================================
    // Update
    // =========================================================================

    /**
     * Advance playback time by the given delta (in MC ticks, fractional).
     * Called once per render frame.
     *
     * @param deltaTicks time delta in MC ticks (typically 1.0 + partialTick fraction)
     */
    public void update(float deltaTicks) {
        if (clip == null || finished && !looping) return;
        float baseFrames = deltaTicks * FRAME_RATE_RATIO;
        currentFrame = speedSchedule.isEmpty()
                ? SourceModelSlotPlayback.advanceFrame(currentFrame, deltaTicks / MC_TPS,
                        speed, clip.getNumFrames(), looping)
                : advanceScheduled(currentFrame, baseFrames);
        normalizeFrame();
    }

    private float advanceScheduled(float frame, float baseFrames) {
        float remaining = Math.max(0.0f, baseFrames);
        float cursor = frame;
        int guard = 0;
        while (remaining > 1.0E-7f && guard++ <= speedSchedule.size() + 1) {
            SpeedSegment segment = segmentAt(cursor);
            if (segment == null) {
                cursor += remaining * speed;
                break;
            }
            float distance = segment.endFrameExclusive() - cursor;
            float baseToBoundary = distance / segment.speed();
            if (remaining < baseToBoundary) {
                cursor += remaining * segment.speed();
                break;
            }
            cursor = segment.endFrameExclusive();
            remaining -= baseToBoundary;
        }
        return cursor;
    }

    private SpeedSegment segmentAt(float frame) {
        for (SpeedSegment segment : speedSchedule) {
            if (frame >= segment.firstFrame()
                    && frame < segment.endFrameExclusive()) return segment;
        }
        return null;
    }

    /** Exact nonlooping source clock override, used only by an authenticated
     * item model/action/ANI carrier; not a general pose-seek fixture. */
    public void applySourceClockFrame(float frame) {
        if(clip==null||looping||!Float.isFinite(frame)||frame<0||frame>clip.getFrameCount()-1.0f)
            throw new IllegalArgumentException("invalid exact source animation clock frame");
        currentFrame=frame;finished=frame>=clip.getFrameCount()-1.0f;
    }

    private void normalizeFrame() {
        if (clip == null) return;
        float terminal = clip.getNumFrames();
        if (looping) {
            currentFrame = SourceModelSlotPlayback.normalizeFrame(currentFrame, clip.getNumFrames(), true);
            finished = false;
        } else if (currentFrame >= terminal) {
            currentFrame = terminal;
            finished = true;
        }
    }

    // =========================================================================
    // Query
    // =========================================================================

    /**
     * Get the current fractional original frame (for interpolation).
     * <p>
     * Applies looping (modulo) or clamping as appropriate.
     */
    public float getCurrentFrame() {
        if (clip == null) return 0;

        // Native normalization is an update operation, not a read operation.
        // A newly retained loop may still expose its old terminal frame until
        // the next BEFE50 update, including a zero-delta update.
        return currentFrame;
    }

    /**
     * Get the current integer original frame (for non-interpolated mode).
     */
    public int getCurrentFrameInt() {
        return (int) getCurrentFrame();
    }

    /**
     * Check if the animation has finished (one-shot only).
     */
    public boolean isFinished() {
        return finished;
    }

    /**
     * Check if an animation is currently set.
     */
    public boolean isActive() {
        return clip != null;
    }

    /**
     * Get the clip.
     */
    public AnimationClip getClip() {
        return clip;
    }

    /**
     * Get the blend weight.
     */
    public float getWeight() {
        return weight;
    }

    /**
     * Whether this animation loops.
     */
    public boolean isLooping() {
        return looping;
    }

    /**
     * Get the playback speed.
     */
    public float getSpeed() {
        SpeedSegment segment = segmentAt(getCurrentFrame());
        return segment != null ? segment.speed() : speed;
    }
}
