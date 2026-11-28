package dev.capsulearena.client.render;

import dev.capsulearena.combat.SourceWeaponNodeScripts;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.vfx.SourceWeaponVisibilityState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Weapon-node calls that only this client's cinematic role runs. A cinematic script can branch on
 * IsLocalPlayer / IsTargetLocalPlayerRanged and call ChangeWeapon (6B9600) on the caster's and the
 * target's own clients only. 6B9600 sends nothing, so the server, which replays the script as a
 * third-party observer, never replicates such a call. The special camera's role replay reports
 * them here, and the renderer applies them to this client's copy of the caster after the
 * replicated script. Client thread only.
 */
public final class SourceRoleWeaponNodeCalls {
    private record Call(int sourceWeaponId, int callPc) {}
    private static final Map<Integer, List<Call>> PENDING = new HashMap<>();
    private static final Map<Integer, List<Integer>> APPLIED = new HashMap<>();

    private SourceRoleWeaponNodeCalls() {}

    /** Calls this client's role ran in one source update that the replicated timeline does not hold. */
    public static void report(int actorId, int sourceWeaponId, List<Integer> callPcs) {
        if (callPcs.isEmpty()) return;
        var pending = PENDING.computeIfAbsent(actorId, ignored -> new ArrayList<>());
        for (int pc : callPcs) pending.add(new Call(sourceWeaponId, pc));
    }

    /** Applies the reported calls in order; returns whether a selection change was accepted. */
    public static boolean apply(UnitEntity entity, String form, SourceWeaponVisibilityState visibility) {
        var calls = PENDING.remove(entity.getId());
        if (calls == null) return false;
        boolean accepted = false;
        for (var call : calls) {
            var profile = SourceWeaponNodeScripts.profile(form, 3, call.sourceWeaponId());
            if (profile == null) throw new IllegalStateException("unattributed role weapon-node call pc=" + call.callPc());
            for (var event : profile.events()) {
                if (!event.timing().equals("cinematic-call") || event.callPc() != call.callPc()) continue;
                if (event.operation().equals("ChangeWeapon")) {
                    accepted |= visibility.applyRoleSelection(form, event.targetSlot(), profile.groupCount(),
                            entity::getSyncedWeaponHudAmmoCurrent, entity::getSyncedWeaponHudAmmoMax);
                } else {
                    visibility.applyRoleNodeEvent(form, profile.groupCount(), event.operation(), event.nodes());
                }
                if (Boolean.getBoolean("capsulearena.tests.enabled"))
                    APPLIED.computeIfAbsent(entity.getId(), ignored -> new ArrayList<>()).add(call.callPc());
            }
        }
        return accepted;
    }

    /** Test observation: role-only call PCs this client applied to an actor. */
    public static List<Integer> applied(int actorId) {
        return List.copyOf(APPLIED.getOrDefault(actorId, List.of()));
    }

    public static void resetForTests() {
        PENDING.clear();
        APPLIED.clear();
    }
}
