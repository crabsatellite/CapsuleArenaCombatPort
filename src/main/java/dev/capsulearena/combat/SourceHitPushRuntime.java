package dev.capsulearena.combat;

import dev.capsulearena.movement.ArenaMovementSpatialAdapter;

/** D480/D4F0 PushDist selector. Callers sign-extend AX then convert to float
 * for OBJ_MSG_DAMAGE+38; MoveFSM+1C8 consumes world units per source update. */
public final class SourceHitPushRuntime {
    private SourceHitPushRuntime() {}
    public static float sourceUnitsPerUpdate(int pushDistU16, int hitTypeRaw,
                                             boolean originalUnit, boolean originalNpc,
                                             boolean guardStartGuardOrEnd) {
        if (pushDistU16 < 0 || pushDistU16 > 0xffff)
            throw new IllegalArgumentException("PushDist requires literal uint16 carrier");
        if (!originalUnit) return 0;
        // D350 excludes original CNPC kind10. CUnit/player hierarchies do not
        // contain kind10; Minecraft mobs are an explicit non-CUnit extension.
        int word = !originalNpc && guardStartGuardOrEnd ? (hitTypeRaw == 1 ? 8 : 1) : pushDistU16;
        return (short) word;
    }
    public static float minecraftVelocity(int pushDistU16, int hitTypeRaw,
                                          boolean originalUnit, boolean originalNpc,
                                          boolean guardStartGuardOrEnd) {
        return ArenaMovementSpatialAdapter.inputPerMinecraftTick(sourceUnitsPerUpdate(
                pushDistU16, hitTypeRaw, originalUnit, originalNpc, guardStartGuardOrEnd));
    }
}
