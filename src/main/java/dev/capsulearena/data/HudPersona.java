package dev.capsulearena.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A unit's persona HUD: its own texts, baked into its atlas ({@code textures/<root>/hud/<atlas>.png}) because the
 * battle HUD draws no runtime font, shown as fixed elements, counters and special-gauge stages on the battle HUD,
 * and by event rules as a bubble over the unit, a popup, a ticker, a kill notice or a stamp over the targets its
 * special holds; badges on the match room's results view. Positions are SD battle-HUD source pixels under an SD
 * anchor; {@code scale} maps atlas pixels to source pixels. Units without a persona (every original unit) draw the SD
 * HUD only.
 */
public record HudPersona(String atlas, int width, int height, double scale, Map<String, int[]> sprites,
                         Map<Character, String> digits, Map<String, Place> places, List<Element> elements,
                         List<Counter> counters, Stages stages, List<Rule> rules, List<Badge> results) {
    public static final Set<String> ANCHORS =
            Set.of("TOP_LEFT", "TOP_RIGHT", "CENTER", "BOTTOM_CENTER", "WEAPON_STRIP", "BOOST_GAUGE");
    /** Events a rule can follow; each is observed on the client from synchronised unit state, except {@code kill}
     * (the server's kill notice to the attacker's pilot). */
    public static final Set<String> EVENTS = Set.of("mount", "special_charging", "special_ready", "special_used",
            "special_hit", "special_target", "weapon_empty", "all_weapons_empty", "ammo_reset", "guard", "boost_low", "idle",
            "kill");
    /** Screen places take a position from {@link #places}; {@code bubble} is drawn over the unit, {@code stamp} over
     * each target its special holds, {@code ticker} replaces the element whose slot is "ticker". */
    public static final Set<String> SHOWS = Set.of("bubble", "popup", "ticker", "kill", "stamp");
    public static final Set<String> SCREEN_PLACES = Set.of("popup", "kill");
    public static final Set<String> SOURCES = Set.of("damage", "kills", "special_targets", "hp_percent");

    /** A screen place for event texts: the first line's top-left corner (its top centre when {@code center});
     * further lines stack below. */
    public record Place(String anchor, int x, int y, boolean center) {}
    /** Always drawn while piloting. {@code sprites} cycle every {@code cycleSeconds} (0: the first only); the sprite
     * turns about its centre at {@code spinDegreesPerSecond}; ({@code x}, {@code y}) is its top-left corner, or its top
     * centre when {@code center}. */
    public record Element(String slot, String anchor, int x, int y, boolean center, List<String> sprites,
                          double cycleSeconds, double spinDegreesPerSecond) {}
    /** A number drawn with the digit sprites, {@code base + per * source}, with thousands separators; glyphs are
     * set {@code tracking} source pixels apart (negative: closer). */
    public record Counter(String anchor, int x, int y, String prefix, String suffix, String source, double base,
                          double per, double tracking) {}
    /** The special gauge's stage: the sprite of the last threshold the gauge fraction reaches. */
    public record Stages(String anchor, int x, int y, List<Double> thresholds, List<String> sprites) {}
    /**
     * On an event, one variant of each line is shown at a place for {@code seconds} (stamps: while the target is
     * held), at most once per {@code cooldown} seconds. {@code value}: the gauge fraction to cross upward
     * ({@code special_charging}) or downward ({@code boost_low}), or the idle seconds ({@code idle});
     * {@code slot}: the weapon slot ({@code weapon_empty}).
     */
    public record Rule(String on, String show, List<List<String>> lines, double seconds, double cooldown,
                       double value, int slot) {}
    /** Drawn on the match room's results view (the room dialog in its results phase) over the viewer's unit frame:
     * ({@code x}, {@code y}) is the sprite's top-left corner, or its top centre when {@code center}, in dialog
     * source pixels from the frame's top-left corner. */
    public record Badge(int x, int y, boolean center, String sprite) {}

    public int[] sprite(String id) {
        int[] rect = sprites.get(id);
        if (rect == null) throw new IllegalArgumentException("persona sprite absent: " + id);
        return rect;
    }

    /** The persona of a unit definition, or {@code null} when it declares none. */
    public static HudPersona parse(JsonObject root) {
        if (!root.has("hudPersona") || !root.get("hudPersona").isJsonObject()) return null;
        JsonObject p = root.getAsJsonObject("hudPersona");
        String atlas = p.get("atlas").getAsString();
        if (!atlas.matches("\\d+")) throw new IllegalArgumentException("numeric persona atlas required: " + atlas);
        int width = p.get("width").getAsInt(), height = p.get("height").getAsInt();
        double scale = finite(p.get("scale").getAsDouble(), "scale");
        if (width <= 0 || height <= 0 || scale <= 0) throw new IllegalArgumentException("persona atlas size/scale");
        Map<String, int[]> sprites = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : p.getAsJsonObject("sprites").entrySet()) {
            JsonArray r = e.getValue().getAsJsonArray();
            int[] rect = {r.get(0).getAsInt(), r.get(1).getAsInt(), r.get(2).getAsInt(), r.get(3).getAsInt()};
            if (rect[0] < 0 || rect[1] < 0 || rect[2] <= 0 || rect[3] <= 0 || rect[0] + rect[2] > width
                    || rect[1] + rect[3] > height) throw new IllegalArgumentException("persona sprite outside atlas: " + e.getKey());
            sprites.put(e.getKey(), rect);
        }
        Map<Character, String> digits = new LinkedHashMap<>();
        if (p.has("digits")) for (Map.Entry<String, JsonElement> e : p.getAsJsonObject("digits").entrySet()) {
            if (e.getKey().length() != 1) throw new IllegalArgumentException("persona digit key: " + e.getKey());
            digits.put(e.getKey().charAt(0), known(sprites, e.getValue().getAsString()));
        }
        Map<String, Place> places = new LinkedHashMap<>();
        if (p.has("places")) for (Map.Entry<String, JsonElement> e : p.getAsJsonObject("places").entrySet()) {
            if (!SCREEN_PLACES.contains(e.getKey())) throw new IllegalArgumentException("persona place: " + e.getKey());
            JsonObject o = e.getValue().getAsJsonObject();
            places.put(e.getKey(), new Place(anchor(o), o.get("x").getAsInt(), o.get("y").getAsInt(), flag(o, "center")));
        }
        List<Element> elements = new ArrayList<>();
        if (p.has("elements")) for (JsonElement item : p.getAsJsonArray("elements")) {
            JsonObject o = item.getAsJsonObject();
            elements.add(new Element(o.has("slot") ? o.get("slot").getAsString() : "", anchor(o), o.get("x").getAsInt(),
                    o.get("y").getAsInt(), flag(o, "center"), names(sprites, o.getAsJsonArray("sprites")),
                    finite(number(o, "cycleSeconds"), "cycleSeconds"), finite(number(o, "spinDegreesPerSecond"), "spin")));
        }
        List<Counter> counters = new ArrayList<>();
        if (p.has("counters")) for (JsonElement item : p.getAsJsonArray("counters")) {
            JsonObject o = item.getAsJsonObject();
            String source = o.get("source").getAsString();
            if (!SOURCES.contains(source)) throw new IllegalArgumentException("persona counter source: " + source);
            for (char c : "0123456789,".toCharArray())
                if (!digits.containsKey(c)) throw new IllegalArgumentException("persona counter needs digit sprite " + c);
            counters.add(new Counter(anchor(o), o.get("x").getAsInt(), o.get("y").getAsInt(),
                    o.has("prefix") ? known(sprites, o.get("prefix").getAsString()) : "",
                    o.has("suffix") ? known(sprites, o.get("suffix").getAsString()) : "", source,
                    finite(number(o, "base"), "base"), finite(o.has("per") ? o.get("per").getAsDouble() : 1, "per"),
                    finite(number(o, "tracking"), "tracking")));
        }
        Stages stages = null;
        if (p.has("stages")) {
            JsonObject o = p.getAsJsonObject("stages");
            List<Double> thresholds = new ArrayList<>();
            for (JsonElement t : o.getAsJsonArray("thresholds")) thresholds.add(finite(t.getAsDouble(), "threshold"));
            List<String> stageSprites = names(sprites, o.getAsJsonArray("sprites"));
            if (thresholds.size() != stageSprites.size() || thresholds.isEmpty())
                throw new IllegalArgumentException("persona stages: one sprite per threshold");
            for (int i = 1; i < thresholds.size(); i++)
                if (thresholds.get(i) <= thresholds.get(i - 1)) throw new IllegalArgumentException("persona stages ascend");
            stages = new Stages(anchor(o), o.get("x").getAsInt(), o.get("y").getAsInt(),
                    List.copyOf(thresholds), stageSprites);
        }
        List<Rule> rules = new ArrayList<>();
        if (p.has("rules")) for (JsonElement item : p.getAsJsonArray("rules")) {
            JsonObject o = item.getAsJsonObject();
            String on = o.get("on").getAsString(), show = o.get("show").getAsString();
            if (!EVENTS.contains(on)) throw new IllegalArgumentException("persona rule event: " + on);
            if (!SHOWS.contains(show)) throw new IllegalArgumentException("persona rule place: " + show);
            if (SCREEN_PLACES.contains(show) && !places.containsKey(show))
                throw new IllegalArgumentException("persona rule needs a position for " + show);
            if (show.equals("ticker") && elements.stream().noneMatch(e -> e.slot().equals("ticker")))
                throw new IllegalArgumentException("persona ticker rule without a ticker element");
            if (on.equals("special_target") != show.equals("stamp"))
                throw new IllegalArgumentException("persona stamps follow special targets only");
            List<List<String>> lines = new ArrayList<>();
            for (JsonElement line : o.getAsJsonArray("lines")) lines.add(names(sprites, line.getAsJsonArray()));
            if (lines.isEmpty()) throw new IllegalArgumentException("persona rule without lines");
            double seconds = finite(number(o, "seconds"), "seconds");
            if (!show.equals("stamp") && seconds <= 0) throw new IllegalArgumentException("persona rule seconds");
            int slot = o.has("slot") ? o.get("slot").getAsInt() : -1;
            if (on.equals("weapon_empty") && (slot < 0 || slot > 3)) throw new IllegalArgumentException("persona rule slot");
            rules.add(new Rule(on, show, List.copyOf(lines), seconds, finite(number(o, "cooldown"), "cooldown"),
                    finite(number(o, "value"), "value"), slot));
        }
        List<Badge> results = new ArrayList<>();
        if (p.has("results")) for (JsonElement item : p.getAsJsonArray("results")) {
            JsonObject o = item.getAsJsonObject();
            results.add(new Badge(o.get("x").getAsInt(), o.get("y").getAsInt(), flag(o, "center"),
                    known(sprites, o.get("sprite").getAsString())));
        }
        return new HudPersona(atlas, width, height, scale, Collections.unmodifiableMap(sprites),
                Collections.unmodifiableMap(digits), Collections.unmodifiableMap(places), List.copyOf(elements),
                List.copyOf(counters), stages, List.copyOf(rules), List.copyOf(results));
    }

    private static String anchor(JsonObject o) {
        String anchor = o.get("anchor").getAsString();
        if (!ANCHORS.contains(anchor)) throw new IllegalArgumentException("persona anchor: " + anchor);
        return anchor;
    }

    private static List<String> names(Map<String, int[]> sprites, JsonArray array) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : array) out.add(known(sprites, e.getAsString()));
        if (out.isEmpty()) throw new IllegalArgumentException("persona sprite list empty");
        return List.copyOf(out);
    }

    private static String known(Map<String, int[]> sprites, String id) {
        if (!sprites.containsKey(id)) throw new IllegalArgumentException("persona sprite absent: " + id);
        return id;
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).getAsBoolean();
    }

    private static double number(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsDouble() : 0.0;
    }

    private static double finite(double value, String what) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("persona " + what + " not finite");
        return value;
    }
}
