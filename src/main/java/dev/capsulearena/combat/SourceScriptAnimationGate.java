package dev.capsulearena.combat;

import com.google.gson.JsonObject;
import java.util.*;

/**
 * Join literal ChangeAnim PCs to the server's occurrence-preserving action clock.
 * This is a 20 Hz replication adapter for native handle+completion-event admission,
 * not another animation timer. Repeated action names are never used as identity.
 */
public record SourceScriptAnimationGate(String function, String prototypeSha256,
                                        List<Action> actions) {
    public static final SourceScriptAnimationGate NONE =
            new SourceScriptAnimationGate("", "", List.of());
    public record Action(int index, int callPc, String name, String token) {}

    public boolean declared() { return !actions.isEmpty(); }

    public boolean completed(int callPc, String name, String currentToken, int tailRemaining) {
        Action requested = actions.stream().filter(a -> a.callPc() == callPc)
                .findFirst().orElseThrow(() -> new IllegalStateException("unattributed script action PC " + callPc));
        if (!requested.name().equals(name))
            throw new IllegalStateException("script action PC/name mismatch");
        int current = actions.stream().filter(a -> a.token().equals(currentToken))
                .mapToInt(Action::index).findFirst().orElse(-1);
        return current > requested.index()
                || current == requested.index() && current == actions.size() - 1 && tailRemaining > 0;
    }

    public static SourceScriptAnimationGate fromWeapon(JsonObject weapon) {
        if (!weapon.has("sourceScriptExecutionTimeline")
                || !weapon.has("sourceScriptAnimationSequence")) return NONE;
        JsonObject timeline = weapon.getAsJsonObject("sourceScriptExecutionTimeline");
        if (!"source-literal-script-post-animation-hold-consumed".equals(
                timeline.get("runtimeStatus").getAsString())) return NONE;
        String family = weapon.get("sourceSpecialAttackFamily").getAsString();
        String base = switch (family) {
            case "special_melee" -> "sp_melee";
            case "special_ranged" -> "sp_ranged";
            default -> "";
        };
        if (base.isEmpty()) return NONE; // Map/Rush have different native callers.
        var sequence = timeline.getAsJsonArray("actionSequence");
        var resolved = weapon.getAsJsonArray("sourceScriptAnimationSequence");
        var animations = weapon.getAsJsonObject("animations");
        if (sequence.size() != resolved.size() || sequence.isEmpty())
            throw new IllegalStateException("script action gate sequence mismatch");
        List<Action> actions = new ArrayList<>();
        for (int i = 0; i < sequence.size(); i++) {
            var source = sequence.get(i).getAsJsonObject();
            var asset = resolved.get(i).getAsJsonObject();
            String token = base + "_script" + (i + 1);
            if (i == 0 && !animations.has(token)) token = base;
            if (source.get("index").getAsInt() != i || asset.get("index").getAsInt() != i
                    || !source.get("sourceAction").equals(asset.get("action"))
                    || source.get("actionCallPc").getAsInt() != asset.get("callPc").getAsInt()
                    || !animations.has(token) || !animations.get(token).equals(asset.get("animationId")))
                throw new IllegalStateException("script action gate literal carrier mismatch");
            actions.add(new Action(i, source.get("actionCallPc").getAsInt(),
                    source.get("sourceAction").getAsString(), token));
        }
        return new SourceScriptAnimationGate(timeline.get("scriptFunction").getAsString(),
                timeline.get("scriptPrototypeSha256").getAsString(), List.copyOf(actions));
    }
}
