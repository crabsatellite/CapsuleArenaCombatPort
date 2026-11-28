package dev.capsulearena.movement;

import java.util.Objects;

/** Finite scalar consumers from 671D40 / 6D4760 / 6D9090. Callers supply
 * actual pending-first descriptor offsets and raw fields at the source site.
 * Null is unobserved, never a default state/contact/Feature. This class does
 * not select a Move/Jump body or manufacture a native contact producer. */
public final class SourceGaugeRuntime {
    private SourceGaugeRuntime() {}

    /** One authoritative store; no mirrored gauge or end-of-tick adjustment. */
    public interface Store {
        float getBoostGauge();
        float getMaxBoost();
        void consume(float amount);
        void zeroSourceGauge();
        void addSourceGaugeAndClampUpper(float amount);
    }
    public enum Truth {
        NO,YES,UNKNOWN;
        public static Truth of(Boolean v){return v==null?UNKNOWN:v?YES:NO;}
        public Truth not(){return this==YES?NO:this==NO?YES:UNKNOWN;}
        public Truth and(Truth v){return this==NO||v==NO?NO:this==YES&&v==YES?YES:UNKNOWN;}
        public Truth or(Truth v){return this==YES||v==YES?YES:this==NO&&v==NO?NO:UNKNOWN;}
    }
    /** Effective means pending descriptor when present, otherwise current.
     * These are source member offsets, not Attack categories or state names. */
    public record Membership(Integer move,Integer jump,Integer attack) {
        public Membership { member(move);member(jump);member(attack); }
        public Truth moveIs(int offset){return matches(move,offset);}
        public Truth jumpIs(int offset){return matches(jump,offset);}
        public Truth attackIs(int offset){return matches(attack,offset);}
        private static void member(Integer v){if(v!=null&&v<0)throw new IllegalArgumentException("negative source descriptor offset");}
        private static Truth matches(Integer v,int offset){return v==null?Truth.UNKNOWN:v==offset?Truth.YES:Truth.NO;}
    }
    /** feature6 is 6CA770 (E90|EA0); feature16 is the distinct 411170
     * E98/E9C query. A caller may not substitute the same feature mask. */
    public record DebitContext(Integer unitStatus,Integer d39,Integer attackBc8,
            Boolean feature6,Boolean feature16,Integer masteredWeaponType,
            Float c10,Float ba0,Float ba4,Float ba8,Membership membership) {
        public DebitContext {
            byteValue(d39);byteValue(attackBc8);byteValue(masteredWeaponType);
            optionalFinite(c10);optionalFinite(ba0);optionalFinite(ba4);optionalFinite(ba8);
            Objects.requireNonNull(membership);
        }
    }
    public record RegenerationContext(Boolean feature5,Integer terrainD48,
            Boolean jumpBc,Boolean unitD8c,Boolean unitD8d,Membership membership,
            Float c0c) {
        public RegenerationContext {Objects.requireNonNull(membership);optionalFinite(c0c);}
    }
    public enum Disposition { APPLIED,NO_WRITE,UNRESOLVED }
    public record Result(Disposition disposition,float before,float after,float amount,
            boolean zeroWritten,boolean debitWritten,boolean addWritten,String reason) {
        public boolean mutated(){return zeroWritten||debitWritten||addWritten;}
    }

