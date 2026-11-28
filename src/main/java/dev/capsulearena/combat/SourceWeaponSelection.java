package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** original client 6B8A50/6B5FD0/6B6130. Not an animation on every hotbar change. */
public final class SourceWeaponSelection {
    /** One form's selection profile: its swap animation and, when set, that the shooting-out
     * entry 0x6B1A70 queues neutral at once (the presentation still loads its action). */
    public record Swap(String animation, int frames, boolean neutralAtShootingOut) {
        public boolean present() { return !animation.isBlank() && frames > 0; }
        public int ticks() { return ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(frames, 3.0f); }
    }
    private static final Swap NO_PROFILE = new Swap("", 0, false);
    private static final Map<String, Swap> SWAPS = load();
    private SourceWeaponSelection() {}
    public static Swap swap(String unitId) { return SWAPS.getOrDefault(unitId, NO_PROFILE); }
    public static int pilotInputSlot(int hotbar, int selected, AttackState state) {
        int item = SourceCombatItemRegistry.ITEM_ACTION_SLOT;
        if (hotbar == item) return item;
        return hotbar >= 0 && hotbar < item && !SourceSniperControl.blocksWeaponSelection(state)
                ? hotbar : selected;
    }
    /** Admission is checked before releasing an action, not after sheath. */
    public static boolean admitsDestination(WeaponSlot slot) {
        return slot != null && slot.isEnabled()
                && (slot.getDeliveryKind() != WeaponDeliveryKind.FUNNEL || slot.getAmmoCurrent() > 0);
    }
    /** Native+218 contact window; no pre-contact, special or hurt cancellation. */
    public static boolean canSheathMelee(AttackState state, int continuationTicks) {
        return state == AttackState.MELEE_ATTACK && continuationTicks > 0;
    }
    public static boolean playSwap(int current, int destination, int movementState) {
        return current != destination && destination == 0
                && movementState != 11 && movementState != 12 && movementState != 13;
    }
    public static boolean playFunnelOut(boolean funnel, boolean waitedForSwap,
                                        int movementState, int ownerStatus) {
        if (!funnel) return false;
        if (waitedForSwap && movementState != 11 && movementState != 12 && movementState != 13)
            return true;
        return movementState != 12 && movementState != 13 && ownerStatus == 1;
    }
    /** 6B1A70: the form's profile declares that its shooting-out entry queues neutral. */
    public static boolean immediatelyNeutral(String unitId) {
        return swap(unitId).neutralAtShootingOut();
    }
    /** 6B1A70 skips MOVE/JUMP STOP when the literal MOVE state is 14. */
    public static boolean takesMovementControl(int movementState) {
        return movementState != 14;
    }
    private static Map<String, Swap> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_selection.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, Swap> result = new HashMap<>();
            for (var e : root.getAsJsonObject("profiles").entrySet()) {
                var p = e.getValue().getAsJsonObject();
                boolean neutral = p.has("neutralAtShootingOut") && p.get("neutralAtShootingOut").getAsBoolean();
                result.put(e.getKey(), new Swap(p.get("animation").getAsString(), p.get("frames").getAsInt(), neutral));
            }
            return Map.copyOf(result);
        } catch (Exception error) { throw new IllegalStateException("weapon selection source unavailable", error); }
    }
}
