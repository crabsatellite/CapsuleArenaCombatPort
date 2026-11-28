package dev.combatcontent.kernel;

/** Explicit target-owned integer pressure. No combo deadline or source unit. */
public final class ThresholdAccumulator {
    public record Result(int previous,int applied,int next,boolean crossed){}
    public static Result apply(int previous,int amount,int threshold){
        if(threshold<1)throw new IllegalArgumentException("positive threshold required");
        int before=Math.max(0,previous),applied=Math.max(0,amount);long sum=(long)before+applied;boolean crossed=sum>=threshold;
        return new Result(before,applied,crossed?0:(int)Math.min(Integer.MAX_VALUE,sum),crossed);
    }
    private ThresholdAccumulator(){}
}