    /** 671D40 flags are priority-selected p1, p2, p3, not summed. */
    public static Result debit(Store store,DebitContext c,boolean p1,boolean p2,boolean p3){
        Objects.requireNonNull(store);Objects.requireNonNull(c);
        float before=finite(store.getBoostGauge());
        if(!p1&&!p2&&!p3)return result(store,before,Disposition.NO_WRITE,0,false,false,false,"no-literal-call-flag");
        Truth outer=(c.unitStatus()==null?Truth.UNKNOWN:c.unitStatus()!=6?Truth.YES:Truth.NO)
                .and(zero(c.d39())).and(zero(c.attackBc8()));
        var m=c.membership();Truth f6=Truth.of(c.feature6());
        Truth cost=f6.not().or(p3?Truth.YES:Truth.NO)
                .or(f6.and(p3?Truth.NO:Truth.YES).and(m.moveIs(0x98).or(m.moveIs(0x84)).or(m.moveIs(0xac))))
                .or(m.jumpIs(0x48).and(m.moveIs(0x34).or(m.moveIs(0x20))))
                .or(m.moveIs(0xc0).and(m.jumpIs(0x70)))
                .or(m.moveIs(0x20).and(m.jumpIs(0x48)))
                .or(m.moveIs(0x20).and(m.jumpIs(0x20)));
        // Forp1/p2 in these descriptors,!F6 OR(F6 AND !z AND allowedMove)
        // is true for BOTH possibleF6 values. Preserve an unknown bank without
        // discarding that proven correlation or inventing persistent-bank0.
        if(!p3&&m.moveIs(0x98).or(m.moveIs(0x84)).or(m.moveIs(0xac))==Truth.YES)cost=Truth.YES;
        Truth admitted=outer.and(cost);
        if(admitted!=Truth.YES)return result(store,before,
                admitted==Truth.NO?Disposition.NO_WRITE:Disposition.UNRESOLVED,0,false,false,false,"671D40-outer-or-controller-gate");
        boolean second=!p1&&p2;
        if(!p1&&!second){
            Truth blocked=m.moveIs(0x5c).and(Truth.of(c.feature16()));
            if(blocked!=Truth.NO)return result(store,before,
                    blocked==Truth.YES?Disposition.NO_WRITE:Disposition.UNRESOLVED,0,false,false,false,"p3-Move5C-Feature16");
        }
        Float discount=p1?c.ba0():p2?c.ba4():c.ba8();
        if(!second&&c.masteredWeaponType()!=null&&c.masteredWeaponType()>2)
            return result(store,before,Disposition.NO_WRITE,0,false,false,false,"native-unrecognized-mastered-type");
        if(!second&&(c.masteredWeaponType()==null||c.c10()==null)||discount==null)
            return result(store,before,Disposition.UNRESOLVED,0,false,false,false,"missing-literal-cost-field");
        double multiplier=second?15.0:p1?switch(c.masteredWeaponType()){
            case 0->1.25;case 1->1.50;case 2->1.75;default->throw new IllegalStateException();
        }:switch(c.masteredWeaponType()){
            case 0->1.75;case 1->1.50;case 2->1.25;default->throw new IllegalStateException();
        };
        // x87 expression -> one f32 argument store -> one f32 subtraction.
        float amount=finite((float)((1.0-discount)*(second?1.0:c.c10().doubleValue())*multiplier));
        store.consume(amount);
        return result(store,before,Disposition.APPLIED,amount,false,true,false,p1?"P1":p2?"P2":"P3");
    }

    /** 6D4760: independent contact latches; no Minecraft ground predicate. */
    public static Truth regenerationPredicate(RegenerationContext c){
        var m=c.membership();Truth bc=Truth.of(c.jumpBc()),d8c=Truth.of(c.unitD8c()),d8d=Truth.of(c.unitD8d());
        return m.jumpIs(0x20).and(bc.or(d8c).or(d8d))
                .or(m.moveIs(0x20).and(m.jumpIs(0x20).and(bc).or(d8d)))
                .or(m.attackIs(0x5c).and(m.jumpIs(0x70)).and(bc));
    }

    /** 6D9090's known zero write is retained even if its later admission is
     * unobserved. Callers must not run compatibility accounting over it. */
    public static Result regenerate(Store store,RegenerationContext c){
        Objects.requireNonNull(store);Objects.requireNonNull(c);float before=finite(store.getBoostGauge());
        if(c.feature5()==null)return result(store,before,Disposition.UNRESOLVED,0,false,false,false,"Feature5-unobserved");
        boolean zeroed=c.feature5();if(zeroed)store.zeroSourceGauge();
        Truth terrain=c.terrainD48()==null?Truth.UNKNOWN:(c.terrainD48()&0x1500)!=0?Truth.YES:Truth.NO;
        Truth admitted=terrain.or(regenerationPredicate(c));
        if(admitted!=Truth.YES)return result(store,before,admitted==Truth.UNKNOWN?Disposition.UNRESOLVED
                :zeroed?Disposition.APPLIED:Disposition.NO_WRITE,0,zeroed,false,false,"6D9090-contact-or-terrain-gate");
        if(c.c0c()==null)return result(store,before,Disposition.UNRESOLVED,0,zeroed,false,false,"C0C-unobserved");
        store.addSourceGaugeAndClampUpper(c.c0c());
        return result(store,before,Disposition.APPLIED,c.c0c(),zeroed,false,true,"6D9090-add-and-immediate-upper-clamp");
    }
    private static Result result(Store s,float before,Disposition d,float amount,boolean z,boolean debit,boolean add,String why){
        return new Result(d,before,finite(s.getBoostGauge()),amount,z,debit,add,why);
    }
    private static Truth zero(Integer v){return v==null?Truth.UNKNOWN:v==0?Truth.YES:Truth.NO;}
    private static void byteValue(Integer v){if(v!=null&&(v<0||v>255))throw new IllegalArgumentException("raw byte or null required");}
    private static void optionalFinite(Float v){if(v!=null)finite(v);}
    private static float finite(float v){if(!Float.isFinite(v))throw new IllegalArgumentException("non-finite gauge domain is unsupported");return v;}
}
