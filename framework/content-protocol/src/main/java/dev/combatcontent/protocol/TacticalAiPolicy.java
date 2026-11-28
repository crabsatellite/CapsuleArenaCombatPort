package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.Set;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** A data-only controller profile. Hosts supply observations and execute admitted inputs. */
public record TacticalAiPolicy(ContentId id, String difficulty, String targeting,
        int attackIntervalMs, int memoryMs, int strafeSwitchMs, int jumpMs, int jumpCooldownMs,
        int repathMs, int maxLeadMs, float boostReserve, float retreatFraction,
        boolean strafe, boolean evade, boolean jump, boolean predict, boolean transform,
        String specials) {
    public static final String PROFILE = "combatcontent:tactical-ai/1";

    public TacticalAiPolicy {
        java.util.Objects.requireNonNull(id);
        if (!Set.of("easy", "medium", "hard").contains(difficulty)
                || !Set.of("nearest", "opportunity").contains(targeting)
                || !Set.of("never", "defensive", "opportunity").contains(specials))
            throw bad("unsupported tactical AI selector");
        if (attackIntervalMs < 0 || attackIntervalMs > 10_000 || memoryMs < 0 || memoryMs > 10_000
                || strafeSwitchMs < 50 || strafeSwitchMs > 10_000 || jumpMs < 0 || jumpMs > 1500
                || jumpCooldownMs < jumpMs || jumpCooldownMs > 10_000
                || repathMs < 50 || repathMs > 5000 || maxLeadMs < 0 || maxLeadMs > 5000
                || !Float.isFinite(boostReserve) || boostReserve < 0 || boostReserve > 1
                || !Float.isFinite(retreatFraction) || retreatFraction < 0 || retreatFraction > 1)
            throw bad("tactical AI timing or movement bounds");
    }

    public static TacticalAiPolicy decode(HostDataDocument document) {
        if (!PROFILE.equals(document.profile())) throw bad("unsupported AI profile");
        var r = document.data();
        fields(r, "difficulty", "targeting", "attackIntervalMs", "memoryMs", "strafeSwitchMs",
                "jumpMs", "jumpCooldownMs", "repathMs", "maxLeadMs", "boostReserve",
                "retreatFraction", "strafe", "evade", "jump", "predict", "transform", "specials");
        return new TacticalAiPolicy(document.id(), string(r.get("difficulty")), string(r.get("targeting")),
                integer(r.get("attackIntervalMs")), integer(r.get("memoryMs")), integer(r.get("strafeSwitchMs")),
                integer(r.get("jumpMs")), integer(r.get("jumpCooldownMs")), integer(r.get("repathMs")),
                integer(r.get("maxLeadMs")), number(r.get("boostReserve")), number(r.get("retreatFraction")),
                flag(r, "strafe"), flag(r, "evade"), flag(r, "jump"), flag(r, "predict"),
                flag(r, "transform"), string(r.get("specials")));
    }

    private static boolean flag(JsonObject data, String name) {
        var value = data.get(name);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw bad("AI capability must be boolean: " + name);
        return value.getAsBoolean();
    }

    public HostDataDocument document() {
        var r = new JsonObject();
        r.addProperty("difficulty", difficulty); r.addProperty("targeting", targeting);
        r.addProperty("attackIntervalMs", attackIntervalMs); r.addProperty("memoryMs", memoryMs);
        r.addProperty("strafeSwitchMs", strafeSwitchMs); r.addProperty("jumpMs", jumpMs);
        r.addProperty("jumpCooldownMs", jumpCooldownMs); r.addProperty("repathMs", repathMs);
        r.addProperty("maxLeadMs", maxLeadMs); r.addProperty("boostReserve", boostReserve);
        r.addProperty("retreatFraction", retreatFraction); r.addProperty("strafe", strafe);
        r.addProperty("evade", evade); r.addProperty("jump", jump); r.addProperty("predict", predict);
        r.addProperty("transform", transform); r.addProperty("specials", specials);
        return new HostDataDocument(id, PROFILE, r);
    }
}
