package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Minecraft transport adapter, not a second source animation clock. A raw
 * non-looping OBS generation dispatches each control ordinal once. Prediction
 * and reliable producer receipts share that identity even if a late external
 * rate writer changes the source update at which the control was crossed. */
public final class SourceOwnerAxisMotionLedger {
    private static final int RETAINED_GENERATIONS = 8;
    private static final int MAX_EVENTS_PER_GENERATION = 4096;

    public record Context(String form, int slot, String token) {
        public Context {
            if (form == null || form.isBlank() || slot < 0 || slot > 3
                    || token == null || token.isBlank())
                throw new IllegalArgumentException("invalid owner-motion context");
        }
    }

    public record Displacement(double x, double y, double z) {
        public Displacement {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("nonfinite owner-motion displacement");
        }
    }

    public record Event(int generation, Context context, SourceActionTiming.Motion motion,
                        Displacement displacement, boolean melee, int targetId, UUID targetUuid) {
        public Event {
            if (generation <= 0 || context == null || motion == null || displacement == null
                    || motion.sourceUpdate() <= 0 || motion.frame() < 0 || motion.ordinal() < 0
                    || (motion.type() != 15 && motion.type() != 16 && motion.type() != 27)
                    || !Float.isFinite(motion.distanceRaw()) || targetId < -1
                    || (targetId >= 0) != (targetUuid != null))
                throw new IllegalArgumentException("invalid owner-motion event");
        }
    }

    private static final Comparator<Event> SOURCE_ORDER = Comparator
            .comparingInt((Event e) -> e.motion().sourceUpdate())
            .thenComparingInt(e -> e.motion().ordinal());
    private static final class Generation {
        final Context context;
        final Map<Integer, Event> applied = new HashMap<>();
        final Map<Integer, Event> pending = new HashMap<>();
        Generation(Context context) { this.context = context; }
    }

    private final TreeMap<Integer, Generation> generations = new TreeMap<>();
    private int retiredThrough;

    /** Network receipt may precede entity metadata; it never moves an entity. */
    public void offer(Event event) {
        Generation generation = generation(event);
        if (generation == null) return;
        Event applied = generation.applied.get(event.motion().ordinal());
        if (applied != null) { sameControl(applied, event); return; }
        Event pending = generation.pending.putIfAbsent(event.motion().ordinal(), event);
        if (pending != null) sameControl(pending, event);
    }

    /** Prefer an already queued producer-time vector, otherwise predict once. */
    public Event predict(Event event) {
        Generation generation = generation(event);
        if (generation == null) return null;
        Event applied = generation.applied.get(event.motion().ordinal());
        if (applied != null) { sameControl(applied, event); return null; }
        Event pending = generation.pending.remove(event.motion().ordinal());
        if (pending != null) sameControl(pending, event);
        Event selected = pending == null ? event : pending;
        generation.applied.put(event.motion().ordinal(), selected);
        return selected;
    }

    /** Vehicle tick only: release authoritative history after its generation
     * has arrived, without rewinding/reconstructing animation or rate history. */
    public List<Event> drain(int metadataGeneration, String form) {
        List<Event> result = new ArrayList<>();
        for (var entry : generations.headMap(metadataGeneration, true).entrySet()) {
            Generation generation = entry.getValue();
            if (!generation.context.form().equals(form)) continue;
            var pending = new ArrayList<>(generation.pending.values());
            pending.sort(SOURCE_ORDER);
            for (Event event : pending) {
                generation.applied.put(event.motion().ordinal(), event);
                result.add(event);
            }
            generation.pending.clear();
        }
        return List.copyOf(result);
    }

    /** Ownership loss/interruption invalidates history. The watermark survives
     * eviction, so late packets cannot resurrect movement on a remount. */
    public void retireThrough(int generation) {
        retiredThrough = Math.max(retiredThrough, generation);
        generations.headMap(retiredThrough, true).clear();
    }

    private Generation generation(Event event) {
        if (event.generation() <= retiredThrough) return null;
        retireThrough(event.generation() - RETAINED_GENERATIONS);
        Generation generation = generations.computeIfAbsent(event.generation(),
                ignored -> new Generation(event.context()));
        if (!generation.context.equals(event.context()))
            throw new IllegalArgumentException("owner-motion generation changed context");
        if (!generation.applied.containsKey(event.motion().ordinal())
                && !generation.pending.containsKey(event.motion().ordinal())
                && generation.applied.size() + generation.pending.size() >= MAX_EVENTS_PER_GENERATION)
            throw new IllegalStateException("owner-motion generation exceeds bounded event ledger");
        return generation;
    }

    private static void sameControl(Event first, Event second) {
        var a = first.motion(); var b = second.motion();
        if (a.frame() != b.frame() || a.ordinal() != b.ordinal() || a.type() != b.type()
                || Float.floatToRawIntBits(a.distanceRaw()) != Float.floatToRawIntBits(b.distanceRaw()))
            throw new IllegalArgumentException("owner-motion control identity changed");
    }
}
