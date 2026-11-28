package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Source SCP writes, linked to the authoritative action-entry/post-ANI clock. */
public final class SourceWeaponNodeScripts {
    private static final Gson GSON = new Gson();
    private static final Map<String, Profile> PROFILES = load();
    public record Event(String operation, String nodes, int actionIndex, String action,
                        int actionCallPc, int callPc, String timing, int delayTicks20,
                        int targetSlot) {}
    public record Action(int index, String sourceAction, int actionCallPc) {}
    public record Profile(String form, int slot, int sourceWeaponId, int groupCount,
                          int postSequenceHoldTicks20, List<Event> events,
                          List<Action> actionSequence, List<Integer> immediateNextActions) {
        public boolean waitsAfterAction(int index) { return !immediateNextActions.contains(index); }
    }
    public record Stamp(int eventIndex, int selectedSlot, int serverTick,
                        boolean selectionChanged, int ammoCurrent, int ammoCapacity) {}
    /** One invocation only, retained through its terminal frame; never an unbounded history. */
    public record Snapshot(long epoch, String form, int slot, int sourceWeaponId, List<Stamp> stamps) {}
    private SourceWeaponNodeScripts() {}

    public static Profile profile(String form, int slot, int weapon) {
        var result = PROFILES.get(form + ":" + slot);
        return result != null && result.sourceWeaponId() == weapon ? result : null;
    }
    public static Collection<Profile> profiles() { return PROFILES.values(); }
    public static Snapshot decode(String value) {
        return value == null || value.isEmpty() ? null : GSON.fromJson(value, Snapshot.class);
    }
    public static String encode(Snapshot value) { return value == null ? "" : GSON.toJson(value); }

    public static final class Playback {
        private Profile profile;
        private long epoch;
        private final List<Stamp> stamps = new ArrayList<>();
        private final Set<Integer> emitted = new HashSet<>();
        public void start(Profile source) {
            profile = Objects.requireNonNull(source);
            epoch++; stamps.clear(); emitted.clear();
        }
        public void append(int eventIndex, int selectedSlot, int tick) {
            append(eventIndex, selectedSlot, tick, false, 0, 0);
        }
        public Event event(int index) {
            if (profile == null) throw new IllegalStateException("no source script invocation");
            return profile.events().get(index);
        }
        public void append(int eventIndex, int selectedSlot, int tick,
                           boolean selectionChanged, int ammo, int capacity) {
            if (profile == null || eventIndex < 0 || eventIndex >= profile.events().size()
                    || selectedSlot < 0 || selectedSlot >= 4)
                throw new IllegalArgumentException("invalid source weapon-node invocation");
            if (!emitted.add(eventIndex))
                throw new IllegalStateException("source weapon-node event replay");
            if (selectionChanged && !event(eventIndex).operation().equals("ChangeWeapon"))
                throw new IllegalArgumentException("node write cannot select a weapon");
            stamps.add(new Stamp(eventIndex, selectedSlot, tick, selectionChanged, ammo, capacity));
        }
        public Snapshot snapshot() {
            return profile == null ? null : new Snapshot(epoch, profile.form(), profile.slot(),
                    profile.sourceWeaponId(), List.copyOf(stamps));
        }
    }
    private static Map<String, Profile> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_node_scripts.json");
        try (var input = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (input == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("profiles");
            Map<String, Profile> result = new HashMap<>();
            for (var item : root.entrySet()) {
                Profile p = GSON.fromJson(item.getValue(), Profile.class);
                if (p.groupCount() < 0 || p.groupCount() > 4 || p.events().isEmpty()
                        || p.events().size() > 64 || p.actionSequence() == null || p.actionSequence().isEmpty()
                        || p.immediateNextActions() == null
                        || new HashSet<>(p.immediateNextActions()).size() != p.immediateNextActions().size()
                        || p.immediateNextActions().stream().anyMatch(i -> i < 0 || i >= p.actionSequence().size()-1)
                        || !item.getKey().equals(p.form() + ":" + p.slot()))
                    throw new IllegalStateException("invalid weapon-node profile");
                for (int i = 0; i < p.actionSequence().size(); i++) {
                    Action a = p.actionSequence().get(i);
                    if (a.index() != i || a.sourceAction() == null || a.sourceAction().isEmpty()
                            || a.actionCallPc() < 0
                            || i > 0 && a.actionCallPc() <= p.actionSequence().get(i - 1).actionCallPc())
                        throw new IllegalStateException("invalid weapon-node action sequence");
                }
                for (Event e : p.events()) {
                    if (!Set.of("ChangeWeaponNode", "RestoreWeaponNode", "ChangeWeapon").contains(e.operation())
                            || !Set.of("action-entry", "post-sequence", "cinematic-call").contains(e.timing())
                            || e.nodes() == null || e.actionIndex() < 0
                            || e.actionIndex() >= p.actionSequence().size() || e.callPc() < 0
                            || e.delayTicks20() < 0 || e.delayTicks20() > p.postSequenceHoldTicks20()
                            || e.operation().equals("ChangeWeapon") && (e.targetSlot() < 0 || e.targetSlot() > 3))
                        throw new IllegalStateException("invalid weapon-node event");
                    Action a = p.actionSequence().get(e.actionIndex());
                    if (!a.sourceAction().equals(e.action()) || a.actionCallPc() != e.actionCallPc())
                        throw new IllegalStateException("weapon-node event/action source mismatch");
                }
                result.put(item.getKey(), p);
            }
            return Map.copyOf(result);
        } catch (Exception e) {
            throw new IllegalStateException("source weapon-node profiles unavailable", e);
        }
    }
}
