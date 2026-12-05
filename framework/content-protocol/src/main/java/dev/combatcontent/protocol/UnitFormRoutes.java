package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Directed battle-form routes owned by a numeric inventory root. */
public final class UnitFormRoutes {
    public static final String TABLE = "runtime/unit_form_routes.json";
    private static final Map<String, Family> EMPTY = Map.of();

    public enum Trigger {
        MANUAL("", 0), SKILL_ACTIVE("skill", 9_999_999), SKILL_INACTIVE("skill", 9_999_999),
        WEAPON_USE("slot", 3), ELAPSED_IN_FORM("milliseconds", 600_000);

        private final String operand;
        private final int upperBound;

        Trigger(String operand, int upperBound) {
            this.operand = operand;
            this.upperBound = upperBound;
        }
    }

    public record Route(String from, String to, Trigger trigger, int value) {}

    public record Family(String root, Set<String> members, List<Route> routes) {
        public Family {
            members = Set.copyOf(members);
            routes = List.copyOf(routes);
        }

        /** No priority is inferred when several observed events select different targets. */
        public String target(String current, Predicate<Route> observed) {
            String target = null;
            for (var route : routes) {
                if (!route.from().equals(current) || !observed.test(route)) continue;
                if (target != null && !target.equals(route.to())) return null;
                target = route.to();
            }
            return target;
        }
    }

    private record Input(String from, Trigger trigger, int value) {}

    public static Map<String, Family> decode(byte[] bytes) {
        if (bytes == null) return EMPTY;
        var document = parse(bytes);
        fields(document, "schemaVersion", "families");
        if (integer(document.get("schemaVersion")) != 1) throw bad("unsupported unit form routes");
        var entries = object(document.get("families"));
        if (entries.size() > 4096) throw bad("unit form family budget");

        var families = new TreeMap<String, Family>();
        for (var entry : entries.entrySet()) {
            String root = unitId(entry.getKey());
            var rows = array(entry.getValue());
            if (rows.isEmpty() || rows.size() > 256) throw bad("unit form route budget");
            var routes = new ArrayList<Route>(rows.size());
            var inputs = new HashSet<Input>();
            for (var row : rows) {
                var edge = object(row);
                fields(edge, "from", "to", "event");
                String from = unitId(string(edge.get("from")));
                String to = unitId(string(edge.get("to")));
                if (from.equals(to) || isForeignRoot(from, root, entries) || isForeignRoot(to, root, entries))
                    throw bad("unit form route crosses inventory roots or targets itself");

                var event = object(edge.get("event"));
                var trigger = Trigger.valueOf(string(event.get("kind")).toUpperCase(java.util.Locale.ROOT));
                int value = 0;
                if (trigger == Trigger.MANUAL) {
                    fields(event, "kind");
                } else {
                    fields(event, "kind", trigger.operand);
                    value = integer(event.get(trigger.operand));
                    if (value < 1 || value > trigger.upperBound) throw bad("invalid unit form event operand");
                }

                int key = trigger == Trigger.ELAPSED_IN_FORM ? 0 : value;
                if (!inputs.add(new Input(from, trigger, key))) throw bad("ambiguous unit form route");
                routes.add(new Route(from, to, trigger, value));
            }

            var reached = new LinkedHashSet<String>();
            reached.add(root);
            int previous;
            do {
                previous = reached.size();
                for (var route : routes) {
                    if (reached.contains(route.from())) reached.add(route.to());
                }
            } while (reached.size() != previous);
            if (reached.size() > 64 || routes.stream().anyMatch(route -> !reached.contains(route.from())))
                throw bad("unreachable unit form route or family exceeds 64 members");
            families.put(root, new Family(root, reached, routes));
        }
        return Map.copyOf(families);
    }

    private static boolean isForeignRoot(String id, String root, JsonObject entries) {
        return !root.equals(id) && entries.has(id);
    }

    private static String unitId(String value) {
        if (!value.matches("[1-9][0-9]{0,8}")) throw bad("invalid numeric unit ID");
        return value;
    }

    private UnitFormRoutes() {}
}
