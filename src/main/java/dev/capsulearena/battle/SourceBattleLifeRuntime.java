package dev.capsulearena.battle;

/** Literal current BattleServer life-budget arithmetic; no guessed rank mapping. */
public final class SourceBattleLifeRuntime {
    public static final int INITIAL_BUDGET = 1000;

    private SourceBattleLifeRuntime() {}

    /** UnitData uint8+6, uint16+9, uint8+B and live uint32 bank+4 HP AFTER modifiers. */
    public record UnitCarrier(int gradeByteRaw, int costWordRaw, int starByteRaw, long fullHpRaw) {
        public UnitCarrier {
            if (gradeByteRaw < 0 || gradeByteRaw > 255 || costWordRaw <= 0 || costWordRaw > 65535
                    || starByteRaw < 0 || starByteRaw > 255 || fullHpRaw <= 0
                    || fullHpRaw > 0xffff_ffffL) throw new IllegalArgumentException("invalid native unit carrier");
        }

        public SourceBattleRespawnRuntime.RoomCarrier respawnRoom(java.util.UUID owner, int mode) {
            // 004D71DB / 004D7655: bank+A <- table+B; bank+B <- table+6.
            return new SourceBattleRespawnRuntime.RoomCarrier(owner, mode, starByteRaw, gradeByteRaw, 0);
        }
    }

    public record Allocation(int remainingBudgetWordRaw, int currentLifeCostWordRaw, long hpRaw) {}

    /** 004D770A initial allocation compares the BYTE star, not the WORD cost. */
    public static Allocation initial(UnitCarrier unit) {
        if (INITIAL_BUDGET > unit.starByteRaw()) {
            return new Allocation((INITIAL_BUDGET - unit.costWordRaw()) & 0xffff,
                    unit.costWordRaw(), unit.fullHpRaw());
        }
        // Retained literally even though uint8 star cannot reach the current 1000 budget.
        return new Allocation(0, INITIAL_BUDGET,
                unsignedProduct(INITIAL_BUDGET, unit.fullHpRaw()) / unit.costWordRaw());
    }

    /** 00487098 / 0048717D: zero reserve denies another sortie; equality gives a full final life. */
    public static Allocation respawn(UnitCarrier unit, int remainingBudgetWordRaw) {
        requireWord(remainingBudgetWordRaw);
        if (remainingBudgetWordRaw == 0) throw new IllegalStateException("source life budget exhausted");
        int cost = unit.costWordRaw();
        if (remainingBudgetWordRaw >= cost) {
            return new Allocation(remainingBudgetWordRaw - cost, cost, unit.fullHpRaw());
        }
        return new Allocation(0, remainingBudgetWordRaw,
                unsignedProduct(remainingBudgetWordRaw, unit.fullHpRaw()) / cost);
    }

    /** 004D1FE6: last partial life loses only its cost and earns truncated proportional stars. */
    public static int deathStars(UnitCarrier unit, int currentLifeCostWordRaw) {
        requireWord(currentLifeCostWordRaw);
        return (unit.starByteRaw() * currentLifeCostWordRaw / unit.costWordRaw()) & 0xff;
    }

    /** 00484CA0 signed comparisons; 0 is a draw, not an invented extra round. */
    public static int victoryTeam(int team1BudgetRaw, int team2BudgetRaw) {
        return team1BudgetRaw > team2BudgetRaw ? 1 : team1BudgetRaw < team2BudgetRaw ? 2 : 0;
    }

    private static long unsignedProduct(long left, long right) { return (left * right) & 0xffff_ffffL; }
    private static void requireWord(int value) {
        if (value < 0 || value > 65535) throw new IllegalArgumentException("not native uint16");
    }
}
