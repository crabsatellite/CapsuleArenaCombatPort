package dev.combatcontent.protocol;

import com.google.gson.JsonObject;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Optional source level and weapon-role equipment presets, scoped to a bot life. */
public record ScriptAiLoadout(int level, Part ranged, Part melee) {
    public static final String GLOBAL = "unitLoadout";

    public record Part(int skillId, int minimumSp) {
        public Part {
            if (skillId <= 0 || minimumSp < 0 || minimumSp > 30_000)
                throw bad("invalid AI equipment preset");
        }
    }

    public ScriptAiLoadout {
        if (level < 1 || level > 255 || (ranged == null) != (melee == null))
            throw bad("invalid AI loadout");
    }

    public Part part(boolean meleeRole) {
        return meleeRole ? melee : ranged;
    }

    public static ScriptAiLoadout fromGlobals(JsonObject globals) {
        if (!globals.has(GLOBAL)) return null;
        var row = object(globals.get(GLOBAL));
        if (!row.has("parts")) {
            fields(row, "level");
            return new ScriptAiLoadout(integer(row.get("level")), null, null);
        }
        fields(row, "level", "parts");
        var parts = object(row.get("parts"));
        fields(parts, "ranged", "melee");
        return new ScriptAiLoadout(integer(row.get("level")), readPart(parts, "ranged"), readPart(parts, "melee"));
    }

    private static Part readPart(JsonObject parts, String role) {
        var row = object(parts.get(role));
        fields(row, "skillId", "minimumSp");
        return new Part(integer(row.get("skillId")), integer(row.get("minimumSp")));
    }
}
