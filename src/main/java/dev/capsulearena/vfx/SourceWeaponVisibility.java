package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * original client 6B0A70 / BF1350: hide four literal display groups, show selected.
 * Node names and the sticky '~' exclusion suffix are not mesh-name heuristics.
 */
public final class SourceWeaponVisibility {
    private static final Map<String, List<String>> PROFILES = load();
    private static final Map<String, String> SELECTION_HIDES = loadSelectionHides();
    public record Node(String name, int parent) {}
    public record Write(String nodes, boolean hide) {}
    public record Mask(Set<Integer> hiddenNodes, Set<Integer> hiddenAttachedChildren) {
        public boolean nodeVisible(int index) { return index >= 0 && !hiddenNodes.contains(index); }
        public boolean attachmentVisible(int index) {
            // BEA3E0 additionally gates child submissions on the parent's +108.
            return nodeVisible(index) && !hiddenAttachedChildren.contains(index);
        }
    }
    private record Token(String name, boolean recursive, boolean excluded) {}
    private SourceWeaponVisibility() {}

    /** Absent custom definitions receive no guessed weapon grouping. */
    public static List<String> groups(String unitId) { return PROFILES.getOrDefault(unitId, List.of()); }
    public static int size() { return PROFILES.size(); }
    public static String selectionHideNodes(String unitId) { return SELECTION_HIDES.getOrDefault(unitId, ""); }

    /** 6B9600 accepted selection / 6E7B50 model entry. OBS can subsequently
     * SHOW these nodes; never enforce this as an animation-membership filter. */
    public static Mask select(Mask previous, String unitId, int selected, List<Node> hierarchy) {
        return refresh(write(previous, List.of(new Write(selectionHideNodes(unitId), true)), hierarchy),
                groups(unitId), selected, hierarchy);
    }

    public static Mask compile(List<String> groups, int selected, List<Node> hierarchy) {
        return refresh(new Mask(Set.of(), Set.of()), groups, selected, hierarchy);
    }

    /** Preserve unrelated flags: a source model is stateful across slot changes. */
    public static Mask refresh(Mask previous, List<String> groups, int selected, List<Node> hierarchy) {
        boolean[] hidden = new boolean[hierarchy.size()];
        boolean[] attached = new boolean[hierarchy.size()];
        previous.hiddenNodes().forEach(i -> hidden[i] = true);
        previous.hiddenAttachedChildren().forEach(i -> attached[i] = true);
        for (String group : groups) apply(group, true, hierarchy, hidden, attached);
        if (selected >= 0 && selected < groups.size())
            apply(groups.get(selected), false, hierarchy, hidden, attached);
        Set<Integer> nodes = new HashSet<>(), children = new HashSet<>();
        for (int i = 0; i < hierarchy.size(); i++) {
            if (hidden[i]) nodes.add(i);
            if (attached[i]) children.add(i);
        }
        return new Mask(Set.copyOf(nodes), Set.copyOf(children));
    }

    /** 6A8C60 applies recursive per-ammo hides after the selected group SHOW. */
    public static Mask hide(Mask base, List<String> names, List<Node> hierarchy) {
        return write(base, names.stream().map(name -> new Write(name, true)).toList(), hierarchy);
    }

    public static Mask write(Mask base, List<Write> writes, List<Node> hierarchy) {
        boolean[] hidden = new boolean[hierarchy.size()], attached = new boolean[hierarchy.size()];
        base.hiddenNodes().forEach(i -> hidden[i] = true);
        base.hiddenAttachedChildren().forEach(i -> attached[i] = true);
        for (Write write : writes) apply(write.nodes(), write.hide(), hierarchy, hidden, attached);
        Set<Integer> nodes = new HashSet<>(), children = new HashSet<>();
        for (int i = 0; i < hierarchy.size(); i++) {
            if (hidden[i]) nodes.add(i);
            if (attached[i]) children.add(i);
        }
        return new Mask(Set.copyOf(nodes), Set.copyOf(children));
    }

    private static List<Token> tokens(String raw) {
        List<Token> result = new ArrayList<>();
        boolean excluded = false;
        for (String part : raw.split(";", -1)) {
            if (part.isEmpty()) continue;
            boolean recursive = !part.startsWith("$");
            if (!recursive) part = part.substring(1);
            if (part.startsWith("~")) {
                excluded = true;
                part = part.substring(1);
            }
            result.add(new Token(part, recursive, excluded));
        }
        return result;
    }

    private static void apply(String raw, boolean hide, List<Node> hierarchy,
                              boolean[] hidden, boolean[] attached) {
        var tokens = tokens(raw);
        // Native first applies the positive list, then the exclusion list on SHOW.
        for (int pass = 0; pass < (hide ? 1 : 2); pass++) {
            for (Token token : tokens) {
                if (token.excluded() != (pass == 1)) continue;
                int root = -1;
                for (int i = 0; i < hierarchy.size(); i++)
                    if (hierarchy.get(i).name().equals(token.name())) { root = i; break; }
                if (root < 0) continue; // Native unresolved node is a no-op, not an alias.
                boolean value = hide || token.excluded();
                hidden[root] = value;
                if (!token.recursive()) continue;
                attached[root] = value;
                for (int i = 0; i < hierarchy.size(); i++) {
                    int parent = hierarchy.get(i).parent();
                    int remaining = hierarchy.size();
                    while (parent >= 0 && parent < hierarchy.size() && remaining-- > 0) {
                        if (parent == root) { hidden[i] = attached[i] = value; break; }
                        parent = hierarchy.get(parent).parent();
                    }
                }
            }
        }
    }

    private static Map<String, List<String>> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_visibility.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(stream,
                    StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, List<String>> result = new HashMap<>();
            for (var entry : json.getAsJsonObject("profiles").entrySet()) {
                List<String> groups = new ArrayList<>();
                for (var value : entry.getValue().getAsJsonArray()) groups.add(value.getAsString());
                if (groups.size() != 4) throw new IllegalStateException("expected four display groups");
                result.put(entry.getKey(), List.copyOf(groups));
            }
            return Map.copyOf(result);
        } catch (Exception e) {
            throw new IllegalStateException("source weapon visibility unavailable", e);
        }
    }

    private static Map<String, String> loadSelectionHides() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_visibility.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, String> result = new HashMap<>();
            for (var entry : json.getAsJsonObject("selectionHideNodes").entrySet())
                result.put(entry.getKey(), entry.getValue().getAsString());
            if (!result.keySet().equals(PROFILES.keySet())) throw new IllegalStateException("selection hide form coverage drift");
            return Map.copyOf(result);
        } catch (Exception e) {
            throw new IllegalStateException("source selection hide unavailable", e);
        }
    }
}
