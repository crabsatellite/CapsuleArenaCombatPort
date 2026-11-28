package dev.capsulearena.client.audio;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Current CSoundSystem C4B500: four 2D samples, separate from the 24 Sound3D slots.
 * The caller retains a handle (CUnitAtkFSM+BB8), not a filename-global voice.
 * A matching handle restarts even while playing; otherwise the first DONE sample
 * wins. All four busy returns zero immediately, without a deferred sound queue. */
public final class SourceHitSoundPool<T> {
    public static final int NATIVE_SLOTS = 4;
    public record Snapshot(int index, long handle, String path, boolean playing) { }
    public static final class Slot<T> {
        private final int index;
        private long handle;
        private String path = "";
        private T voice;
        private Slot(int index) { this.index = index; }
        public int index() { return index; }
        public long handle() { return handle; }
        public String path() { return path; }
        public T voice() { return voice; }
        public void bind(T value) { voice = value; }
    }
    private final List<Slot<T>> slots = new ArrayList<>();
    private long nextHandle;

    public SourceHitSoundPool() {
        for (int i = 0; i < NATIVE_SLOTS; i++) slots.add(new Slot<>(i));
    }

    public Slot<T> find(long handle) {
        return handle == 0 ? null : slots.stream().filter(slot -> slot.handle == handle).findFirst().orElse(null);
    }

    public Slot<T> select(long requestedHandle, String path, Predicate<T> playing, Consumer<T> stop) {
        if (path == null || path.isBlank()) return null; // no successful source load
        Slot<T> selected = find(requestedHandle);
        boolean reused = selected != null;
        if (selected == null) selected = slots.stream()
                .filter(slot -> slot.voice == null || !playing.test(slot.voice)).findFirst().orElse(null);
        if (selected == null) return null;
        if (selected.voice != null) stop.accept(selected.voice);
        selected.voice = null;
        if (!reused) selected.handle = ++nextHandle;
        selected.path = path;
        return selected;
    }

    public List<Snapshot> snapshot(Predicate<T> playing) {
        return slots.stream().map(slot -> new Snapshot(slot.index, slot.handle, slot.path,
                slot.voice != null && playing.test(slot.voice))).toList();
    }

    /** Host scene teardown; not a claim that native actor deletion destroys the global pool. */
    public void clear(Consumer<T> stop) {
        for (var slot : slots) {
            if (slot.voice != null) stop.accept(slot.voice);
            slot.voice = null;
            slot.handle = 0;
            slot.path = "";
        }
    }
}
