package dev.capsulearena.vfx;

/** Supplied-input native SpawnParticles/SpawnParticle timing, in source seconds. */
public final class SourceParticleBirthTiming {
    public static final float REBIRTH_MINIMUM_SECONDS=0.0001f;
    private SourceParticleBirthTiming() {}

    public static Schedule schedule(float accumulator,float rate,float delta,int capacity) {
        if((!Float.isFinite(accumulator)&&accumulator!=Float.POSITIVE_INFINITY)
                ||(!Float.isFinite(rate)&&rate!=Float.POSITIVE_INFINITY)||!Float.isFinite(delta)||capacity<0)
            throw new IllegalArgumentException("supported particle schedule and nonnegative capacity required");
        if(rate<=0)return new Schedule(0,0,0,0);
        float total=accumulator+rate*delta;
        if(Float.isNaN(total))throw new IllegalArgumentException("native NaN math-error policy is not attributed");
        // Original C3AF30 -> C7BFE0 CVTTSD2SI returns INT_MIN on +Inf or
        // out-of-int32 floor. Native clamps that count to zero and retains the
        // IEEE remainder. Do not throw on automatic rate after time decay to0,
        // saturate Java's cast to INT_MAX, or silently reset the accumulator.
        double floored=Math.floor(total);
        int whole=Double.isFinite(floored)&&floored>=Integer.MIN_VALUE&&floored<=Integer.MAX_VALUE
                ?(int)floored:Integer.MIN_VALUE;
        float interval=1.0f/rate;
        float first=(float)((double)interval*accumulator+delta-interval);
        return new Schedule(Math.min(capacity,Math.max(0,whole)),total-whole,first,interval);
    }

    public static boolean expired(float age,float lifetime){return age>lifetime;}
    public static boolean requiresBirthRecycling(float age,float lifetime,float birth){
        return expired(age,lifetime)&&lifetime!=0&&birth>REBIRTH_MINIMUM_SECONDS;
    }
    public static float recycleBirthTime(float birth,float lifetime){return birth%lifetime;}
    public static float respawnTime(float age,float lifetime,float sampledInitialAge){
        return lifetime==0?0:(age-lifetime+sampledInitialAge)%lifetime;
    }
    public record Schedule(int count,float remaining,float firstBirthAge,float interval){
        public float birthAge(int index){
            if(index<0||index>=count)throw new IndexOutOfBoundsException(index);
            return (float)((double)firstBirthAge-(double)index*interval);
        }
    }
}
