package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Unit-catalogue stage rules: a form that transforms on its own once its HP-activated
 * skill has latched and its HP is at or below a percentage of its maximum.
 *
 * <p>As the catalogue's stage runtime drives them: only the player's own unit, checked after
 * each skill update, through the ordinary transform request (normal admission still applies).
 * Every form a rule names is managed: a manual request on it is refused unless its rule is
 * eligible, so a final stage never transforms. The content carries the rules already checked
 * against the complete records; original content has none. */
public final class SourceStageRules {
    public record Rule(String source, String target, int skill, int maxHpPercent) {
        /** Integer HP as the unit stores it: hp*100 <= maximum*percent with 0 < hp <= maximum. */
        public boolean eligible(String currentTarget, boolean skillLatched, long hp, long maximum) {
            return target.equals(currentTarget) && skillLatched && maximum > 0 && hp > 0 && hp <= maximum
                    && hp * 100 <= maximum * maxHpPercent;
        }
    }

    private static final String PATH = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/stage_rules.json");
    private static volatile Table table;

    private record Table(Map<String, Rule> rules, Set<String> managed) {}

    private SourceStageRules() {}

    public static Rule rule(String form) {
        return load().rules().get(form);
    }

    public static boolean managed(String form) {
        return load().managed().contains(form);
    }

    private static Table load() {
        var current = table;
        if (current != null) return current;
        synchronized (SourceStageRules.class) {
            if (table != null) return table;
            var rules = new HashMap<String, Rule>();
            var managed = new HashSet<String>();
            try (var stream = dev.capsulearena.content.PrivateContentStreams.open(PATH)) {
                if (stream != null) {
                    var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                    if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("stage rule schema");
                    for (var element : root.getAsJsonArray("rules")) {
                        var row = element.getAsJsonObject();
                        var rule = new Rule(row.get("source").getAsString(), row.get("target").getAsString(),
                                row.get("skill").getAsInt(), row.get("maxHpPercent").getAsInt());
                        if (rule.source().equals(rule.target()) || rule.maxHpPercent() < 1 || rule.maxHpPercent() > 99
                                || rules.put(rule.source(), rule) != null)
                            throw new IllegalStateException("invalid stage rule " + rule);
                        managed.add(rule.source());
                        managed.add(rule.target());
                    }
                }
            } catch (java.io.IOException error) {
                throw new IllegalStateException("stage rules unreadable", error);
            }
            table = new Table(Map.copyOf(rules), Set.copyOf(managed));
            return table;
        }
    }
}
