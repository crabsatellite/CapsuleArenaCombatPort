package dev.capsulearena.combat;

/**
 * Where the weapon-slot update 0x6B6570 runs. It counts the slot cooldowns down,
 * reloads both banks and recharges the combat item, and only these attack-state
 * updates call it: Idle 0x6BA6D0, Ranged 0x6B6F00, MeleeTracking 0x6B7090, Melee
 * 0x6B71C0, Sniping 0x6B8810 and the weapon-change update 0x6B8A30. The updates of
 * GuardStart 0x692A20, Guard 0x6B0790, GuardEnd 0x691C70, SniperAttack 0x6B3880,
 * the special and rush attacks, FunnelShootingOut 0x6B1C30 and FunnelReady
 * 0x6B0BF0 do not, so the slots hold still there.
 *
 * <p>States the port keeps without a mapped source update (the hurt mirrors,
 * guard reaction, recoveries, funnel recall, the generic special) keep updating,
 * as before; their source state is still open.</p>
 */
public final class SourceSlotUpdate {
    private SourceSlotUpdate() { }

    /** Whether the attack state's source update runs the slot update. */
    public static boolean runs(AttackState state) {
        return switch (state) {
            case GUARD_START, GUARDING, GUARD_END, SNIPER_ATTACK,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO,
                 FUNNEL_DEPLOY, FUNNEL_READY -> false;
            default -> true;
        };
    }
}
