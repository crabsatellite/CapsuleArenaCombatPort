package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import dev.combatcontent.kernel.MagazineRecharge;

/** Literal +7B/+7E policy in 6B6570, after the caller resolves inhibition/modifiers. */
public final class SourceWeaponReload {
    public static final int UPDATES_PER_TICK = 3;
    public record State(int ammo, float accumulator) {}
    public record Definition(int modeRaw, int thresholdRaw) {
        public Definition {
            if ((modeRaw != 0 && modeRaw != 1) || thresholdRaw < 0)
                throw new IllegalArgumentException("unsupported source reload policy");
        }

        public State advance(int ammo, int capacity, float accumulator, float increment) {
            var state = MagazineRecharge.advance(policy(),ammo,capacity,accumulator,increment);
            return new State(state.ammo(),state.accumulator());
        }
        public MagazineRecharge.Policy policy() {
            return new MagazineRecharge.Policy(modeRaw == 0 ? MagazineRecharge.Mode.PER_ROUND : MagazineRecharge.Mode.EMPTY_MAGAZINE,
                    thresholdRaw,UPDATES_PER_TICK,MagazineRecharge.Overflow.DISCARD,MagazineRecharge.Full.KEEP);
        }
    }

    private static final Map<Integer, Definition> DEFINITIONS = load();
    private SourceWeaponReload() {}

    public static Definition definition(int weaponId) {
        var definition = DEFINITIONS.get(weaponId);
        if (definition == null)
            throw new IllegalArgumentException("missing source reload weapon " + weaponId);
        return definition;
    }

    private static Map<Integer, Definition> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_reload.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (root.get("sourceUpdatesPerMinecraftTick").getAsInt() != UPDATES_PER_TICK)
                throw new IllegalStateException("reload timebase drift");
            var result = new HashMap<Integer, Definition>();
            for (var entry : root.getAsJsonObject("profiles").entrySet()) {
                var value = entry.getValue().getAsJsonObject();
                result.put(Integer.parseInt(entry.getKey()), new Definition(
                        value.get("modeRaw").getAsInt(), value.get("thresholdRaw").getAsInt()));
            }
            return Map.copyOf(result);
        } catch (Exception error) {
            throw new IllegalStateException("source reload definitions unavailable", error);
        }
    }
}
