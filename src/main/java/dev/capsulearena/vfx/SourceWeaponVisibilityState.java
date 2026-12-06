package dev.capsulearena.vfx;

import java.util.List;
import java.util.Set;
import dev.capsulearena.combat.SourceFunnelDeployment;
import dev.capsulearena.combat.SourceWeaponNodeScripts;

/** One entity/model instance, never a mutable mask shared by all matching mechs. */
public final class SourceWeaponVisibilityState {
    private final List<SourceWeaponVisibility.Node> hierarchy;
    private SourceWeaponVisibility.Mask mask = new SourceWeaponVisibility.Mask(Set.of(), Set.of());
    private String form = "";
    private int selected = -9, ammo = -9;
    private boolean alternate;
    private List<SourceFunnelLinkVisibility.Bank> banks = List.of();
    private long scriptEpoch = -1;
    private int scriptConsumed;
    private String scriptWire = "";
    /** This client's own current selection (+0x240) after a call only its cinematic role ran, or -1
     * while it follows the replicated selection. */
    private int roleSelection = -1;
    /** A replicated selection this client had already made through its role: on this client the
     * replicated call is a same-slot call, so its stamp is not applied again. */
    private int absorbedSelection = -1;
    private int absorbedSelectionChanges;
    private boolean shieldCrashed;
    private String shieldNodes = "";
    private boolean beamMantleDepleted;
    private List<String> beamMantleNodes = List.of();

    public SourceWeaponVisibilityState(List<SourceWeaponVisibility.Node> hierarchy) {
        this.hierarchy = List.copyOf(hierarchy);
    }
    /** OBS HIDE/SHOW call the same CModel::SetNodeHide writer as weapon groups. */
    public void writeObs(String nodes, boolean visible) {
        if (nodes == null || nodes.isEmpty()) return;
        mask = SourceWeaponVisibility.write(mask,
                List.of(new SourceWeaponVisibility.Write(nodes, !visible)), hierarchy);
    }
    public SourceWeaponVisibility.Mask snapshot() { return mask; }
    /** 6798F0 forces the new active model's display selection, even on a same-slot return. */
    public void invalidateSelection() { selected = -9; }

    /** Maintain 0x0067BC70 / 0x0067BE90 broken-shield hiding across weapon-slot changes. */
    public boolean updateShieldCrash(String nodes, boolean crashed) {
        String normalized = nodes == null ? "" : nodes;
        if (this.shieldCrashed == crashed && this.shieldNodes.equals(normalized)) return false;
        if (this.shieldCrashed && !crashed && !this.shieldNodes.isEmpty()) {
            mask = SourceWeaponVisibility.write(mask,
                    List.of(new SourceWeaponVisibility.Write(this.shieldNodes, false)), hierarchy);
            invalidateSelection();
        }
        this.shieldCrashed = crashed;
        this.shieldNodes = normalized;
        if (crashed && !normalized.isEmpty()) {
            mask = SourceWeaponVisibility.hide(mask, List.of(normalized), hierarchy);
        }
        return true;
    }

    /** Hide or reveal beam-mantle cloak nodes across weapon-slot and form updates. */
    public boolean updateBeamMantle(List<String> nodes, boolean depleted) {
        List<String> normalized = nodes == null ? List.of() : List.copyOf(nodes);
        if (this.beamMantleDepleted == depleted && this.beamMantleNodes.equals(normalized)) return false;
        if ((this.beamMantleDepleted && !depleted || !this.beamMantleNodes.equals(normalized))
                && !this.beamMantleNodes.isEmpty()) {
            mask = SourceWeaponVisibility.write(mask,
                    this.beamMantleNodes.stream().map(n -> new SourceWeaponVisibility.Write(n, false)).toList(),
                    hierarchy);
            invalidateSelection();
        }
        this.beamMantleDepleted = depleted;
        this.beamMantleNodes = normalized;
        if (depleted && !normalized.isEmpty()) {
            mask = SourceWeaponVisibility.hide(mask, normalized, hierarchy);
        }
        return true;
    }

