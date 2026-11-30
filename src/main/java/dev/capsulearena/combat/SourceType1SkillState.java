package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Server Type1 latches, NOT the client's CSkill+3C latches. The current server
 * 488830 calls 4ACE90 on SP operations; 47A580 reevaluates HP even for an active
 * slot. A getter, heal, ordinary tick, NBT restore or R commit is not an SP
 * operation. Source: <research>type1-auto-transform-source-20261015.json.
 */
public final class SourceType1SkillState {
    public record Profile(int skillId, int activationTypeRaw, int activationValueRaw,
                          int useTargetRaw, int battleModeRaw, int partSpLevelRaw) {
        /** 47A619: low-32 IMUL, unsigned DIV, then signed JG against int16. */
        public boolean admitsHp(int hpRaw, int maximumRaw) {
            if (activationTypeRaw != 2 || maximumRaw == 0) return false;
            int percent = (int) (Integer.toUnsignedLong(hpRaw * 100)
                    / Integer.toUnsignedLong(maximumRaw));
            return percent <= activationValueRaw;
        }
        public boolean admits(int hpRaw, int maximumRaw, java.util.function.BooleanSupplier disadvantageAdmitted) {
            return switch (activationTypeRaw) {
                case 0, 6 -> true;
                case 2 -> admitsHp(hpRaw, maximumRaw);
                case 4 -> disadvantageAdmitted.getAsBoolean();
                default -> false;
            };
        }
        public int spThreshold(int slot) {
            int index = thresholdIndex(slot);
            if (index < 0 || index > 3) throw new IllegalStateException("unresolved server SP index");
            return index * 10_000;
        }
        public int thresholdIndex(int slot) { return partSpLevelRaw == 0 ? slot + 1 : partSpLevelRaw - 1; }
    }
    public record Form(String unitId, String targetUnitId, int slot, int skillId, int spThreshold) {}
    /** Literal 489390 actions: 1=leave, 2=enter. */
    public record Transition(int slot, int skillId, int actionRaw) {}
    /** A44 carries an absolute target; do not reconstruct it as a keyboard toggle. */
    public record Notification(int slot, int skillId, int actionRaw, String targetUnitId,
                               boolean alternateBank, boolean automatic) {}
    private record Library(int schemaVersion, String sourceServerSha256,
                           Map<Integer, Profile> profiles, List<Form> forms) {}
    private static final Library LIBRARY = load();
    private List<Integer> slots = List.of();
    private int activeMask;

    public static Profile profile(int skillId) {
        Profile explicit = LIBRARY.profiles().get(skillId);
        if (explicit != null) return explicit;
        if (SourceSkillVisualTypes.visualTypeRaw(skillId) != 1) return null;
        var activation = SourceUnitSkillActivation.profile(skillId);
        if (activation == null) return null;
        int type = activation.type();
        if (type != 2 && type != 4) return null;
        return new Profile(skillId, type, activation.threshold(), 0, 1, 0);
    }
    public static List<Form> forms() { return LIBRARY.forms(); }
    public int mask() { return activeMask; }
    public void clear() { slots = List.of(); activeMask = 0; }

    /** Setup must not fabricate an enter/leave edge (including alternate item deployment). */
    public void restore(List<Integer> refs, int mask) {
        slots = List.copyOf(refs);
        activeMask = mask & knownSlotMask();
    }

    private int knownSlotMask() {
        int mask = 0;
        for (int i = 0; i < slots.size() && i < 4; i++)
            if (profile(slots.get(i)) != null) mask |= 1 << i;
        return mask;
    }

    public List<Transition> onSpOperation(List<Integer> refs, int sp, int hpRaw, int maximumRaw) {
        return onSpOperation(refs, sp, hpRaw, maximumRaw, () -> false);
    }

    /** Ascending physical slots; evaluate the whole result before dispatching any action. */
    public List<Transition> onSpOperation(List<Integer> refs, int sp, int hpRaw, int maximumRaw,
                                          java.util.function.BooleanSupplier disadvantageAdmitted) {
        if (!slots.equals(refs)) restore(refs, 0);
        var result = new ArrayList<Transition>();
        for (int slot = 0; slot < slots.size() && slot < 4; slot++) {
            var p = profile(slots.get(slot));
            if (p == null) continue; // unrelated server skills have their own consumers
            // 4ACF39..4ACF4E skips dead non-Type6 slots entirely, including
            // insufficient-SP release. This differs from 47A580 alone.
            if (hpRaw == 0 && p.activationTypeRaw() != 6) continue;
            // 4ACF80: invalid PartSpLevel/slot table indices also retain the
            // previous latch; there is no fourth 40000 threshold entry.
            if (p.thresholdIndex(slot) < 0 || p.thresholdIndex(slot) >= 4) continue;
            boolean wasActive = (activeMask & (1 << slot)) != 0;
            boolean active = Integer.compareUnsigned(sp, p.spThreshold(slot)) >= 0
                    && p.admits(hpRaw, maximumRaw, disadvantageAdmitted);
            if (active == wasActive) continue;
            if (active) activeMask |= 1 << slot;
            else activeMask &= ~(1 << slot);
            result.add(new Transition(slot, p.skillId(), active ? 2 : 1));
        }
        return List.copyOf(result);
    }

    /**
     * 48AAA0/48AC20 admission, separate from 4ACE90 latching. Room raw7 and
     * BattleMode0 are literal exclusions, not guessed game-mode labels. A
     * refused action still leaves its evaluator latch changed, just as native.
     */
    public static Notification route(Transition edge, boolean alternateBank, int roomRaw,
                                     int hpRaw, String baseForm, String alternateForm) {
        var p = profile(edge.skillId());
        if (p == null || p.useTargetRaw() != 0 || p.battleModeRaw() != 1
                || alternateForm == null || alternateForm.isBlank() || roomRaw == 7) return null;
        if (edge.actionRaw() == 2 && !alternateBank)
            return new Notification(edge.slot(), edge.skillId(), 2, alternateForm, true, true);
        if (edge.actionRaw() == 1 && alternateBank && Integer.compareUnsigned(hpRaw, 0) > 0)
            return new Notification(edge.slot(), edge.skillId(), 1, baseForm, false, true);
        return null;
    }

    private static Library load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/type1_auto_transform.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing Type1 server source carrier");
            var library = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Library.class);
            if (library.schemaVersion() != 1 || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(library.sourceServerSha256())) throw new IllegalStateException("Type1 server domain drift");
            for (var e : library.profiles().entrySet()) {
                var p = e.getValue();
                if (p.skillId() != e.getKey() || p.activationTypeRaw() != 2 || p.useTargetRaw() != 0
                        || p.partSpLevelRaw() != 0 || (p.battleModeRaw() != 0 && p.battleModeRaw() != 1))
                    throw new IllegalStateException("unresolved Type1 source profile");
            }
            return new Library(1, library.sourceServerSha256(), Map.copyOf(library.profiles()), List.copyOf(library.forms()));
        } catch (Exception e) { throw new IllegalStateException("Type1 server source cannot load", e); }
    }
}
