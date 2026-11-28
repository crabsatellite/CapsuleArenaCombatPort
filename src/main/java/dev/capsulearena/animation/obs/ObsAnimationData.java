package dev.capsulearena.animation.obs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Per-animation OBS event data, corresponding to one entry in the
 * {@code CFrameEventSys} map stored inside a {@code .mod} Kudiz section.
 * <p>
 * Each named animation (action) in the original can have a {@code CFrameEventSys} block
 * that associates animation frame numbers with lists of {@link AnimEventDef} records.
 * At runtime the engine looks up the matching {@code CFrameEventSys} by action name
 * in {@code CModelObsCommon+0x40} (a {@code map<wstring, CFrameEventSys*>}).
 * <p>
 * The special action name {@code "Global_Script"} carries events that fire once
 * at model initialization (frame -1 = always). These are represented here using
 * frame index {@code -1} as the map key, consistent with the binary format.
 * <p>
 * Source: {@code zoa_obs/chunk_001.c}, {@code CFrameEventSys::Load} at
 * {@code 0x10006E80}.
 */
public final class ObsAnimationData {

    // =========================================================================
    // Fields
    // =========================================================================

    /**
     * The action name key used by {@code CModelObs::ChangeAni()} to select this
     * animation, e.g. {@code "atk01_dash01"}, {@code "wait_01"}, or
     * {@code "Global_Script"}.
     * <p>
     * Trailing spaces are trimmed during load (matching engine behaviour in
     * {@code LoadKudiz}: {@code wstring::find_last_not_of(' ')}).
     */
    private final String animationName;

    /**
     * Resolved animation file path from the Kudiz animation table entry, e.g.
     * {@code anrs/NNNN.ani}. Empty for {@code Global_Script}.
     */
    private final String animationPath;

    /**
     * Total frame count for this animation clip, as recorded in the {@code .ani}
     * file referenced by the Kudiz animation table entry.
     * For {@code "Global_Script"} pseudo-animations this is {@code 0}.
     */
    private final int frameCount;

    /**
     * Frame-keyed event map. Key = animation frame index (−1 for global/always
     * events, 0+ for frame-specific events). Value = ordered list of
     * {@link AnimEventDef} records to fire at that frame.
     * <p>
     * Unmodifiable after construction. May contain frame {@code -1} for
     * {@code Global_Script} and always-events.
     */
    private final NavigableMap<Integer, List<AnimEventDef>> events;

    /**
     * Resource descriptors loaded with this animation's CFrameEventSys block.
     * {@link AnimEventDef#resourceIndex} values address this table first.
     */
    private final List<String> resourceTable;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * @param animationName action name (trimmed, not null)
     * @param frameCount    animation frame count (0 for Global_Script)
     * @param events        frame → event list map; the map and its value lists
     *                      are wrapped unmodifiable by this constructor
     */
    public ObsAnimationData(String animationName, int frameCount,
                            Map<Integer, List<AnimEventDef>> events) {
        this(animationName, "", frameCount, events);
    }

    /**
     * @param animationName action name (trimmed, not null)
     * @param animationPath resolved source .ani path, empty for Global_Script
     * @param frameCount    animation frame count (0 for Global_Script)
     * @param events        frame to event list map; the map and its value lists
     *                      are wrapped unmodifiable by this constructor
     */
    public ObsAnimationData(String animationName, String animationPath, int frameCount,
                            Map<Integer, List<AnimEventDef>> events) {
        this(animationName, animationPath, frameCount, events, Collections.emptyList());
    }

