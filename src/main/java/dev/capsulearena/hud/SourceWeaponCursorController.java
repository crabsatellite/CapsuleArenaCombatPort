package dev.capsulearena.hud;

import java.util.HashMap;
import java.util.Map;

/** Active native cursor objects persist across slot/form changes, update only while active. */
public final class SourceWeaponCursorController {
    private final Map<String, SourceWeaponCursorState> states = new HashMap<>();
    private int carrier = Integer.MIN_VALUE;
    private String activeKey = "";
    private boolean activeSpecial;
    private double sourceClock = Double.NaN;
    private static final double STEP_MS = 1000.0 / 60.0;
    private int funnelSequence;
    private boolean funnelAccepted = true;

    public SourceWeaponCursorState.Snapshot advance(
            int entityId, String form, int slot, int weaponId,
            SourceWeaponCursorRegistry.Profile profile, double milliseconds,
            boolean acquired, boolean scoped) {
        return advance(entityId, form, slot, weaponId, profile, milliseconds, acquired, scoped, 0, true);
    }

    public SourceWeaponCursorState.Snapshot advance(
            int entityId, String form, int slot, int weaponId,
            SourceWeaponCursorRegistry.Profile profile, double milliseconds,
            boolean acquired, boolean scoped, int requestSequence, boolean requestAccepted) {
        if (!Double.isFinite(milliseconds)) throw new IllegalArgumentException("nonfinite clock");
        if (carrier != entityId || milliseconds + 1e-7 < sourceClock) {
            clear();
            carrier = entityId;
        }
        if (Double.isNaN(sourceClock)) sourceClock = milliseconds;
        // Broadcast only on a real source event. Applying the latched false
        // every render would undo type8's internal 61-update rearm forever.
        if (requestSequence != funnelSequence) {
            funnelSequence = requestSequence;
            funnelAccepted = requestAccepted;
            states.values().forEach(state -> state.funnelResult(requestAccepted));
        }
        // Native scope is its own +210 object; it must not advance the normal
        // weapon cursor invisibly while scoped.
        String key = scoped ? "scope" : form + ":" + slot + ":" + weaponId;
        var selectedProfile = scoped ? new SourceWeaponCursorRegistry.Profile(9, false) : profile;
        if (!activeKey.equals(key)) {
            if (activeSpecial && states.containsKey(activeKey)) states.get(activeKey).special(false);
            activeKey = key;
            activeSpecial = !scoped && slot == 3;
            if (selectedProfile != null) {
                var selected = states.computeIfAbsent(key, ignored -> {
                    var state = new SourceWeaponCursorState(selectedProfile);
                    state.funnelResult(funnelAccepted);
                    return state;
                });
                if (activeSpecial) selected.special(true);
            }
        }
        int elapsed = (int) Math.floor((milliseconds - sourceClock + 1e-7) / STEP_MS);
        sourceClock += Math.max(0, elapsed) * STEP_MS;
        var active = states.get(key);
        if (active == null) return null;
        for (int i = 0; i < Math.min(3600, elapsed); i++) active.update(acquired);
        return active.snapshot(scoped);
    }

    public void clear() {
        states.clear();
        carrier = Integer.MIN_VALUE;
        activeKey = "";
        activeSpecial = false;
        sourceClock = Double.NaN;
        funnelSequence = 0;
        funnelAccepted = true;
    }
}