    /** Drain replicated writes once, in their source call order, before this frame's OBS events. */
    public void consumeScript(String wire, String form) {
        if (wire == null || wire.isEmpty() || wire.equals(scriptWire)) return;
        var snapshot = SourceWeaponNodeScripts.decode(wire);
        if (snapshot == null || !form.equals(snapshot.form())) return;
        var profile = SourceWeaponNodeScripts.profile(form, snapshot.slot(), snapshot.sourceWeaponId());
        if (profile == null) throw new IllegalStateException("unattributed weapon-node snapshot");
        if (scriptEpoch != snapshot.epoch()) {
            scriptEpoch = snapshot.epoch(); scriptConsumed = 0;
        }
        if (snapshot.stamps().size() < scriptConsumed
                || snapshot.stamps().size() > profile.events().size())
            throw new IllegalStateException("weapon-node journal truncated/overflowed");
        for (; scriptConsumed < snapshot.stamps().size(); scriptConsumed++) {
            var stamp = snapshot.stamps().get(scriptConsumed);
            var event = profile.events().get(stamp.eventIndex());
            if (event.operation().equals("ChangeWeapon")) {
                // Same-slot source calls have false force/reselect flags: no
                // refresh, so a later OBS SHOW/HIDE is not silently overwritten.
                if (stamp.selectionChanged()) {
                    if (stamp.selectedSlot() != event.targetSlot())
                        throw new IllegalStateException("script weapon selection identity drift");
                    // A selection this client's role already made is a same-slot call here.
                    if (absorbedSelection != stamp.selectedSlot() && roleSelection != stamp.selectedSlot()) {
                        applyScriptSelection(form, stamp.selectedSlot(), stamp.ammoCurrent(), stamp.ammoCapacity());
                        roleSelection = -1;
                    }
                    absorbedSelection = -1;
                }
            } else {
                applyScriptEvent(form, profile.groupCount(), stamp.selectedSlot(), event.operation(), event.nodes());
            }
        }
        scriptWire = wire;
    }

    /**
     * A ChangeWeapon only this client's cinematic role ran (6B9600 with Lua's three false flags):
     * it moves this client's own selection and its node groups and sends nothing, so the
     * replicated selection does not follow. Returns whether the selection was accepted (a change),
     * which also resets the selection's effects.
     */
    public boolean applyRoleSelection(String form, int requested, int groupCount,
                                      java.util.function.IntUnaryOperator ammo,
                                      java.util.function.IntUnaryOperator capacity) {
        int current = roleSelection >= 0 ? roleSelection : selected;
        if (current < 0 || current > 3) return false;
        int next = dev.capsulearena.combat.SourceCinematicWeaponSource.selectExplicit(
                current, requested, groupCount, true);
        if (next == current) return false;
        roleSelection = next;
        applyScriptSelection(form, next, ammo.applyAsInt(next), capacity.applyAsInt(next));
        return true;
    }

    /** A node call only this client's cinematic role ran, against this client's own selection. */
    public void applyRoleNodeEvent(String form, int groupCount, String operation, String nodes) {
        applyScriptEvent(form, groupCount, roleSelection >= 0 ? roleSelection : selected, operation, nodes);
    }

    /** The cinematic ended: this client follows the replicated selection again. */
    public void endRoleSelection() {
        roleSelection = -1;
        absorbedSelection = -1;
    }

    /** Replicated selection changes this client had already made (no effect reset for them). */
    public int takeAbsorbedSelectionChanges() {
        int value = absorbedSelectionChanges;
        absorbedSelectionChanges = 0;
        return value;
    }

    public void applyScriptSelection(String form, int selected, int ammo, int capacity) {
        mask = SourceWeaponVisibility.select(mask, form, selected, hierarchy);
        if (ammo >= 0) mask = SourceWeaponVisibility.hide(mask,
                SourceFunnelDeployment.hiddenNodes(form, selected, ammo, capacity), hierarchy);
        if (SourceFunnelLinkVisibility.matches(banks, form, alternate))
            mask = SourceWeaponVisibility.write(mask,
                    SourceFunnelLinkVisibility.writes(banks, alternate, selected), hierarchy);
        applyBrokenShieldHide();
    }

