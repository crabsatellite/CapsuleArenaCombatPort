package dev.capsulearena.movement;

import java.util.Objects;
import java.util.function.IntConsumer;
import java.math.BigInteger;

/** Raw finite 6D6490 body and B4..C8 lifecycle. This is not a constructor for
 * unobserved original memory or a terrain/contact producer. The caller owns
 * pending/current descriptors, supplies an explicit raw snapshot and the literal
 * post-Attack inputs, and dispatches queued members only on the next update. */
public final class SourceJumpGaugeRuntime {
    /** The native hold oracle retains both x87 control words. The caller must
     * declare its observed arithmetic profile; no original startup CW is guessed. */
    public enum Precision { X87_027F, X87_037F }
    public enum Branch { HELD, EXCLUDED_ATTACK_HELD, SECOND, LOW_GAUGE_JUMP3, RELEASED, UNRESOLVED }
    /** Literal executed body, not the pending-first final membership. Start
     * never calls 671D40; Jump+48 needs its actual B6 before a positive answer. */
    public static SourceGaugeRuntime.Truth continuousCall(Integer executedMember,Integer rawB6){
        optionalByte(rawB6);
        if(executedMember!=null&&executedMember==0x34)return SourceGaugeRuntime.Truth.NO;
        if(executedMember!=null&&executedMember==0x48&&rawB6!=null)
            return rawB6==0?SourceGaugeRuntime.Truth.YES:SourceGaugeRuntime.Truth.NO;
        return SourceGaugeRuntime.Truth.UNKNOWN;
    }
    public record Fields(int b4,int b5,int b6,int b7,float b8,int bc,int bd,int be,int c8,float ac) {
        public Fields {byteValue(b4);byteValue(b5);byteValue(b6);byteValue(b7);byteValue(bc);
            byteValue(bd);byteValue(be);byteValue(c8);finite(b8);finite(ac);}
    }
    /** Constructor/reset/neutral can establish the START fields without ever
     * writing B8. Missing held time is not zero and is required only by a
     * reached held-time read. This does not admit a raw controller by itself. */
    public record RawFields(int b4,int b5,int b6,int b7,Float b8,int bc,int bd,int be,int c8,float ac) {
        public RawFields {byteValue(b4);byteValue(b5);byteValue(b6);byteValue(b7);byteValue(bc);
            byteValue(bd);byteValue(be);byteValue(c8);if(b8!=null)finite(b8);finite(ac);}
        private static RawFields known(Fields v){return new RawFields(v.b4(),v.b5(),v.b6(),v.b7(),
                v.b8(),v.bc(),v.bd(),v.be(),v.c8(),v.ac());}
    }
    /** Nullable external facts mean unobserved, never false/grounded/normal.
     * The exact integer Attack descriptor is already pending-first. */
    public record Input(int heldRaw,int event17,Integer attackMember,Integer attackBc8,
                        Integer terrainD48,Integer unitType131,Integer unitD8c,Integer unitD8d,
                        Boolean feature15,Float jumpScaleD0c) {
        public Input {byteValue(heldRaw);byteValue(event17);optionalByte(attackBc8);
            optionalByte(unitType131);optionalByte(unitD8c);optionalByte(unitD8d);
            if(attackMember!=null&&attackMember<0)throw new IllegalArgumentException("negative Attack descriptor");
            if(jumpScaleD0c!=null)finite(jumpScaleD0c);}
    }
    /** 6D4CC0 must use the caller's exact B4/C8/Move/Unit producers. */
    @FunctionalInterface public interface ReleasedStep {float apply(Fields fields);}
    @FunctionalInterface public interface RawReleasedStep {float apply(RawFields fields);}
    /** The real 6D5BB0 boundary, AFTER fixed/p3 and pending-neutral writes.
     * It may publish actual BC/AC and call contactClearB7; it cannot enter a
     * descriptor recursively. B0/action/OBS ownership remains outside here. */
    @FunctionalInterface public interface Integration {void run(SourceJumpGaugeRuntime owner,int heldRaw);}
    public record Result(long sourceUpdate,Branch branch,boolean fixed15Written,
                         SourceGaugeRuntime.Result p3,boolean integrationCalled,
                         boolean resolved,String reason) {}
    private int b4,b5,b6,b7,bc,bd,be,c8;
    private Float b8;
    private float ac;
    private long lastUpdate;
    private boolean updating,failed;
    private boolean startIntegrationActive,startIntegrationEntered;
    private final Precision precision;

