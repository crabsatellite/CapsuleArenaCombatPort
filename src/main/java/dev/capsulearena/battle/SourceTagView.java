package dev.capsulearena.battle;

import java.util.List;
import java.util.UUID;

/** Bounded MC transport view, not native 5C3 wire bytes or a public ship loadout. */
public record SourceTagView(UUID authority, UUID pilot, UUID entity, long revision,
                            int phase, int active, int charges, boolean ready,
                            int cooldownSeconds, boolean quiescent, int shipId,
                            boolean deckCooldownComplete, List<Bank> banks) {
    public record Bank(int unitId, long hp, long fullHp) {
        public Bank {
            if(unitId<=0 || fullHp<=0 || fullHp>0xffff_ffffL || hp<0 || hp>fullHp)
                throw new IllegalArgumentException("tag bank bounds");
        }
    }
    public SourceTagView {
        banks=List.copyOf(banks);
        if(authority==null || pilot==null || entity==null || revision<0 || phase<0 || phase>3
                || banks.isEmpty() || banks.size()>4 || active<0 || active>=banks.size()
                || charges<0 || charges>10 || cooldownSeconds<0 || cooldownSeconds>254 || shipId<0)
            throw new IllegalArgumentException("tag view bounds");
    }
    public boolean running() { return phase==1; }
    /** MC seconds presentation clock, not native float timing parity.
     * 68C520 only advances elapsed while native count3214>0. */
    public static boolean deckComplete(SourceTagSwitchRuntime.State state,long second) {
        if(state==null)return false;
        long threshold=(state.lastTagSecondUintRaw()+state.carrier().cooldownSecondsByteRaw()-1)&0xffff_ffffL;
        return state.ready() || state.remainingCountByteRaw()>0 && second>=threshold;
    }
    public boolean selectable(int slot) {
        return running() && ready && charges>0 && quiescent && slot>=0 && slot<banks.size()
                && slot!=active && banks.get(active).hp()>0 && banks.get(slot).hp()>0;
    }
}