    public void applyScriptEvent(String form, int groupCount, int selected, String operation, String nodes) {
        var groups = SourceWeaponVisibility.groups(form);
        var writes = new java.util.ArrayList<SourceWeaponVisibility.Write>();
        if (groupCount < 0 || groupCount > groups.size()) throw new IllegalArgumentException("source group count");
        if ("ChangeWeaponNode".equals(operation)) {
            for (int i = 0; i < groupCount; i++)
                writes.add(new SourceWeaponVisibility.Write(groups.get(i), true));
            writes.add(new SourceWeaponVisibility.Write(nodes, false));
        } else if ("RestoreWeaponNode".equals(operation)) {
            writes.add(new SourceWeaponVisibility.Write(nodes, true));
            if (selected < 0 || selected >= groups.size()) throw new IllegalArgumentException("source selected group");
            writes.add(new SourceWeaponVisibility.Write(groups.get(selected), false));
        } else throw new IllegalArgumentException("unknown source node operation");
        mask = SourceWeaponVisibility.write(mask, writes, hierarchy);
        applyBrokenShieldHide();
    }

    private void applyBrokenShieldHide() {
        if (shieldCrashed && !shieldNodes.isEmpty()) {
            mask = SourceWeaponVisibility.hide(mask, List.of(shieldNodes), hierarchy);
        }
        if (beamMantleDepleted && !beamMantleNodes.isEmpty()) {
            mask = SourceWeaponVisibility.hide(mask, beamMantleNodes, hierarchy);
        }
    }

    public SourceWeaponVisibility.Mask update(String form, int selected, int ammo, int capacity,
                                              List<SourceFunnelLinkVisibility.Bank> banks,
                                              boolean alternate) {
        boolean selectionChanged = !this.form.equals(form) || this.selected != selected;
        if (selectionChanged && this.form.equals(form) && roleSelection >= 0) {
            // This client's role already selected it: here the replicated call is a same-slot
            // call (6B9600 returns before any write). Otherwise it moves this client too.
            if (roleSelection == selected) {
                selectionChanged = false;
                absorbedSelection = selected;
                absorbedSelectionChanges++;
            }
            roleSelection = -1;
        }
        boolean bankChanged = !this.banks.equals(banks) || this.alternate != alternate;
        // 6B0A70 owns display selection. Ordinary ammo packets do not replay
        // its hide-four/show-current program: that erases intervening OBS/SCP
        // HIDE (unit 11063 thrown axes at5/11) before the authored SHOW at29.
        // Keep the separately attributed funnel deployment/recovery consumer.
        boolean funnelAmmoRefresh = this.ammo != ammo && !SourceFunnelDeployment.nodes(form, selected).isEmpty();
        boolean groupRefreshed = selectionChanged || funnelAmmoRefresh;
        if (groupRefreshed) {
            mask = selectionChanged ? SourceWeaponVisibility.select(mask, form, selected, hierarchy)
                    : SourceWeaponVisibility.refresh(mask, SourceWeaponVisibility.groups(form), selected, hierarchy);
            if (ammo >= 0) mask = SourceWeaponVisibility.hide(mask,
                    SourceFunnelDeployment.hiddenNodes(form, selected, ammo, capacity), hierarchy);
        }
        // Native link writes follow display-group writes. The active HUD and
        // two-bank snapshot can replicate on different ticks; a later HUD-only
        // group refresh must not reveal links already hidden by those banks.
        if ((groupRefreshed || bankChanged)
                && SourceFunnelLinkVisibility.matches(banks, form, alternate))
            mask = SourceWeaponVisibility.write(mask,
                    SourceFunnelLinkVisibility.writes(banks, alternate, selected), hierarchy);
        applyBrokenShieldHide();
        this.form = form; this.selected = selected; this.ammo = ammo;
        this.banks = banks; this.alternate = alternate;
        return mask;
    }

}