    /** Explicit known snapshot; no guessed allocator defaults. */
    public SourceJumpGaugeRuntime(Fields initial,Precision precision) {
        this(RawFields.known(Objects.requireNonNull(initial)),Objects.requireNonNull(precision));}
    /** Null precision is unobserved. START/lifecycle/released operations must
     * not borrow a selected cubic profile merely to construct their owner. */
    public SourceJumpGaugeRuntime(RawFields initial,Precision precision) {
        this.precision=precision;install(Objects.requireNonNull(initial));}
    public RawFields rawFields(){return new RawFields(b4,b5,b6,b7,b8,bc,bd,be,c8,ac);}
    Precision precisionProfile(){return precision;}
    /** Unstored x87 threshold comparison. A missing profile is admissible
     * only if both supported profiles make the same branch decision. */
    static boolean aboveUnstoredSum(float value,float left,float right,Precision profile){
        finite(value);finite(left);finite(right);
        boolean p53=(double)value>(double)left+(double)right;
        boolean p64=Extended.of(value).compareTo(Extended.of(left).add(Extended.of(right)))>0;
        if(profile==null&&p53!=p64)throw new IllegalStateException("START comparison precision unobserved");
        return profile==Precision.X87_037F?p64:p53;
    }
    /** Legacy complete-snapshot view; never manufacture an absent B8. */
    public Fields fields(){
        if(b8==null)throw new IllegalStateException("raw Jump B8 has not been written");
        return new Fields(b4,b5,b6,b7,b8,bc,bd,be,c8,ac);}
    public boolean valid(){return !failed;}
    private void install(RawFields v){b4=v.b4();b5=v.b5();b6=v.b6();b7=v.b7();b8=v.b8();
        bc=v.bc();bd=v.bd();be=v.be();c8=v.c8();ac=v.ac();}
    private void outsideUpdate(){if(updating||failed){failed=true;throw new IllegalStateException("raw Jump owner is updating or has incomplete history");}}

    /** 6D4420 direct writes only. The caller then queues +20 and dispatches
     * once, including the real neutral entry and geometric update. */
    public void resetFields(){outsideUpdate();ac=0;bd=0;b6=b7=b5=0;}
    /** 6D6470 -> 6D5900. Return the known post-entry Attack AE0. */
    public int enterNeutral(int attackAe0){outsideUpdate();byteValue(attackAe0);
        bd=0;be=1;b4=b5=0;if(attackAe0!=0)b6=b7=0;return 0;}
    public void enterStart(int unitType131){outsideUpdate();byteValue(unitType131);
        bd=1;b4=b5=0;be=unitType131==1?0:1;}
    /** 6D6CC0/6D68A0 raw writes. The independent 6D5FB0 effect call must be
     * supplied by the model/effect owner; it is not fabricated by this kernel. */
    public void enterJump(int terrainD48,int attackAe0,int attackBc8){outsideUpdate();byteValue(attackAe0);byteValue(attackBc8);
        be=1;
        if(b5!=0&&(terrainD48&0x1500)==0){b6=1;b7=1;}
        else if(!(b5==0&&attackAe0!=0)){b7=0;b6=0;}
        if(attackAe0==0){b4=0;b8=0f;}
        if(attackBc8!=0){bd=1;b4=1;}
    }
    public void exitJump(int attackAe0){outsideUpdate();byteValue(attackAe0);if(attackAe0==0){b6=0;b7=0;}}
    public void enterJump3(int unitType131){outsideUpdate();byteValue(unitType131);bd=0;b4=b5=0;be=unitType131==1?0:1;}
    public void enterStop(int attackAe0){outsideUpdate();byteValue(attackAe0);bd=0;be=1;}
    /** 6D4680. effectiveJumpMember must be pending-first, not current only. */
    public void requestStop(int first,int second,int effectiveJumpMember,IntConsumer queue){outsideUpdate();byteValue(first);byteValue(second);
        Objects.requireNonNull(queue);if(second!=0)ac=0;b4=first;b5=first!=0&&effectiveJumpMember==0x48?1:0;
        try{queue.accept(0x70);}catch(RuntimeException|Error error){failed=true;throw error;}}
    public void resumeStop(int effectiveJumpMember,IntConsumer queue){outsideUpdate();
        Objects.requireNonNull(queue);if(effectiveJumpMember==0x70){
            try{queue.accept(b5!=0?0x48:0x20);b4=0;}catch(RuntimeException|Error error){failed=true;throw error;}}}
    /** Known outputs of actual 6D5240/6D5BB0-equivalent geometry, not ground. */
    public void integratedContact(int nextBc,float nextAc){if(failed)throw new IllegalStateException("invalidated raw Jump owner");byteValue(nextBc);finite(nextAc);bc=nextBc;ac=nextAc;}
    /** Called only by an admitted 6D44B0 branch; not by generic landing. */
    public void contactClearB7(){if(failed)throw new IllegalStateException("invalidated raw Jump owner");b7=0;}

