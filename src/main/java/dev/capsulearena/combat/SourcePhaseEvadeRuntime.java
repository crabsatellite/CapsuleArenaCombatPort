package dev.capsulearena.combat;

/**
 * Pure runtime rules for Unit Feature 40 (transient invulnerable phase shift /
 * dash-through evasion on incoming non-special attack impact).
 *
 * <p>Timing, preconditions, SP cost, and viewer opacity constants match the
 * paired native server/client controller implementation.
 */
public final class SourcePhaseEvadeRuntime {
    public static final int FEATURE_PHASE_EVADE = 40;
    public static final int DURATION_TICKS_20 = 30;
    public static final int EXPIRY_SP_COST_RAW = 7_000;
    public static final float ALLY_OPACITY = 0.10f;
    public static final float ENEMY_OPACITY = 0.0f;
    public static final String START_EFFECT_ZFX = "1951.zfx";
    public static final String END_EFFECT_ZFX = "1953.zfx";

    private SourcePhaseEvadeRuntime() {}

    /**
     * Evaluates whether an incoming hostile attack triggers Feature 40 phase evade
     * on the defender instead of landing normally.
     */
    public static boolean canTriggerOnIncomingHit(
            boolean defenderAlive,
            boolean feature40Active,
            boolean alreadyPhaseEvading,
            boolean incomingSpecialAttack,
            AttackState defenderAttackState,
            boolean hasEnemyStolenFunnel) {
        if (!defenderAlive || !feature40Active || alreadyPhaseEvading
                || incomingSpecialAttack || hasEnemyStolenFunnel) {
            return false;
        }
        return defenderAttackState != AttackState.MELEE_ATTACK
                && defenderAttackState != AttackState.RANGE_ATTACK
                && defenderAttackState != AttackState.SNIPER_ATTACK;
    }

    /**
     * Resolves the rendered model opacity factor for a phase-evading unit.
     */
    public static float viewerOpacity(boolean ownerOrAlly) {
        return ownerOrAlly ? ALLY_OPACITY : ENEMY_OPACITY;
    }
}
