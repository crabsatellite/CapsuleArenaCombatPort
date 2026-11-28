package dev.capsulearena.combat;

/** Ordinary ranged mobility follows literal weapon +8F (MovingShot), not attack type alone. */
public final class SourceAttackMovementPermission {
    private SourceAttackMovementPermission() {}
    public static boolean locked(AttackState state,int movingShot) {
        return switch(state) {
            case RANGE_ATTACK -> movingShot==0;
            case MELEE_ATTACK,SPECIAL_ATTACK,SPECIAL_MELEE_ATTACK,SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK,SPECIAL_RANGED_COMBO,SPECIAL_MAP_WEAPON_ATTACK,
                 SPECIAL_MAP_WEAPON_COMBO,SPECIAL_RUSH_ATTACK,SPECIAL_RUSH_COMBO,FUNNEL_DEPLOY,
                 GUARD_START,GUARDING,GUARD_END,SNIPING,SNIPER_ATTACK,
                 HURT_FLINCH,KNOCKDOWN,STUNNED,SPECIAL_HURT -> true;
            default -> false;
        };
    }
}