    /** One actual START6D5850 ->6D5240 root body. The owner scheduler scans
     * terminal B0 receipts AFTER this returns; START never reads/increments B8
     * and never calls fixed15/p3. Shared source-update numbering includes START
     * so a later+48 body continues rather than restarting an unrelated clock. */
    public SourceJumpStartRoot.Result updateStart(long sourceUpdate,RawReleasedStep released,
            SourceJumpStartRoot.Root root,SourceJumpStartRoot.Input in,SourceJumpStartRoot.Floor floor){
        outsideUpdate();
        Objects.requireNonNull(root);Objects.requireNonNull(in);
        if(sourceUpdate!=lastUpdate+1){failed=true;throw new IllegalStateException("raw Jump source update skipped or repeated");}
        updating=true;lastUpdate=sourceUpdate;
        try{
            if(in.rootSceneF8()==null)throw new IllegalStateException("START Unit.rootScene F8 unobserved");
            // C6AD80 returns Unit+34. Its scene-root F8 gate precedes
            //6D4CC0: this is not a global/process pause flag.
            if(in.rootSceneF8()==0){
                ac=finite(Objects.requireNonNull(released).apply(rawFields()));
                if(failed)throw new IllegalStateException("START released callback concealed invalid history");
            }
            startIntegrationActive=true;startIntegrationEntered=false;
            var result=SourceJumpStartRoot.integrate(this,root,in,floor);
            if(failed)throw new IllegalStateException("START integration concealed invalid history");
            return result;
        }catch(RuntimeException|Error error){failed=true;throw error;}
        finally{startIntegrationActive=false;startIntegrationEntered=false;updating=false;}
    }
    /** Single-use internal body permit, opened only after this START's
     * acceleration prefix. Direct/recursive integration poisons the owner. */
    void enterStartIntegration(){
        if(!updating||failed||!startIntegrationActive||startIntegrationEntered){
            failed=true;throw new IllegalStateException("START integration lacks its source phase permit");
        }
        startIntegrationEntered=true;
    }

    /** Pure top-level branch choice; every raw byte is kept literal. */
    public static Branch selectBranch(int held,int b6,int b7,float gauge,Integer attackMember,
                                      Integer attackBc8,int bc,Integer d8c,Integer d8d){
        byteValue(held);byteValue(b6);byteValue(b7);byteValue(bc);optionalByte(attackBc8);optionalByte(d8c);optionalByte(d8d);finite(gauge);
        if(held==0||b6!=0&&b6!=1||b6==1&&b7!=0)return Branch.RELEASED;
        if(attackMember==null)return Branch.UNRESOLVED;
        boolean excluded=attackMember==0x84||attackMember==0x110||attackMember==0x124||attackMember==0x70;
        if(b6==0)return excluded?Branch.EXCLUDED_ATTACK_HELD:Branch.HELD;
        if(excluded||b7!=0)return Branch.RELEASED;
        if(gauge>=25)return Branch.SECOND;
        if(attackBc8!=null&&attackBc8!=0)return Branch.RELEASED;
        boolean contact=bc!=0||d8c!=null&&d8c!=0||d8d!=null&&d8d!=0;
        if(!contact&&d8c!=null&&d8d!=null)return Branch.RELEASED;
        if(attackBc8==null||!contact)return Branch.UNRESOLVED;
        return Branch.LOW_GAUGE_JUMP3;
    }

    /** Exactly one 6D6490 body. Unknown required facts invalidate continuation
     * rather than authorizing compatibility writes or retrying a partial step.
     * All known prefix writes remain visible in fields(). */
    public Result update(long sourceUpdate,Input in,SourceGaugeRuntime.Store store,
                         java.util.function.Supplier<SourceGaugeRuntime.DebitContext> p3Context,
                         ReleasedStep released,IntConsumer queue,Integration integration){
        return updateRaw(sourceUpdate,in,store,p3Context,
                released==null?null:raw->released.apply(fields()),queue,integration);
    }

