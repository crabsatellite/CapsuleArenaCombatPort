package dev.capsulearena.data;

import dev.capsulearena.ModItems;
import dev.capsulearena.combat.SourceFormDeployment;
import dev.capsulearena.combat.SourceWeaponBank;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Display policy for the workbench and figures, based on the content catalogue. */
public final class CreativeFormVisibility {
    private CreativeFormVisibility() {}

    private static final class Current {
        private static final Set<String> HIDDEN = loadHiddenForms();
    }

    public static boolean hidden(String unitId) {
        return Current.HIDDEN.contains(unitId);
    }

    private static Set<String> loadHiddenForms() {
        var targets = new HashMap<String, String>();
        for (String id : ModItems.PACKAGED_MECH_ITEMS.keySet()) {
            var form = SourceWeaponBank.definition(id);
            targets.put(id, form == null ? "" : form.alternateFormId());
        }
        return hiddenForms(targets, ModItems.catalogInitialForms(), SourceFormDeployment.alternateOrigins().keySet());
    }

    static Set<String> hiddenForms(Map<String, String> targets, Set<String> initialForms, Set<String> deploymentAlternates) {
        var neighbors = new HashMap<String, Set<String>>();
        targets.forEach((form, target) -> {
            if (!form.equals(target) && targets.containsKey(target)) {
                neighbors.computeIfAbsent(form, ignored -> new HashSet<>()).add(target);
                neighbors.computeIfAbsent(target, ignored -> new HashSet<>()).add(form);
            }
        });

        var roots = new HashSet<>(initialForms);
        roots.retainAll(targets.keySet());
        roots.removeAll(deploymentAlternates);
        var reachable = new HashSet<>(roots);
        var pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            for (String related : neighbors.getOrDefault(pending.removeFirst(), Set.of())) {
                if (reachable.add(related)) pending.addLast(related);
            }
        }
        reachable.removeAll(roots);
        reachable.addAll(deploymentAlternates);
        return Set.copyOf(reachable);
    }
}
