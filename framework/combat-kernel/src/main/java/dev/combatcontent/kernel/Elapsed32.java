package dev.combatcontent.kernel;

/** Explicit signed low-32 elapsed comparison. Clock units/ownership are inputs. */
public final class Elapsed32 {
    public static boolean exceeds(int since,int now,int limit){if(limit<0)throw new IllegalArgumentException("nonnegative elapsed limit required");return now-since>limit;}
    private Elapsed32(){}
}
