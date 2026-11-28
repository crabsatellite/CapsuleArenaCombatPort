package dev.combatcontent.kernel;

/** Explicit near/far application point; policy, units and admissible inputs belong to the caller. */
public final class DistanceGain {
    private DistanceGain(){}
    public static float linear(double distance,float near,float far,float nearGain,float farGain){
        if(distance<=near)return nearGain;
        return farGain*(float)Math.max(0,1-(distance-near)/(far-near));
    }
}
