package dev.capsulearena.combat;

/**
 * Server-authoritative unit-SP accumulator recovered from the paired current
 * BattleServer. Evidence is pinned in {@code <research>map/<research>unit-sp-runtime.json}.
 *
 * <p>{@code CalcAttackDamage} computes the surviving victim's award as unsigned
 * {@code floor(actualHpDamage * 800 / 1000)}. Unit skill 70011 at HP <= 50
 * makes the current {@code CalcUnitSp} mode-1 branch add exactly twice that
 * base. {@code AddUnitSp} clamps the signed accumulator to {@code [0,30000]}.
 * A player special request requires 30000 and then applies -10000.
 */
public final class SourceSpSystem {
    public static final int MIN_SP = 0;
    public static final int MAX_SP = 30_000;
    public static final int SPECIAL_REQUIRED_SP = 30_000;
    public static final int SPECIAL_COST_SP = 10_000;
    public static final int MAP_CLEAR_COST_SP = 20_000;
    public static final int MAP_LETHAL_VICTIM_SP = 6_000;
    public static final int DAMAGE_GAIN_NUMERATOR = 800;
    public static final int DAMAGE_GAIN_DIVISOR = 1_000;
    public static final int ORDINARY_REPORTED_GAIN_NUMERATOR = 1_100;

    private int currentSp;
    private int lastActualHpDamageRaw;
    private int lastBaseGainRaw;
    private int lastAppliedGainRaw;
    private boolean lastSkill70011Active;
    private boolean lastSpecialAccepted;
    private int lastMode3BonusRaw;
    private int lastMode3AppliedRaw;

    public int getCurrentSp() {
        return currentSp;
    }

    /** Exact signed AddUnitSp clamp at BattleServer.exe 0x0047A8E0. */
    public int addUnitSp(int delta) {
        long sum = (long) currentSp + delta;
        currentSp = (int) Math.max(MIN_SP, Math.min(MAX_SP, sum));
        return currentSp;
    }

    /**
     * Consume the default, source-authenticated mode-1 damage award.
     * Custom SkillPart+0x18 is intentionally absent here: none of the 50
     * selectable movement/loadout profiles produces it.
     */
    public int gainFromActualHpDamage(int actualHpDamageRaw,
                                      boolean skill70011Active) {
        int actual = Math.max(0, actualHpDamageRaw);
        int base = unsignedMultiplyDivide(
                actual, DAMAGE_GAIN_NUMERATOR, DAMAGE_GAIN_DIVISOR);
        int applied = skill70011Active ? base * 2 : base;
        lastActualHpDamageRaw = actual;
        lastBaseGainRaw = base;
        lastAppliedGainRaw = applied;
        lastSkill70011Active = skill70011Active;
        addUnitSp(applied);
        return applied;
    }

    /** Compatibility entry point for ordinary A4F callers. */
    public int gainFromReportedOrdinaryDamage(int... reportedDamageRaw) {
        return gainFromReportedDamage(reportedDamageRaw);
    }

    /** A4F/4C554B and actor A2A/4C2AE9 use signed low-product IDIV. */
    public int gainFromReportedDamage(int... reportedDamageRaw) {
        int sum = 0;
        for (int value : reportedDamageRaw) sum += value;
        int gain = (sum * ORDINARY_REPORTED_GAIN_NUMERATOR) / DAMAGE_GAIN_DIVISOR;
        addUnitSp(gain);
        return gain;
    }

    /**
     * Current {@code ReqAttackUnit} calls {@code CalcUnitSp(0, target, 0, 3)}
     * once after an accepted ordinary hit. Mode 3 adds signed
     * {@code SkillPart+0x10} to the zero base before the common clamp.
     */
    public int gainFromAcceptedAttackUnit(int skillPartBonusRaw) {
        int before = currentSp;
        lastMode3BonusRaw = skillPartBonusRaw;
        addUnitSp(skillPartBonusRaw);
        lastMode3AppliedRaw = currentSp - before;
        return lastMode3AppliedRaw;
    }

    /** Current ReqSpecialAttack: require full SP, then subtract one 10000 tier. */
    public boolean tryConsumePlayerSpecial() {
        lastSpecialAccepted = currentSp >= SPECIAL_REQUIRED_SP;
        if (!lastSpecialAccepted) return false;
        addUnitSp(-SPECIAL_COST_SP);
        return true;
    }

    /** Current map command 0x738 / 0x004CED90 applies -20000 in mode 0. */
    public int consumePlayerMapClear() {
        int before = currentSp;
        addUnitSp(-MAP_CLEAR_COST_SP);
        return before - currentSp;
    }

    /** Current melee/ranged completion mode0: encoded pilot high bit exempts -20000. */
    public int consumePlayerCinematicCompletion(boolean encodedPilotHighBit) {
        if (encodedPilotHighBit) return 0;
        int before=currentSp;addUnitSp(-MAP_CLEAR_COST_SP);return before-currentSp;
    }

    /** 0x0047C6E7 pays the victim; the lethal branch 0x0047D3FE pays 6000. */
    public int gainFromMapReceivedDamage(int actualHpDamageRaw, boolean survived,
                                         boolean skill70011Active) {
        return gainFromReceivedDamage(actualHpDamageRaw, survived, skill70011Active);
    }

    public int gainFromReceivedDamage(int actualHpDamageRaw, boolean survived,
                                      boolean skill70011Active) {
        if (actualHpDamageRaw <= 0) return 0;
        if (survived) return gainFromActualHpDamage(actualHpDamageRaw, skill70011Active);
        int before = currentSp;
        addUnitSp(MAP_LETHAL_VICTIM_SP);
        return currentSp - before;
    }

    public void restore(int value) {
        currentSp = Math.clamp(value, MIN_SP, MAX_SP);
    }

    public int getLastActualHpDamageRaw() { return lastActualHpDamageRaw; }
    public int getLastBaseGainRaw() { return lastBaseGainRaw; }
    public int getLastAppliedGainRaw() { return lastAppliedGainRaw; }
    public boolean wasLastSkill70011Active() { return lastSkill70011Active; }
    public boolean wasLastSpecialAccepted() { return lastSpecialAccepted; }
    public int getLastMode3BonusRaw() { return lastMode3BonusRaw; }
    public int getLastMode3AppliedRaw() { return lastMode3AppliedRaw; }

    private static int unsignedMultiplyDivide(int value, int factor, int divisor) {
        int lowProduct = value * factor;
        return (int) (Integer.toUnsignedLong(lowProduct) / divisor);
    }
}
