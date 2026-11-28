package dev.capsulearena.battle;

import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceCombatItemMode;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.combatcontent.protocol.ScriptAiDamageItems;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** One equipment choice per battle, driven by accepted HP damage. */
final class ScriptBotDamageItems {
    private final ScriptAiDamageItems rules;
    private final Map<UUID, Long> attackers = new LinkedHashMap<>();
    private int equipped;
    private int pending;
    private int cooldownSeconds;
    private long requestedAt;
    private long retryAt;
    private long lastUse = Long.MIN_VALUE;
    private Integer applicationBeforeAttempt;
    private boolean disabled;

    ScriptBotDamageItems(ScriptAiDamageItems rules) {
        this.rules = rules;
    }

    void onHealthDamage(UUID attacker, int rangeType, long seconds) {
        if (disabled) return;
        attackers.values().removeIf(time -> seconds - time > rules.focusWindowSeconds());
        attackers.remove(attacker);
        attackers.put(attacker, seconds);
        if (attackers.size() > 4) attackers.remove(attackers.keySet().iterator().next());

        if (rules.closeRangeTypes().contains(rangeType) && queue(rules.closeItem(), seconds)) return;
        if (attackers.size() >= 2) queue(rules.focusItem(), seconds);
    }

    private boolean queue(int response, long seconds) {
        if (equipped != 0 && equipped != response || pending == response
                || equipped == 0 && pending == rules.closeItem()) return false;
        pending = response;
        requestedAt = retryAt = seconds;
        return true;
    }

    void drain(UnitEntity actor, long seconds) {
        if (applicationBeforeAttempt != null) {
            if (actor.getSourceCombatItemApplicationSequence() != applicationBeforeAttempt) {
                lastUse = seconds;
                pending = 0;
            } else if (actor.isSourceCombatItemActionActive() && actor.isAlive() && !actor.isSourceRespawning()) {
                return;
            }
            applicationBeforeAttempt = null;
            retryAt = seconds + rules.retrySeconds();
        }
        if (pending == 0 || disabled) return;
        if (seconds - requestedAt > rules.pendingSeconds() || !actor.isAlive() || actor.isSourceRespawning()) {
            pending = 0;
            return;
        }
        if (seconds < retryAt) return;
        if (equipped == 0) {
            var definition = SourceCombatItemRegistry.get(pending);
            var weapon = definition == null ? null : SourceCombatItemRegistry.getUseWeapon(definition.useWeaponId());
            if (definition == null || !definition.allowedIn(SourceCombatItemMode.AI_MATCH)
                    || definition.useTargetRaw() != 0 || !definition.runtimeConsumed()
                    || actor.getSourceCombatItemId() != 0
                    || weapon == null || weapon.bulletRemain() <= 0 || weapon.bulletRemain() > Short.MAX_VALUE
                    || weapon.cooldownRaw() < 0 || weapon.cooldownRaw() > Short.MAX_VALUE) {
                disabled = true;
                pending = 0;
                return;
            }
            // The server's item-table capacity is joined from the use weapon's BulletRemain.
            if (!actor.setSourceCombatItem(pending, weapon.bulletRemain())) {
                retryAt = seconds + rules.retrySeconds();
                return;
            }
            equipped = pending;
            cooldownSeconds = Math.ceilDiv(weapon.cooldownRaw(), 60);
        }
        if (actor.getSourceCombatItemId() != equipped) {
            disabled = true;
            pending = 0;
            return;
        }
        if (actor.getSourceCombatItemRemain() <= 0) {
            pending = 0;
            return;
        }
        if (lastUse != Long.MIN_VALUE && seconds - lastUse < cooldownSeconds) return;
        var attack = actor.getAttackFSM();
        // An existing or already admitted attack keeps its action. Recheck the
        // next boundary without delaying a legal idle window by a full second.
        if (attack.getCurrentState() != AttackState.IDLE || attack.hasPendingSourceOrdinaryRange()
                || actor.isSourceKnockdownAttackBlocked() || actor.isSourceReactionMovementLocked()
                || !actor.getTransformAnimationAction().isBlank()) return;
        int before = actor.getSourceCombatItemApplicationSequence();
        if (actor.tryUseSourceCombatItem(SourceCombatItemMode.AI_MATCH)) {
            applicationBeforeAttempt = before;
        } else {
            retryAt = seconds + rules.retrySeconds();
        }
    }
}
