package dev.capsulearena.client.audio;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Literal ordered Register3DSound/Play3DSound lookup, not global per-ID dedup. */
public final class SourceSoundPool<T> {
    public record Snapshot(int index, long id, float volume, float nearRaw, float farRaw, boolean playing) {}
    public static final int NATIVE_MAX_SLOTS = 24; // CSoundSystem::Init, loop bound 0x18
    public static final class Slot<T> {
        private final int index;
        private long id;
        private T voice;
        private float volume = 1, nearRaw = 1000, farRaw = 3000;
        private Slot(int index) { this.index = index; }
        public int index() { return index; }
        public long id() { return id; }
        public T voice() { return voice; }
        public T replace(T value) { T previous = voice; voice = value; return previous; }
        public float volume() { return volume; }
        public float nearRaw() { return nearRaw; }
        public float farRaw() { return farRaw; }
        public void setVolume(float value) {
            if (Float.isFinite(value)) volume = Math.max(0, Math.min(1, value));
        }
        public void setDistance(float near, float far) {
            if (Float.isFinite(near) && Float.isFinite(far) && near >= 0 && far > near) {
                nearRaw = near; farRaw = far;
            }
        }
        public void clearId() { id = 0; }
    }
    private final List<Slot<T>> slots = new ArrayList<>();
    public SourceSoundPool(int count) {
        if (count < 1 || count > NATIVE_MAX_SLOTS) throw new IllegalArgumentException("invalid native slot count");
        for (int i = 0; i < count; i++) slots.add(new Slot<>(i));
    }
    public Slot<T> register(long id, Predicate<T> playing, Consumer<T> stop) {
        if (id <= 0) return null;
        for (var slot : slots) {
            // An earlier free/idle slot wins even if the same ID is playing later.
            // That literal native branch can leave two slots with the same ID.
            if (slot.id == 0 || (slot.id != id && (slot.voice == null || !playing.test(slot.voice)))) {
                if (slot.voice != null) stop.accept(slot.voice);
                slot.voice = null;
                slot.id = id;
                return slot;
            }
            if (slot.id == id) return slot;
        }
        return null; // Register returns true natively, but the subsequent ID lookup finds no slot.
    }
    public Slot<T> find(long id) { return slots.stream().filter(s -> s.id == id).findFirst().orElse(null); }
    public void releaseFirst(long id, Consumer<T> stop) {
        var slot = find(id);
        if (slot == null) return;
        if (slot.voice != null) stop.accept(slot.voice);
        slot.voice = null; slot.id = 0;
    }
    public long playingCount(Predicate<T> playing) {
        return slots.stream().filter(s -> s.voice != null && playing.test(s.voice)).count();
    }
    public List<Snapshot> snapshot(Predicate<T> playing) {
        return slots.stream().map(s -> new Snapshot(s.index, s.id, s.volume, s.nearRaw, s.farRaw,
                s.voice != null && playing.test(s.voice))).toList();
    }
}
