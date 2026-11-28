package dev.capsulearena.client.animation;

/** Local presentation prediction, never damage/authority. Confirmation must not restart the clip. */
public final class PredictedCombatAnimation {
    public enum Result { NONE, PENDING, CONFIRMED, REJECTED }
    private String animation;
    private int baseSequence,startTick,timeoutTicks;
    public void request(String animation,int sequence,int tick,int timeout) {
        if(animation==null || animation.isBlank() || timeout<1)throw new IllegalArgumentException("invalid presentation prediction");
        this.animation=animation;baseSequence=sequence;startTick=tick;timeoutTicks=timeout;
    }
    public String animation(){return animation;}
    public boolean active(){return animation!=null;}
    public void clear(){animation=null;}
    public Result reconcile(int sequence,String authoritativeAnimation,boolean expectedState,int tick) {
        if(!active())return Result.NONE;
        if(sequence==baseSequence && tick-startTick<=timeoutTicks)return Result.PENDING;
        boolean confirmed=sequence!=baseSequence && expectedState && animation.equals(authoritativeAnimation);
        clear();return confirmed?Result.CONFIRMED:Result.REJECTED;
    }
}
