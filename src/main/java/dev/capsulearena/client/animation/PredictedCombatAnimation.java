package dev.capsulearena.client.animation;

/** Local presentation prediction, never damage/authority. Confirmation must not restart the clip. */
public final class PredictedCombatAnimation {
    public enum Result { NONE, PENDING, CONFIRMED, REJECTED }
    private String animation;
    private int baseSequence,startTick,timeoutTicks;
    private dev.capsulearena.combat.AttackState expectedState;
    private dev.capsulearena.data.AnimationSlot fallbackSlot;
    private float playbackRate = 1.0f;
    public void request(String animation,int sequence,int tick,int timeout) {
        request(animation, sequence, tick, timeout, null, null, 1.0f);
    }
    public void request(String animation,int sequence,int tick,int timeout,
                        dev.capsulearena.combat.AttackState expectedState,
                        dev.capsulearena.data.AnimationSlot fallbackSlot,
                        float playbackRate) {
        if(animation==null || animation.isBlank() || timeout<1)throw new IllegalArgumentException("invalid presentation prediction");
        this.animation=animation;baseSequence=sequence;startTick=tick;timeoutTicks=timeout;
        this.expectedState=expectedState;this.fallbackSlot=fallbackSlot;
        this.playbackRate=Float.isFinite(playbackRate)&&playbackRate>0?playbackRate:1.0f;
    }
    public String animation(){return animation;}
    public dev.capsulearena.combat.AttackState expectedState(){return expectedState;}
    public dev.capsulearena.data.AnimationSlot fallbackSlot(){return fallbackSlot;}
    public float playbackRate(){return playbackRate;}
    public boolean active(){return animation!=null;}
    public void clear(){animation=null;expectedState=null;fallbackSlot=null;playbackRate=1.0f;}
    public Result reconcile(int sequence,String authoritativeAnimation,boolean expectedStateMatched,int tick) {
        if(!active())return Result.NONE;
        if(sequence==baseSequence && tick-startTick<=timeoutTicks)return Result.PENDING;
        boolean confirmed=sequence!=baseSequence && expectedStateMatched && animation.equals(authoritativeAnimation);
        clear();return confirmed?Result.CONFIRMED:Result.REJECTED;
    }
}
