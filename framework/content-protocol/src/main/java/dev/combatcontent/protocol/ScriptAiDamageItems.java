package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.LinkedHashSet;
import java.util.Set;

import static dev.combatcontent.protocol.ProtocolJson.*;

/** Optional response to confirmed HP loss. Item identities and budgets come from the pack. */
public record ScriptAiDamageItems(int closeItem, int focusItem, Set<Integer> closeRangeTypes,
                                  int focusWindowSeconds, int pendingSeconds, int retrySeconds) {
    public static final String GLOBAL = "damageItems";

    public ScriptAiDamageItems {
        closeRangeTypes = Set.copyOf(closeRangeTypes);
        if (closeItem <= 0 || focusItem <= 0 || closeItem == focusItem
                || closeRangeTypes.isEmpty() || closeRangeTypes.stream().anyMatch(n -> n < 1 || n > 255)
                || focusWindowSeconds < 1 || focusWindowSeconds > 60
                || pendingSeconds < 1 || pendingSeconds > 60
                || retrySeconds < 1 || retrySeconds > pendingSeconds)
            throw bad("invalid AI damage item rules");
    }

    public static ScriptAiDamageItems fromGlobals(JsonObject globals) {
        if (!globals.has(GLOBAL)) return null;
        var policy = object(globals.get(GLOBAL));
        fields(policy, "closeItem", "focusItem", "closeRangeTypes", "focusWindowSeconds", "pendingSeconds", "retrySeconds");
        var ranges = new LinkedHashSet<Integer>();
        for (var value : array(policy.get("closeRangeTypes"))) {
            if (!ranges.add(integer(value))) throw bad("duplicate AI damage item range");
        }
        return new ScriptAiDamageItems(integer(policy.get("closeItem")), integer(policy.get("focusItem")),
                ranges, integer(policy.get("focusWindowSeconds")), integer(policy.get("pendingSeconds")),
                integer(policy.get("retrySeconds")));
    }
}
