package dev.capsulearena.movement;

import java.util.Objects;
import java.util.Set;

/** Literal 006DA740/006DE800 wrapper-request selection. This does not run the
 * movement recurrence or establish a retained model/raw-slot lifetime. Gate
 * inputs must describe THIS scheduled source update, not a final MC-tick view. */
public final class SourceMovementAnimationWriter {
    private SourceMovementAnimationWriter() {}
    public enum Truth { NO, YES, UNKNOWN }
    public enum Site { WAIT_INIT, RUN_UPDATE }
    public enum Disposition { WRITE, NO_WRITE, UNRESOLVED }
    private static final Set<String> RUN_ACTIONS=Set.of("run_forward","run_backward","run_right","run_left",
            "boost_forward_02","boost_backward_02","boost_right_02","boost_left_02");
    public record Gates(Truth jump34, Truth jump5c, Truth jump48,
            Truth attackComposite68d2d0, int attackB38, Truth attack34,
            int attack964Direction, int unitSpecFc1, Integer terrainD48, Truth contactD8c) {
        public Gates {
            Objects.requireNonNull(jump34);Objects.requireNonNull(jump5c);Objects.requireNonNull(jump48);
            Objects.requireNonNull(attackComposite68d2d0);Objects.requireNonNull(attack34);Objects.requireNonNull(contactD8c);
            if(attackB38 < -1 || attackB38 > 255 || unitSpecFc1 < -1 || unitSpecFc1 > 255
                    || attack964Direction < -1)throw new IllegalArgumentException("literal byte/direction or -1 unknown required");
        }
        public static Gates unknown() {
            return UNOBSERVED_GATES;
        }
    }
    private static final Gates UNOBSERVED_GATES=new Gates(Truth.UNKNOWN,Truth.UNKNOWN,Truth.UNKNOWN,
            Truth.UNKNOWN,-1,Truth.UNKNOWN,-1,-1,null,Truth.UNKNOWN);
    public record Request(Site site,String action,int loop,float entryRate,float blend,
                          int command,boolean retainSame,boolean forceFull) {
        public Request {
            Objects.requireNonNull(site);Objects.requireNonNull(action);
            boolean allowed=site==Site.WAIT_INIT?(action.equals("wait_01")||action.equals("jump_02"))
                    :RUN_ACTIONS.contains(action);
            if(!allowed||loop!=1||!Float.isFinite(entryRate)||entryRate<=0
                    ||Float.floatToRawIntBits(blend)!=Float.floatToRawIntBits(.1f)
                    ||command!=(site==Site.WAIT_INIT?1:2)||!retainSame||forceFull
                    ||(site==Site.WAIT_INIT||action.startsWith("boost_"))&&entryRate!=1)
                throw new IllegalArgumentException("literal WAIT/RUN wrapper request required");
        }
    }
    public record Decision(Disposition disposition,Request request,String reason) {
        public Decision {
            Objects.requireNonNull(disposition);Objects.requireNonNull(reason);
            if((disposition==Disposition.WRITE)!=(request!=null))throw new IllegalArgumentException("request/decision disagree");
        }
    }
    private static Decision none(String reason){return new Decision(Disposition.NO_WRITE,null,reason);}
    private static Decision unknown(String reason){return new Decision(Disposition.UNRESOLVED,null,reason);}
    private static Decision write(Site site,String action,float rate){
        return new Decision(Disposition.WRITE,new Request(site,action,1,rate,.1f,site==Site.WAIT_INIT?1:2,true,false),"literal-wrapper-call");
    }
    public static Decision waitInit(Gates gate) {
        Objects.requireNonNull(gate);
        if(gate.jump34()==Truth.YES||gate.jump5c()==Truth.YES||gate.attackComposite68d2d0()==Truth.YES)
            return none("WAIT-controller-blocker");
        if(gate.jump34()==Truth.UNKNOWN||gate.jump5c()==Truth.UNKNOWN||gate.attackComposite68d2d0()==Truth.UNKNOWN)
            return unknown("WAIT-controller-membership-unobserved");
        if(gate.terrainD48()==null)return unknown("WAIT-D48-unobserved");
        if((gate.terrainD48()&0x400)==0)return write(Site.WAIT_INIT,"wait_01",1);
        if(gate.contactD8c()==Truth.UNKNOWN)return unknown("WAIT-D8C-unobserved");
        return write(Site.WAIT_INIT,gate.contactD8c()==Truth.NO?"jump_02":"wait_01",1);
    }
    /** speed is the actual horizontal movement-carrier magnitude immediately
     * after this source step's 6D79F0 equivalent. It is not nominal max speed,
     * final rendered displacement, or a whole-MC-tick average. */
    public static Decision runUpdate(Gates gate,int inputDirection,double speedBlocksPerMinecraftTick) {
        Objects.requireNonNull(gate);
        if(inputDirection<0||!Double.isFinite(speedBlocksPerMinecraftTick)||speedBlocksPerMinecraftTick<0)
            throw new IllegalArgumentException("literal direction and finite carrier magnitude required");
        if(gate.jump34()==Truth.YES||gate.jump5c()==Truth.YES)return none("RUN-early-Jump-branch");
        if(gate.jump34()==Truth.UNKNOWN||gate.jump5c()==Truth.UNKNOWN)return unknown("RUN-early-Jump-membership-unobserved");
        if(gate.attackB38()<0)return unknown("RUN-Attack-B38-unobserved");
        if(gate.attackB38()==0) {
            if(gate.attack34()==Truth.NO)return none("RUN-B38-zero-requires-Attack34");
            if(gate.attack34()==Truth.UNKNOWN)return unknown("RUN-Attack34-unobserved");
            if(gate.jump48()==Truth.YES||gate.unitSpecFc1()>=0&&gate.unitSpecFc1()!=1)
                return none("RUN-B38-zero-Jump-or-spec-blocker");
            if(gate.jump48()==Truth.UNKNOWN||gate.unitSpecFc1()<0||gate.attack964Direction()<0)
                return unknown("RUN-B38-zero-gate-or-direction-unobserved");
            String action=directional(gate.attack964Direction(),false);
            return action==null?none("RUN-Attack964-no-writer"):write(Site.RUN_UPDATE,action,
                    SourceMovementAnimationRate.runRateFromMinecraftSpeed(speedBlocksPerMinecraftTick));
        }
        if(gate.jump48()==Truth.UNKNOWN)return unknown("RUN-Jump48-unobserved");
        boolean boost=gate.jump48()==Truth.YES;
        if(boost){
            if(gate.contactD8c()==Truth.YES||gate.terrainD48()!=null&&(gate.terrainD48()&0x400)==0)return none("RUN-boost-terrain-or-contact-blocker");
            if(gate.terrainD48()==null||gate.contactD8c()==Truth.UNKNOWN)return unknown("RUN-boost-D48-or-D8C-unobserved");
        }
        String action=directional(inputDirection,boost);
        return action==null?none("RUN-input-direction-no-writer"):write(Site.RUN_UPDATE,action,
                boost?1:SourceMovementAnimationRate.runRateFromMinecraftSpeed(speedBlocksPerMinecraftTick));
    }
    private static String directional(int direction,boolean boost) {
        String suffix=switch(direction){case 1,5,7->"forward";case 2,6,8->"backward";case 3->"right";case 4->"left";default->null;};
        return suffix==null?null:(boost?"boost_":"run_")+suffix+(boost?"_02":"");
    }
}
