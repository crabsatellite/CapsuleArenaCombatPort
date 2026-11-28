package dev.combatcontent.runtime;

import dev.combatcontent.protocol.TacticalAiPolicy;
import java.util.Comparator;
import java.util.List;

/** Capability decisions only. Movement, hit tests, resources and action clocks belong to the host. */
public final class TacticalAiPlanner {
    public record Weapon(int slot, boolean melee, boolean movingShot, double range,
                         double damage, double cycleMs, boolean ammunition, boolean ready) {
        public Weapon {
            if (slot < 0 || slot > 3 || !Double.isFinite(range) || range <= 0
                    || !Double.isFinite(damage) || damage < 0 || !Double.isFinite(cycleMs) || cycleMs < 0)
                throw new IllegalArgumentException("invalid observed AI weapon");
        }
    }
    public record Target(int id, double distance, double hp, boolean visible, boolean protectedState) {
        public Target {
            if (id < 0 || !Double.isFinite(distance) || distance < 0 || !Double.isFinite(hp) || hp < 0)
                throw new IllegalArgumentException("invalid observed AI target");
        }
    }
    private TacticalAiPlanner() {}

    public static Target target(TacticalAiPolicy policy, List<Target> targets, List<Weapon> weapons) {
        var eligible = targets.stream().filter(t -> t.visible() && !t.protectedState()).toList();
        var nearest = eligible.stream().min(Comparator.comparingDouble(Target::distance).thenComparingInt(Target::id)).orElse(null);
        if (nearest == null || policy.targeting().equals("nearest")) return nearest;
        return eligible.stream().filter(t -> weapons.stream().anyMatch(w -> w.slot() < 3 && w.ammunition()
                        && t.distance() <= w.range()))
                .min(Comparator.comparingDouble(Target::hp).thenComparingDouble(Target::distance).thenComparingInt(Target::id))
                .orElse(nearest);
    }

    public static Weapon weapon(TacticalAiPolicy policy, Target target, int selected, List<Weapon> weapons) {
        if (target == null) return null;
        var ordinary = weapons.stream().filter(w -> w.slot() < 3 && w.ammunition()).toList();
        if (policy.difficulty().equals("easy")) {
            var melee = ordinary.stream().filter(w -> w.melee() && target.distance() <= w.range())
                    .findFirst().orElse(null);
            if (melee != null) return melee;
            return ordinary.stream().filter(w -> !w.melee())
                    .max(Comparator.comparingDouble(Weapon::range).thenComparingInt(w -> -w.slot()))
                    .orElse(ordinary.isEmpty() ? null : ordinary.getFirst());
        }
        var best = ordinary.stream().max(Comparator.comparingInt((Weapon w) -> rank(w, target))
                .thenComparingDouble(w -> score(w, target)).thenComparingInt(w -> -w.slot())).orElse(null);
        var current = ordinary.stream().filter(w -> w.slot() == selected).findFirst().orElse(null);
        if (current != null && target.distance() <= current.range()
                && (current.ready() && (current.damage() >= target.hp() || best != null && score(current, target) >= score(best, target))
                    || best != null && rank(best, target) < 2)) return current;
        return best;
    }

    private static int rank(Weapon weapon, Target target) {
        return target.distance() <= weapon.range() ? weapon.ready() ? 2 : 1 : 0;
    }

    /** The capability score uses the authored damage, cadence, range and readiness. */
    private static double score(Weapon w, Target target) {
        double value = Math.max(w.damage(), 1) * 1000 / Math.max(w.cycleMs() > 0 ? w.cycleMs() : 300, 50);
        if (target.distance() > w.range()) value *= .15 * w.range() / Math.max(target.distance(), 1);
        if (w.melee()) value *= target.distance() <= w.range() * .9 ? 1.2 : .6;
        else if (target.distance() < w.range() * .08) value *= .6;
        if (!w.ready()) value *= .85;
        return value;
    }
}
