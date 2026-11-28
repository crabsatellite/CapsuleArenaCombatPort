package dev.capsulearena.combat;

import com.google.gson.Gson;
import dev.capsulearena.data.SourceSwordLightProfile;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.vfx.SourceSwordLightConstruction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** CUnit +E08..+E2C. One unit-owned ordinal array, NOT per-form banks.
 * 666200 reconstructs only visited ordinals; 666470 clears all ten first.
 * State/controller replacement and weapon selection are not constructors. */
public final class SourceSwordLightSlots {
    private static final Gson JSON = new Gson();
    public static final View EMPTY = new View(0, "", List.of());

    public record Slot(int ordinal, long generation, String form, String model,
                       String modelSha256, String node, SourceSwordLightProfile profile,
                       SourceSwordLightPlayback.Snapshot controls) {
        public Slot {
            if (ordinal < 0 || ordinal >= SourceSwordLightConstruction.CONTROLLER_SLOT_COUNT
                    || generation <= 0 || form == null || form.isBlank()
                    || model == null || model.isBlank() || modelSha256 == null
                    || !modelSha256.matches("[0-9a-f]{64}") || node == null || node.isEmpty()
                    || profile == null || !profile.enabled() || controls == null)
                throw new IllegalArgumentException("invalid sword-light object identity");
        }
        public String key() { return ordinal + ":" + node; }
        public boolean sameObject(Slot other) {
            return other != null && ordinal == other.ordinal && generation == other.generation
                    && form.equals(other.form) && model.equals(other.model)
                    && modelSha256.equals(other.modelSha256) && node.equals(other.node)
                    && profile.equals(other.profile);
        }
    }

    /** One atomic entity-metadata carrier. Omitted ordinals are null pointers;
     * retained inactive-model slots are included, never rebound by node name. */
    public record View(long revision, String activeForm, List<Slot> slots) {
        public View {
            if (revision < 0 || activeForm == null || slots == null
                    || slots.size() > SourceSwordLightConstruction.CONTROLLER_SLOT_COUNT
                    || revision == 0 && (!activeForm.isEmpty() || !slots.isEmpty())
                    || revision > 0 && activeForm.isBlank())
                throw new IllegalArgumentException("invalid sword-light bank snapshot");
            slots = List.copyOf(slots);
            int last = -1;
            for (Slot slot : slots) {
                if (slot.ordinal() <= last) throw new IllegalArgumentException("unordered sword-light ordinals");
                last = slot.ordinal();
            }
        }
        public boolean anyPlaying() { return slots.stream().anyMatch(s -> s.controls().playing()); }
        public String encode() { return revision == 0 ? "" : JSON.toJson(this); }
        public static View decode(String value) {
            if (value == null || value.isEmpty()) return EMPTY;
            if (value.length() > 32768) throw new IllegalArgumentException("oversized sword-light snapshot");
            return Objects.requireNonNull(JSON.fromJson(value, View.class));
        }
    }

    private final Slot[] slots = new Slot[SourceSwordLightConstruction.CONTROLLER_SLOT_COUNT];
    private long revision, nextGeneration;
    private String activeForm = "";
    private View snapshot = EMPTY;
    private String encoded = "";

    public View snapshot() { return snapshot; }
    public String encoded() { if (encoded == null) encoded = snapshot.encode(); return encoded; }

    /** Fixed packaged geometry admission, same exact literal lookup as BEFAB0.
     * Supplied Common data cannot authorize an attachment. */
    public void reconstruct(UnitDefinition definition, boolean fullDeckReplacement) {
        Objects.requireNonNull(definition);
        var catalog = SourceModelActionCatalog.packagedUnitModel(definition.getModelId());
        reconstruct(definition.getUnitId(), definition.getModelId(), catalog.modelSha256(),
                definition.getSourceSwordLightProfile(), definition.getSourceSwordLightConstructorNodes(),
                catalog::hasSourceNodeExact, fullDeckReplacement);
    }

    /** Explicit native primitive; predicate fixtures do not certify packaged assets. */
    public void reconstruct(String form, String model, String modelSha256,
                            SourceSwordLightProfile profile, List<String> nodes,
                            Predicate<String> hasExactNode, boolean fullDeckReplacement) {
        Objects.requireNonNull(profile); Objects.requireNonNull(hasExactNode);
        var plan = SourceSwordLightConstruction.resolve(profile.widthRaw(), nodes, hasExactNode);
        if (form == null || form.isBlank()) throw new IllegalArgumentException("missing active form");
        if (fullDeckReplacement) Arrays.fill(slots, null);
        activeForm = form;
        for (var candidate : plan) {
            // Deletion precedes attachment. A failed attachment leaves null,
            // not the former slot or a guessed fallback node.
            slots[candidate.sourceSlot()] = null;
            if (nextGeneration == Long.MAX_VALUE) throw new IllegalStateException("light generation exhausted");
            long generation = ++nextGeneration;
            if (candidate.attachedToModel()) slots[candidate.sourceSlot()] = new Slot(
                    candidate.sourceSlot(), generation, form, model, modelSha256, candidate.nodeName(),
                    profile, new SourceSwordLightPlayback.Snapshot(0, 0, false));
        }
        publish();
    }

    /** Ordinary Init/Release and literal Lua calls visit every non-null slot,
     * including a surviving object attached to the now inactive model. */
    public void control(boolean play, int sourceEffectQuality) {
        if (play && sourceEffectQuality < 3) return;
        boolean changed = false;
        for (int i = 0; i < slots.length; i++) {
            Slot slot = slots[i]; if (slot == null) continue;
            var previous = slot.controls();
            if (previous.commandSerial() == Long.MAX_VALUE) throw new IllegalStateException("light control serial exhausted");
            long serial = previous.commandSerial() + 1;
            slots[i] = new Slot(i, slot.generation(), slot.form(), slot.model(), slot.modelSha256(), slot.node(),
                    slot.profile(), new SourceSwordLightPlayback.Snapshot(serial,
                    play ? serial : previous.lastPlaySerial(), play));
            changed = true;
        }
        if (changed) publish();
    }

    private void publish() {
        if (revision == Long.MAX_VALUE) throw new IllegalStateException("light bank revision exhausted");
        var present = new ArrayList<Slot>();
        for (Slot slot : slots) if (slot != null) present.add(slot);
        snapshot = new View(++revision, activeForm, present);
        encoded = null;
    }
}
