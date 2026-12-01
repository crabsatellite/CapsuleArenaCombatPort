package dev.capsulearena.movement;

/** Owner/form/action-bound MC receipt consumer. It does not infer a native
 * ground admission from a later-arriving vanilla vehicle position. The world
 * adapter already delegates vehicle prediction to its controlling client;
 * this bridge validates order/lifecycle and owns exact-once gauge events. */
public final class SourceJumpGaugeBridge {
    public record Result(boolean accepted,float admissionCost,String disposition){}
    private long lastSample;
    private boolean started,released,secondUsed;
    private SourceJumpGaugeFrame frame=SourceJumpGaugeFrame.unavailable(0);
    public SourceJumpGaugeFrame frame(){return frame;}
    public void reset(){lastSample=0;started=released=secondUsed=false;frame=SourceJumpGaugeFrame.unavailable(0);}
    public void invalidate(){started=released=secondUsed=false;frame=SourceJumpGaugeFrame.unavailable(lastSample);}
    public Result apply(SourceJumpGaugeFrame next,String unit,int actionSequence,
                        boolean held,boolean dive,boolean contextEligible,float gauge){
        return apply(next,unit,actionSequence,held,dive,contextEligible,gauge,false);
    }

    public Result apply(SourceJumpGaugeFrame next,String unit,int actionSequence,
                        boolean held,boolean dive,boolean contextEligible,float gauge,
                        boolean freeSecondJump){
        return apply(next,unit,actionSequence,held,dive,contextEligible,gauge,freeSecondJump,false);
    }

    public Result apply(SourceJumpGaugeFrame next,String unit,int actionSequence,
                        boolean held,boolean dive,boolean contextEligible,float gauge,
                        boolean freeSecondJump,boolean releasedInTick){
        if(next.sample()<=lastSample&&next.sample()!=0)return new Result(false,0,"duplicate-or-stale");
        if(next.sample()>0)lastSample=next.sample();
        if(!next.available()){invalidate();return new Result(true,0,"unavailable-domain");}
        if(!contextEligible||dive||!next.unit().equals(unit)||next.actionSequence()!=actionSequence){
            invalidate();return new Result(false,0,"owner-form-action-context-mismatch");}
        float cost=0;
        switch(next.phase()){
            case GROUND_START -> {if(!held)return refuse();started=true;released=secondUsed=false;}
            case IDLE -> {if(held)return refuse();started=released=secondUsed=false;}
            case HELD -> {if(!held||!started||released)return refuse();}
            case RELEASED -> {if(!started)return refuse();released=true;}
            case SECOND_START -> {
                if(!held||!started||(!released&&!releasedInTick)||secondUsed||!Float.isFinite(gauge)||gauge<25)return refuse();
                secondUsed=true;released=false;cost=freeSecondJump?0:15;
            }
            default -> throw new IllegalStateException("unhandled jump phase");
        }
        frame=next;return new Result(true,cost,"source-jump-control-receipt");
    }
    private Result refuse(){invalidate();return new Result(false,0,"jump-lifecycle-refused");}
}