    /**
     * @param animationName action name (trimmed, not null)
     * @param animationPath resolved source .ani path, empty for Global_Script
     * @param frameCount    animation frame count (0 for Global_Script)
     * @param events        frame to event list map; the map and its value lists
     *                      are wrapped unmodifiable by this constructor
     * @param resourceTable per-animation CFrameEventSys resource path table
     */
    public ObsAnimationData(String animationName, String animationPath, int frameCount,
                            Map<Integer, List<AnimEventDef>> events,
                            List<String> resourceTable) {
        this.animationName = animationName;
        this.animationPath = animationPath != null ? animationPath : "";
        this.frameCount    = frameCount;
        this.resourceTable = Collections.unmodifiableList(new ArrayList<>(
                resourceTable != null ? resourceTable : Collections.emptyList()));

        // Wrap each list unmodifiable, then wrap the map
        NavigableMap<Integer, List<AnimEventDef>> safe = new TreeMap<>();
        for (Map.Entry<Integer, List<AnimEventDef>> entry : events.entrySet()) {
            safe.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.events = Collections.unmodifiableNavigableMap(safe);
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /** The action name key, e.g. {@code "atk01_dash01"} or {@code "Global_Script"}. */
    public String getAnimationName() {
        return animationName;
    }

    /** C5ABD0 -> C5CE40 gathers EVERY frame group in native map order.
     * Global_Script is initialization, not an animation waiting for frame -1. */
    public record InitializationEvent(int sourceFrame, int ordinal, AnimEventDef event) { }
    public List<InitializationEvent> initializationEvents() {
        if (!isGlobalScript()) throw new IllegalStateException("not a Global_Script initializer");
        var result = new ArrayList<InitializationEvent>();
        for (var group : events.entrySet()) {
            int ordinal = 0;
            for (var event : group.getValue()) result.add(new InitializationEvent(group.getKey(), ordinal++, event));
        }
        return List.copyOf(result);
    }

    /** Resolved source .ani path from OBS Kudiz metadata, or empty for Global_Script. */
    public String getAnimationPath() {
        return animationPath;
    }

    /**
     * Total frame count of the referenced {@code .ani} file.
     * Zero for pseudo-animations ({@code Global_Script}).
     */
    public int getFrameCount() {
        return frameCount;
    }

    /**
     * Returns the full, unmodifiable frame-event map.
     * Key = frame index (−1 for always-events); value = list of events at that frame.
     */
    public Map<Integer, List<AnimEventDef>> getEvents() {
        return events;
    }

    /**
     * Returns the per-animation OBS resource path table.
     * <p>
     * In the original this is the CFrameEventSys resource descriptor list. Event
     * resource indices are resolved against this table before falling back to
     * model-level compatibility tables.
     */
    public List<String> getResourceTable() {
        return resourceTable;
    }

    /**
     * Resolve an event resource index against this animation's CFrameEventSys table.
     *
     * @param index resource index from {@link AnimEventDef#resourceIndex}
     * @return resource path string, or {@code null} when index is self/out of range
     */
    public String getResourcePath(int index) {
        if (index < 0 || index >= resourceTable.size()) return null;
        return resourceTable.get(index);
    }

    /**
     * Returns all events scheduled at the given frame number.
     * Returns an empty list (never {@code null}) if no events exist at that frame.
     *
     * @param frame animation frame index; use {@code -1} for always/global events
     */
    public List<AnimEventDef> getEventsAtFrame(int frame) {
        List<AnimEventDef> list = events.get(frame);
        return list != null ? list : Collections.emptyList();
    }

    /**
     * Quick check: does this animation data contain at least one effect event
     * (ATTACH_EFFECT, DETACH_EFFECT, ATTACH_EFFECT_FORCED, or DETACH_EFFECT_ALT)?
     * <p>
     * Used by callers to skip the OBS processor entirely for animations that
     * carry only transform / sound events.
     */
    public boolean hasEffectEvents() {
        for (List<AnimEventDef> frameEvents : events.values()) {
            for (AnimEventDef def : frameEvents) {
                AnimEventType type = def.resolvedType();
                if (type != null && type.isEffectEvent()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the set of bone names referenced by all {@code ATTACH_EFFECT}
     * and {@code ATTACH_EFFECT_FORCED} events across all frames.
     * <p>
     * Used to pre-validate that the target model's skeleton contains the
     * expected hardpoint nodes (e.g. {@code "booster_01"}, {@code "fire1"}).
     *
     * @return unmodifiable set of bone name strings (never null, may be empty)
     */
    public Set<String> getAllEffectBones() {
        Set<String> bones = new HashSet<>();
        for (List<AnimEventDef> frameEvents : events.values()) {
            for (AnimEventDef def : frameEvents) {
                AnimEventType type = def.resolvedType();
                if (type == AnimEventType.ATTACH_EFFECT
                        || type == AnimEventType.ATTACH_EFFECT_FORCED) {
                    if (!def.boneName.isEmpty()) {
                        bones.add(def.boneName);
                    }
                }
            }
        }
        return Collections.unmodifiableSet(bones);
    }

    /**
     * Returns the total number of events across all frames in this animation.
     * Useful for logging and diagnostics.
     */
    public int getTotalEventCount() {
        int count = 0;
        for (List<AnimEventDef> list : events.values()) {
            count += list.size();
        }
        return count;
    }

    /**
     * Returns {@code true} if this is the {@code Global_Script} pseudo-animation
     * that fires at model initialization rather than during a real animation.
     */
    public boolean isGlobalScript() {
        return "Global_Script".equals(animationName);
    }

    public record FrameEvent(int sourceFrame, int ordinal, AnimEventDef event) { }

    /** C5CFC0's ordinary query, not initialization or a seek/replay from -1. */
    public List<FrameEvent> queryFrameEvents(float previous, float current, float terminal) {
        var result = new ArrayList<FrameEvent>();
        for (var group : events.entrySet()) {
            if (!SourceObsFrameQuery.includes(group.getKey(), previous, current, terminal)) continue;
            int ordinal = 0;
            for (var event : group.getValue()) result.add(new FrameEvent(group.getKey(), ordinal++, event));
        }
        return List.copyOf(result);
    }

    /** Integer asset-inspection interval. Not the native runtime event query. */
    public List<AnimEventDef> getEventsBetweenFrames(int previous, int current) {
        if (current < 0 || current <= previous) return List.of();
        return events.subMap(Math.max(-1, previous), false, current, true)
                .values().stream().flatMap(List::stream).toList();
    }

    // =========================================================================
    // Object overrides
    // =========================================================================

    @Override
    public String toString() {
        return String.format("ObsAnimationData{name='%s' path='%s' frames=%d frameGroups=%d totalEvents=%d}",
                animationName, animationPath, frameCount, events.size(), getTotalEventCount());
    }
}
