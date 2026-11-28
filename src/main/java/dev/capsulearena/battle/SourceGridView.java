package dev.capsulearena.battle;
import java.util.*;
/** Raw6 dead selector MC transport. Native 899/963 bytes, scene and HUD are separate. */
public record SourceGridView(UUID authority,UUID pilot,UUID entity,long revision,int phase,
                             int active,int count,boolean resetFlag,boolean destroyed,int sequence,
                             int shipCount,long waitSeconds,int shipId,List<Bank> banks) {
    public record Bank(int unitId,long hp,long fullHp) {
        public Bank {
            if(unitId<=0 || fullHp<=0 || fullHp>0xffff_ffffL || hp<0 || hp>fullHp)
                throw new IllegalArgumentException("Grid bank bounds");
        }
    }
    public SourceGridView {
        banks=List.copyOf(banks);
        if(authority==null || pilot==null || entity==null || revision<0 || phase<0 || phase>3
                || banks.isEmpty() || banks.size()>4 || active<0 || active>=banks.size()
                || count<0 || count>4 || sequence<0 || shipCount<0 || shipCount>10
                || waitSeconds<0 || waitSeconds>0xffff_ffffL || shipId<0)
            throw new IllegalArgumentException("Grid view bounds");
    }
    public boolean running(){return phase==1;}
}
