package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;
import dev.capsulearena.content.RuntimeTableIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Charging weapons from the runtime table {@code charge_weapons.json}. A
 * weapon listed here has no press command: it fires on the key's release
 * (sampler 0x672FD0, +0xDDB). Its stages come from the weapon's charge record:
 * stage 0 keeps the slot's own weapon, each later stage names its weapon, and
 * every stage holds {@link Stage#holdUpdates} updates before the next one
 * (0x6BA330). A weapon whose charge record is missing keeps no stages and so
 * never charges. A pack without the table has no charging weapons.
 *
 * <p>Each stage also names its presentation: the {@link Stage#start} effect is
 * attached while the stage charges and the {@link Stage#reached} effect plays
 * once when the stage is reached; {@link Stage#status} names the status whose
 * level deltas apply while the start effect is attached.
 */
public final class SourceChargeWeapons {
    private SourceChargeWeapons() {}

    /**
     * One effect of a stage: the effect file placed at every node named in
     * {@code nodes}, its scale and its sound. An empty path or node list shows
     * nothing; an empty sound plays nothing.
     */
    public record Effect(String nodes, String path, int scaleRaw, String sound) {
        public static final Effect NONE = new Effect("", "", 0, "");
        public Effect {
            if (nodes == null || path == null || sound == null)
                throw new IllegalArgumentException("charge effect strings must be present");
        }
        /** 0x6BA5E0 splits the list on ';' and keeps every name, empty ones included. */
        public List<String> nodeNames() { return List.of(nodes.split(";", -1)); }
        /** 0x6B5580 and 0x6B58E0: the raw integer times the double 0.0001f, stored as a float. */
        public float scale() { return (float) (scaleRaw * (double) 0.0001f); }
    }

    public record Stage(int record, int holdUpdates, int weapon, Effect start, Effect reached, int status) {
        public Stage {
            if (record <= 0 || holdUpdates < 0 || holdUpdates > 255 || weapon < 0 || status < 0
                    || start == null || reached == null)
                throw new IllegalArgumentException("charge stage needs a record, a byte hold, a weapon id and its effects");
        }
    }

    public record Charge(int weapon, int chargeRecord, int holdStartUpdates, List<Stage> stages) {
        public Charge(int weapon, int chargeRecord, List<Stage> stages) {
            this(weapon, chargeRecord, SourceChargeShot.CHARGE_HELD_UPDATES, stages);
        }

        public Charge {
            stages = List.copyOf(stages);
            if (weapon <= 0 || chargeRecord <= 0 || stages.size() > 4)
                throw new IllegalArgumentException("charge needs a weapon, a record and at most four stages");
            if (holdStartUpdates < 1 || holdStartUpdates > 255)
                throw new IllegalArgumentException("charge start must be in [1, 255] held updates");
            for (int index = 0; index < stages.size(); index++)
                if ((index == 0) != (stages.get(index).weapon() == 0))
                    throw new IllegalArgumentException("only the base stage keeps the slot's weapon");
        }
        /** The number of stages after the base one (0x6BA330's limit). */
        public int lastStage() { return Math.max(0, stages.size() - 1); }

        static int readHoldStartUpdates(JsonObject value, int schemaVersion) {
            var start = value.get("holdStartUpdates");
            if (start == null) return SourceChargeShot.CHARGE_HELD_UPDATES;
            if (schemaVersion < 3)
                throw new IllegalArgumentException("explicit charge start requires schema 3");
            if (!start.isJsonPrimitive() || !start.getAsJsonPrimitive().isNumber())
                throw new IllegalArgumentException("charge start must be a number");
            return start.getAsBigDecimal().intValueExact();
        }
    }

    private static final String PATH = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
            + "/runtime/charge_weapons.json";
    private static final Map<Integer, Charge> CHARGES = load();
    private static final Map<Integer, Stage> STAGES = stagesByRecord(CHARGES);

    /** The charge of this weapon, or null when it does not charge. */
    public static Charge of(int weapon) { return CHARGES.get(weapon); }
    /** The stage of this charge record, or null when no listed weapon reaches it. */
    public static Stage stage(int record) { return STAGES.get(record); }
    public static boolean charges(int weapon) { return CHARGES.containsKey(weapon); }
    public static int count() { return CHARGES.size(); }

    private static Map<Integer, Charge> load() {
        try (var stream = PrivateContentStreams.open(PATH)) {
            if (stream == null) return Map.of();
            JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var source = root.getAsJsonObject("source");
            int schemaVersion = root.get("schemaVersion").getAsInt();
            if ((schemaVersion != 2 && schemaVersion != 3)
                    || !RuntimeTableIdentity.wellFormed(source.get("weaponTableSha256").getAsString())
                    || !RuntimeTableIdentity.wellFormed(source.get("chargeTableSha256").getAsString())
                    || !RuntimeTableIdentity.wellFormed(source.get("stageWeaponTableSha256").getAsString()))
                throw new IllegalStateException("charge weapon table identity/schema differs");
            var charges = new TreeMap<Integer, Charge>();
            for (var entry : root.getAsJsonObject("weapons").entrySet()) {
                var value = entry.getValue().getAsJsonObject();
                int weapon = Integer.parseInt(entry.getKey());
                var stages = new ArrayList<Stage>();
                for (var element : value.getAsJsonArray("stages")) {
                    var stage = element.getAsJsonObject();
                    stages.add(new Stage(stage.get("record").getAsInt(), stage.get("holdUpdates").getAsInt(),
                            stage.get("weapon").getAsInt(), effect(stage.getAsJsonObject("start")),
                            effect(stage.getAsJsonObject("reached")), stage.get("status").getAsInt()));
                }
                if (!stages.isEmpty() && stages.get(0).record() != value.get("chargeRecord").getAsInt())
                    throw new IllegalStateException("charge weapon " + weapon + " does not start at its own record");
                charges.put(weapon, new Charge(weapon, value.get("chargeRecord").getAsInt(),
                        Charge.readHoldStartUpdates(value, schemaVersion), stages));
            }
            if (charges.size() != root.get("weaponCount").getAsInt())
                throw new IllegalStateException("charge weapon count differs from its rows");
            return Map.copyOf(charges);
        } catch (Exception error) {
            throw new IllegalStateException("cannot load the charge weapon table", error);
        }
    }

    private static Effect effect(JsonObject value) {
        return new Effect(value.get("nodes").getAsString(), value.get("effect").getAsString(),
                value.get("scaleRaw").getAsInt(), value.get("sound").getAsString());
    }

    private static Map<Integer, Stage> stagesByRecord(Map<Integer, Charge> charges) {
        var stages = new TreeMap<Integer, Stage>();
        for (var charge : charges.values())
            for (var stage : charge.stages())
                if (stages.putIfAbsent(stage.record(), stage) != null && !stages.get(stage.record()).equals(stage))
                    throw new IllegalStateException("charge record " + stage.record() + " differs between weapons");
        return Map.copyOf(stages);
    }
}
