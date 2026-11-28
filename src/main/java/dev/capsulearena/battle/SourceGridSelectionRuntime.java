package dev.capsulearena.battle;

/** Current raw6 4D96DC/4D9B50..4DA0D5. Not voluntary Tag: the ship count
 * is checked, NOT decremented, and a successful dead choice revives immediately.
 * 4D9C92 zero-extends (2 - reduction) into a 64-bit threshold: no signed clamp. */
public final class SourceGridSelectionRuntime {
    public static final int ACCEPTED=0, INVALID_SLOT=0x8af, ALIVE=0x8ae,
            NO_COUNT=0x8aa, OUTSIDE_COUNT=0x8a9, TOO_EARLY=0x8b0;
    public record Carrier(int countByteRaw,int respawnReductionByteRaw) {
        public Carrier {
            if(countByteRaw<0 || countByteRaw>10 || respawnReductionByteRaw<0 || respawnReductionByteRaw>255)
                throw new IllegalArgumentException("explicit post-modifier Grid carriers required");
        }
    }
    private SourceGridSelectionRuntime(){}
    public static long requiredElapsedSeconds(Carrier carrier) {
        return (2L-carrier.respawnReductionByteRaw()) & 0xffff_ffffL;
    }
    public static int reject(Carrier carrier,boolean flag,long activeHp,int count,int active,int target,
                             long deathSecond,long nowSecond) {
        if(target<0 || target>=4 || target==active || flag)return INVALID_SLOT;
        if(activeHp>0)return ALIVE;
        if(carrier.countByteRaw()<1)return NO_COUNT;
        if(target>=count)return OUTSIDE_COUNT;
        if(nowSecond-deathSecond<requiredElapsedSeconds(carrier))return TOO_EARLY;
        return ACCEPTED;
    }
}
