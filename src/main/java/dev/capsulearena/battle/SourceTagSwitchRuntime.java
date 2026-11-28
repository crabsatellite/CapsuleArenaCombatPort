package dev.capsulearena.battle;

/** Current-server raw7 voluntary-tag admission, separate from raw6 death-grid.
 * 004D8B63/+6,+7 -> count/cool seconds; 004D999B consumes one count and
 * stores the uint32 second; 00487BDD re-arms at last+cool-1 while count>0.
 * Explicit post-modifier carriers only: no invented default ship/equipment. */
public final class SourceTagSwitchRuntime {
    private SourceTagSwitchRuntime() {}
    /** Raw primitive carriers only; signed count delta retains native wrap. */
    public record Modifiers(int countDeltaIntRaw, int cooldownReductionByteRaw,
                            long repairUintRaw, int shieldRepairWordRaw) {
        public Modifiers {
            requireByte(cooldownReductionByteRaw); requireUint(repairUintRaw);
            if(shieldRepairWordRaw < 0 || shieldRepairWordRaw > 65535) throw new IllegalArgumentException("uint16");
        }
    }
    public record Carrier(int remainingCountByteRaw, int cooldownSecondsByteRaw,
                          long outgoingRepairUintRaw, int outgoingShieldRepairWordRaw) {
        public Carrier {
            if (remainingCountByteRaw < 0 || remainingCountByteRaw > 10
                    || cooldownSecondsByteRaw < 1 || cooldownSecondsByteRaw > 255
                    || outgoingRepairUintRaw < 0 || outgoingRepairUintRaw > 5000
                    || outgoingShieldRepairWordRaw < 0 || outgoingShieldRepairWordRaw > 5000)
                throw new IllegalArgumentException("explicit native post-modifier tag carrier required");
        }
    }
    public record State(Carrier carrier, int remainingCountByteRaw,
                        long lastTagSecondUintRaw, boolean ready) {}
    public static State initial(Carrier carrier) {
        return new State(java.util.Objects.requireNonNull(carrier), carrier.remainingCountByteRaw(), 0, true);
    }
    public static State tick(State state, long secondUintRaw) {
        requireUint(secondUintRaw);
        long threshold = (state.lastTagSecondUintRaw() + state.carrier().cooldownSecondsByteRaw() - 1) & 0xffff_ffffL;
        return !state.ready() && state.remainingCountByteRaw() > 0 && secondUintRaw >= threshold
                ? new State(state.carrier(), state.remainingCountByteRaw(), state.lastTagSecondUintRaw(), true) : state;
    }
    public static State consume(State state, long secondUintRaw) {
        requireUint(secondUintRaw);
        if (!state.ready() || state.remainingCountByteRaw() < 1) return null;
        return new State(state.carrier(), state.remainingCountByteRaw() - 1, secondUintRaw, false);
    }
    /** 0048726A clears last1CA4 on natural respawn. Native UNIX seconds then
     * re-arm on the next TagProc; in the MC relative clock adapter explicitly
     * re-arm, rather than imposing an accidental fresh world-start cooldown.
     * It does NOT grant another charge. */
    public static State respawn(State state) {
        return new State(state.carrier(),state.remainingCountByteRaw(),0,state.remainingCountByteRaw()>0);
    }
    /** Native BYTE assignment precedes the minimum comparison. An underflow
     * is therefore 255 etc., NOT an eagerly clamped one-second cooldown. */
    public static Carrier modified(int countByte, int cooldownByte, int countBonus,
                                   int cooldownReduction, long repairUint, int spWord) {
        requireByte(countByte); requireByte(cooldownByte);
        new Modifiers(countBonus,cooldownReduction,repairUint,spWord);
        int reduction = Math.min(cooldownReduction & 255, 30);
        return new Carrier(Math.min((countByte + countBonus) & 255, 10),
                Math.max((cooldownByte - reduction) & 255, 1),
                Math.min(repairUint, 5000), Math.min(spWord, 5000));
    }
    public static long repairedHp(long currentUint, long fullUint, Carrier carrier) {
        requireUint(currentUint); requireUint(fullUint);
        return Math.min((currentUint + carrier.outgoingRepairUintRaw()) & 0xffff_ffffL, fullUint);
    }
    /** 4D9832/4D98C7 repair BOTH shield controllers, not pilot+5 fatal SP.
     * 407B8F ->479170 ->414556 ->478A40 caps against UnitData+14 Shield,
     * with explicit SkillPart+18 modifier handled by the source loadout. */
    public static long repairedShield(long currentUint, long fullUint, int repairWord) {
        requireUint(currentUint); requireUint(fullUint);
        if(repairWord < 0 || repairWord > 5000) throw new IllegalArgumentException("shield repair word");
        return Math.min((currentUint + repairWord) & 0xffff_ffffL,fullUint);
    }
    private static void requireByte(int value) { if(value < 0 || value > 255) throw new IllegalArgumentException("uint8"); }
    private static void requireUint(long value) { if(value < 0 || value > 0xffff_ffffL) throw new IllegalArgumentException("uint32"); }
}
