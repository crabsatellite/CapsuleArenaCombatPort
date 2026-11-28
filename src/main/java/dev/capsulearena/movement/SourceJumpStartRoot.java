package dev.capsulearena.movement;

import java.util.Objects;

/** Literal finite6D5240 integration on the caller's current source root.
 * Caller owns MODEL/Move/Attack/contact ordering and coordinate provenance.
 * No Minecraft onGround, animation predicate or stale entity root is read. */
public final class SourceJumpStartRoot {
    private SourceJumpStartRoot() {}
    public record Position(float x,float y,float z) {
        public Position {finite(x);finite(y);finite(z);}
    }
    /** Shared mutable scene-root storage. The caller passes this same object
     * through the preceding controller phases and the later contact tail. */
    public static final class Root {
        private Position position;
        private boolean dirty;
        private long revision;
        public Root(Position position){this.position=Objects.requireNonNull(position);}
        public Position position(){return position;}
        public boolean dirty(){return dirty;}
        public long revision(){return revision;}
        public void write(Position next){position=Objects.requireNonNull(next);revision=Math.incrementExact(revision);dirty=true;}
    }
    /** Separate Attack-owned raw byte. A known unconditional write may
     * establish0 even when its previous value was unobserved. */
    public static final class AttackAe0 {
        private Integer value;
        public AttackAe0(Integer value){if(value!=null)byteValue(value);this.value=value;}
        public Integer value(){return value;}
        public void write(int next){byteValue(next);value=next;}
    }
    public record Input(Integer rootSceneF8,Boolean carrierPresent,Float carrierSceneY,
                        Float modelSphereCenterY,Float modelSphereRadius,
                        Integer terrainD48,Integer bf,Float c0,Float c4,AttackAe0 attackAe0) {
        public Input {if(bf!=null)byteValue(bf);
            optional(c0);optional(c4);optional(carrierSceneY);optional(modelSphereCenterY);optional(modelSphereRadius);}
        public static Input known(Integer rootSceneF8,Boolean carrierPresent,Float carrierSceneY,
                Float modelSphereCenterY,Float modelSphereRadius,Integer terrainD48,int bf,float c0,float c4,AttackAe0 attackAe0){
            return new Input(rootSceneF8,carrierPresent,carrierSceneY,modelSphereCenterY,modelSphereRadius,
                    terrainD48,Integer.valueOf(bf),Float.valueOf(c0),Float.valueOf(c4),attackAe0);
        }
    }
    @FunctionalInterface public interface Floor {float sample(float x,float z);}
    public record Result(boolean executed,Position before,Position after,float projectedStep,
                         Float floor,boolean penetration,boolean bcWritten,
                         boolean attackAe0Cleared,boolean acCleared) {}

    /** Source caller has already executed6D4CC0 and stored AC. Unknown reached
     * geometry is a refusal, not a fabricated absent carrier or floor0. */
    static Result integrate(SourceJumpGaugeRuntime jump,Root root,Input in,Floor floor){
        Objects.requireNonNull(jump).enterStartIntegration();
        Objects.requireNonNull(root);Objects.requireNonNull(in);
        var before=root.position();
        if(in.rootSceneF8()==null)throw new IllegalStateException("START Unit.rootScene F8 unobserved");
        if(in.rootSceneF8()!=0)return new Result(false,before,before,0,null,false,false,false,false);
        var fields=jump.rawFields();float projected=fields.ac();
        if(in.carrierPresent()==null)throw new IllegalStateException("START carrier identity unobserved");
        if(in.carrierPresent()){
            if(projected>=0)projected=finite(projected*required(in.c0(),"C0"));
            else{
                if(in.carrierSceneY()==null||in.modelSphereCenterY()==null||in.modelSphereRadius()==null)
                    throw new IllegalStateException("START carrier/sphere geometry unobserved");
                // The source comparison is against centerY+radius, not the
                // unit root, an AABB bottom, or Minecraft onGround.
                if(SourceJumpGaugeRuntime.aboveUnstoredSum(in.carrierSceneY(),
                        in.modelSphereCenterY(),in.modelSphereRadius(),jump.precisionProfile()))
                    projected=finite(projected*required(in.c4(),"C4"));
            }
        }
        if(in.terrainD48()==null)throw new IllegalStateException("START retained terrain unobserved");
        if((in.terrainD48()&0x500)!=0)projected=finite(projected*required(projected>=0?in.c0():in.c4(),projected>=0?"C0":"C4"));
        if(in.bf()==null)throw new IllegalStateException("START BF unobserved");
        float y=in.bf()==0?finite(projected+before.y()):before.y();
        float floorY=finite(Objects.requireNonNull(floor).sample(before.x(),before.z()));
        if(!jump.valid())throw new IllegalStateException("START floor callback concealed invalid history");
        boolean penetration=y<floorY,bcWritten=false,acCleared=false;
        int bc=fields.bc();float ac=fields.ac();
        if(penetration){
            Objects.requireNonNull(in.attackAe0(),"START Attack AE0 write owner missing").write(0);
            y=floorY;bc=1;bcWritten=true;if(ac<0){ac=0;acCleared=true;}
        }
        else if(SourceJumpGaugeRuntime.aboveUnstoredSum(y,floorY,10f,jump.precisionProfile())){bc=0;bcWritten=true;}
        jump.integratedContact(bc,ac);
        var after=new Position(before.x(),y,before.z());root.write(after);
        return new Result(true,before,after,projected,floorY,penetration,bcWritten,penetration,acCleared);
    }
    private static void optional(Float v){if(v!=null)finite(v);}
    private static float required(Float v,String field){if(v==null)throw new IllegalStateException("START "+field+" unobserved");return v;}
    private static void byteValue(int v){if(v<0||v>255)throw new IllegalArgumentException("literal source byte required");}
    private static float finite(float v){if(!Float.isFinite(v))throw new IllegalArgumentException("finite source root required");return v;}
}
