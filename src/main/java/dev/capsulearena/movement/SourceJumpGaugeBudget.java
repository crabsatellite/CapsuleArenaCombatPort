package dev.capsulearena.movement;

/** Ordinary free-START gauge calls: 6D6490 -> virtual+58 -> 671D40(0,0,1).
 * +136 is MasteredWeaponType, NOT unit grade or the selected weapon's rank.
 * C10 is source BoosterDecrease/60. BA8 is rebuilt from admitted custom
 * options (zero when no admitted BA8 option contributes). Missing payload is
 * distinct from known zero. Callers supply the observed value explicitly.
 * Airborne START does not pass 6D4760's ordinary regeneration predicate. */
public record SourceJumpGaugeBudget(float debitPerSourceUpdate,float regenPerSourceUpdate,
                                   boolean consumerActive,boolean regenerationAllowed) {
    public SourceJumpGaugeBudget {
        if(!Float.isFinite(debitPerSourceUpdate)||debitPerSourceUpdate<0
                ||!Float.isFinite(regenPerSourceUpdate)||regenPerSourceUpdate<0)
            throw new IllegalArgumentException("finite nonnegative gauge source amounts required");
    }
    public static float sourceDebit(int masteredWeaponType,float baseCost,float discount){
        if(!Float.isFinite(baseCost)||!Float.isFinite(discount)||baseCost<0)
            throw new IllegalArgumentException("source gauge fields missing");
        double multiplier=switch(masteredWeaponType){case 0->1.75;case 1->1.5;case 2->1.25;default->0;};
        // x87 subtraction/multiplication precede the single debit-argument f32 store.
        return (float)((1.0-discount)*baseCost*multiplier);
    }
}
