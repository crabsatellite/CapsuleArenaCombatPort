package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 6B49E0: two authoritative banks, three normal slots, literal +CEA triplets. */
public final class SourceFunnelLinkVisibility {
    public record Bank(String form, boolean alternate, List<Integer> ammo) {
        public Bank {
            ammo = List.copyOf(ammo);
            if (!form.matches("[0-9]{1,9}") || ammo.size() != 4
                    || ammo.stream().anyMatch(a -> a < 0 || a > Short.MAX_VALUE))
                throw new IllegalArgumentException("invalid visual weapon bank");
        }
        public String encode() {
            return form + ":" + (alternate ? 1 : 0) + ":"
                    + String.join(",", ammo.stream().map(String::valueOf).toList());
        }
    }
    public record Slot(int maximum, boolean enabled, List<String> nodes) {}
    private static final Map<String, Map<Integer, Slot>> PROFILES = load();
    private SourceFunnelLinkVisibility() {}

    public static Map<Integer, Slot> profile(String form) {
        return PROFILES.getOrDefault(form, Map.of());
    }
    public static List<Bank> decode(String raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        try {
            if (raw.length() > 128) return List.of();
            var banks = new ArrayList<Bank>();
            for (String token : raw.split(";", -1)) {
                String[] parts = token.split(":", -1);
                if (parts.length != 3 || !(parts[1].equals("0") || parts[1].equals("1")))
                    return List.of();
                banks.add(new Bank(parts[0], parts[1].equals("1"),
                        Arrays.stream(parts[2].split(",", -1)).map(Integer::parseInt).toList()));
            }
            if (banks.size() > 2 || banks.stream().map(Bank::form).distinct().count() != banks.size()
                    || banks.stream().map(Bank::alternate).distinct().count() != banks.size())
                return List.of();
            return List.copyOf(banks);
        } catch (IllegalArgumentException error) { return List.of(); }
    }
    public static boolean matches(List<Bank> banks, String activeForm, boolean alternate) {
        return banks.stream().anyMatch(b -> b.form().equals(activeForm) && b.alternate() == alternate);
    }

    public static List<SourceWeaponVisibility.Write> writes(List<Bank> banks,
                                                           boolean activeAlternate, int selected) {
        if (selected < 0 || selected >= 3) return List.of();
        var result = new ArrayList<SourceWeaponVisibility.Write>();
        for (boolean alternate : new boolean[]{false, true}) {
            Bank bank = banks.stream().filter(b -> b.alternate() == alternate).findFirst().orElse(null);
            if (bank == null) continue;
            var profile = profile(bank.form());
            for (int slot = 0; slot < 3; slot++) {
                if (alternate == activeAlternate && slot == selected) continue;
                Slot rule = profile.get(slot);
                if (rule == null) continue;
                int ammo = bank.ammo().get(slot);
                // Current corpus has no malformed triplets. Never invent/truncate
                // a native missing list or reinterpret a placeholder as a node.
                // The native error/empty-vector branch returns from the whole
                // refresher; it does not continue into the opposite bank.
                if (!rule.enabled() || ammo > rule.maximum()) return List.copyOf(result);
                for (String node : rule.nodes())
                    if (!node.equals("0")) result.add(new SourceWeaponVisibility.Write(node, false));
                int hidden = (rule.maximum() - ammo) * 3;
                for (int i = 0; i < hidden; i++) {
                    String node = rule.nodes().get(i);
                    if (!node.equals("0")) result.add(new SourceWeaponVisibility.Write(node, true));
                }
            }
        }
        return List.copyOf(result);
    }

    private static Map<String, Map<Integer, Slot>> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/funnel_links.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            var result = new HashMap<String, Map<Integer, Slot>>();
            for (var form : json.getAsJsonObject("profiles").entrySet()) {
                var slots = new HashMap<Integer, Slot>();
                for (var entry : form.getValue().getAsJsonObject().entrySet()) {
                    var p = entry.getValue().getAsJsonObject();
                    slots.put(Integer.parseInt(entry.getKey()), new Slot(p.get("maximum").getAsInt(),
                            p.get("enabled").getAsBoolean(),
                            p.getAsJsonArray("nodes").asList().stream().map(v -> v.getAsString()).toList()));
                }
                result.put(form.getKey(), Map.copyOf(slots));
            }
            return Map.copyOf(result);
        } catch (Exception error) { throw new IllegalStateException("funnel links unavailable", error); }
    }
}