    /** Raw released integration never reads B8: a retained unknown time must
     * not block 6D4CC0 or get silently replaced by a zero snapshot. */
    public Result updateRaw(long sourceUpdate,Input in,SourceGaugeRuntime.Store store,
                         java.util.function.Supplier<SourceGaugeRuntime.DebitContext> p3Context,
                         RawReleasedStep released,IntConsumer queue,Integration integration){
        outsideUpdate();
        Objects.requireNonNull(in);Objects.requireNonNull(store);Objects.requireNonNull(p3Context);
        Objects.requireNonNull(queue);Objects.requireNonNull(integration);
        if(sourceUpdate!=lastUpdate+1){failed=true;throw new IllegalStateException("raw Jump source update skipped or repeated");}
        updating=true;lastUpdate=sourceUpdate;boolean fixed=false,integrated=false;SourceGaugeRuntime.Result p3=null;
        Branch branch=Branch.UNRESOLVED;
        try{
            c8=in.event17();
            branch=selectBranch(in.heldRaw(),b6,b7,store.getBoostGauge(),in.attackMember(),in.attackBc8(),bc,in.unitD8c(),in.unitD8d());
            if(branch==Branch.UNRESOLVED)return unresolved(sourceUpdate,branch,false,null,"branch-fact-unobserved");
            if(branch==Branch.HELD){
                if(b8==null)return unresolved(sourceUpdate,branch,false,null,"held-time-B8-unobserved");
                advanceHeldTime();
                if(in.terrainD48()==null)return unresolved(sourceUpdate,branch,false,null,"held-terrain-unobserved");
                if(precision==null)return unresolved(sourceUpdate,branch,false,null,"held-precision-unobserved");
                ac=heldPolynomial(b8,(in.terrainD48()&0x400)!=0);bd=1;
                if(in.jumpScaleD0c()==null)return unresolved(sourceUpdate,branch,false,null,"held-scale-unobserved");
                ac=finite(ac*in.jumpScaleD0c());
            }else if(branch==Branch.EXCLUDED_ATTACK_HELD){
                if(b8==null)return unresolved(sourceUpdate,branch,false,null,"held-time-B8-unobserved");
                advanceHeldTime();bd=1;
                if(precision==null)return unresolved(sourceUpdate,branch,false,null,"held-precision-unobserved");
                ac=heldPolynomial(b8,false);
            }else if(branch==Branch.SECOND){
                if(in.feature15()==null&&!(in.attackBc8()!=null&&in.attackBc8()!=0)
                        ||Boolean.FALSE.equals(in.feature15())&&in.attackBc8()==null)
                    return unresolved(sourceUpdate,branch,false,null,"fixed15-gate-unobserved");
                if(Boolean.FALSE.equals(in.feature15())&&in.attackBc8()!=null&&in.attackBc8()==0){store.consume(15);fixed=true;}
                b8=0f;bd=1;b6=0;b7=1;ac=0;
                if(in.terrainD48()==null)return unresolved(sourceUpdate,branch,fixed,null,"SECOND-terrain-unobserved");
                if((in.terrainD48()&0x1500)!=0){bd=0;b7=0;}
                if(in.jumpScaleD0c()==null)return unresolved(sourceUpdate,branch,fixed,null,"SECOND-scale-unobserved");
                ac=finite(in.jumpScaleD0c()*0f);
            }else if(branch==Branch.LOW_GAUGE_JUMP3){queue.accept(0x5c);}
            else {
                if(released==null)return unresolved(sourceUpdate,branch,false,null,"released-raw-motion-inputs-unobserved");
                ac=finite(released.apply(rawFields()));b6=1;bd=0;
            }
            if(failed)throw new IllegalStateException("raw Jump callback concealed an invalid lifecycle call");
            if(b6==0){
                var context=Objects.requireNonNull(p3Context.get());
                if(failed)throw new IllegalStateException("p3 provider concealed a recursive Jump call");
                if(in.attackBc8()!=null&&context.attackBc8()!=null&&!in.attackBc8().equals(context.attackBc8()))
                    throw new IllegalStateException("one Jump body observed contradictory Attack BC8 values");
                p3=SourceGaugeRuntime.debit(store,context,false,false,true);
                if(p3.disposition()==SourceGaugeRuntime.Disposition.UNRESOLVED)
                    return unresolved(sourceUpdate,branch,fixed,p3,"p3-facts-unobserved");
            }
            if(in.heldRaw()==0){
                boolean neutral=in.unitType131()!=null&&in.unitType131()==2
                        ||in.terrainD48()!=null&&(in.terrainD48()&0x400)!=0&&in.unitD8c()!=null&&in.unitD8c()==1;
                boolean noNeutral=in.unitType131()!=null&&in.unitType131()!=2
                        &&(in.terrainD48()!=null&&(in.terrainD48()&0x400)==0||in.unitD8c()!=null&&in.unitD8c()!=1);
                if(neutral)queue.accept(0x20);
                else if(!noNeutral)return unresolved(sourceUpdate,branch,fixed,p3,"neutral-tail-gate-unobserved");
            }
            if(failed)throw new IllegalStateException("pending Jump callback concealed an invalid lifecycle call");
            integration.run(this,in.heldRaw());integrated=true;
            boolean resolved=!failed;
            if(!resolved)failed=true;
            return new Result(sourceUpdate,branch,fixed,p3,integrated,resolved,resolved?"literal-Jump-body":"integration-concealed-invalid-call");
        }catch(RuntimeException|Error error){failed=true;throw error;}
        finally{updating=false;}
    }
    private Result unresolved(long step,Branch b,boolean fixed,SourceGaugeRuntime.Result p3,String why){failed=true;return new Result(step,b,fixed,p3,false,false,why);}
    private void advanceHeldTime(){b8=Math.clamp(finite((float)(b8+0.05)),0f,4f);}
    /** Actual f32 AC store is before the separate D0C multiplication. */
    private float heldPolynomial(float t,boolean flight){
        if(precision==Precision.X87_037F){
            var x=Extended.of(t);var cube=x.multiply(x).multiply(x);
            var square8=x.multiply(Extended.of(8)).multiply(x);
            float value=x.multiply(Extended.of(flight?18:16)).add(cube.subtract(square8)).toFloat();
            return flight?Math.max(value,0f):value;
        }
        double x=t;float v=finite((float)(x*(flight?18:16)+(x*x*x-x*8*x)));
        return flight?Math.max(v,0f):v;
    }
    /** Finite dyadic x87 intermediates with a 64-bit significand. Each native
     * operation rounds to nearest/even before the next operation; using a Java
     * double or an algebraically factored polynomial loses the near-cap result.
     * The hold domain [0,4] and integral factors need no extended exponent emulation. */
    private record Extended(BigInteger significand,int exponent) {
        static Extended of(float v){
            int bits=Float.floatToRawIntBits(v),raw=(bits>>>23)&255,frac=bits&0x7fffff;
            BigInteger m=BigInteger.valueOf(raw==0?frac:frac|0x800000);
            if(bits<0)m=m.negate();return new Extended(m,raw==0?-149:raw-150);
        }
        Extended multiply(Extended other){return rounded(significand.multiply(other.significand),exponent+other.exponent,64);}
        Extended add(Extended other){int e=Math.min(exponent,other.exponent);
            return rounded(significand.shiftLeft(exponent-e).add(other.significand.shiftLeft(other.exponent-e)),e,64);}
        Extended subtract(Extended other){return add(new Extended(other.significand.negate(),other.exponent));}
        int compareTo(Extended other){int e=Math.min(exponent,other.exponent);
            return significand.shiftLeft(exponent-e).compareTo(other.significand.shiftLeft(other.exponent-e));}
        float toFloat(){var v=rounded(significand,exponent,24);return finite((float)Math.scalb(v.significand.doubleValue(),v.exponent));}
        private static Extended rounded(BigInteger signed,int exponent,int bits){
            if(signed.signum()==0)return new Extended(BigInteger.ZERO,0);
            int sign=signed.signum();BigInteger value=signed.abs();int shift=value.bitLength()-bits;
            if(shift>0){
                BigInteger low=value.subtract(value.shiftRight(shift).shiftLeft(shift));
                BigInteger half=BigInteger.ONE.shiftLeft(shift-1);value=value.shiftRight(shift);
                int comparison=low.compareTo(half);
                if(comparison>0||comparison==0&&value.testBit(0))value=value.add(BigInteger.ONE);
                exponent+=shift;
                if(value.bitLength()>bits){value=value.shiftRight(1);exponent++;}
            }
            return new Extended(sign<0?value.negate():value,exponent);
        }
    }
    private static void optionalByte(Integer v){if(v!=null)byteValue(v);}
    private static void byteValue(int v){if(v<0||v>255)throw new IllegalArgumentException("literal source byte required");}
    private static float finite(float v){if(!Float.isFinite(v))throw new IllegalArgumentException("finite source float required");return v;}
}
