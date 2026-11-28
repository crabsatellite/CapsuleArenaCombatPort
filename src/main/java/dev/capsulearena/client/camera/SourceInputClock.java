package dev.capsulearena.client.camera;

/** Native 0053D210 update deadline; separate from both renderer FPS and Minecraft TPS. */
public final class SourceInputClock {
    public static final int FORCED_UPDATE_HZ = 60; // C4DE0E overrides the parsed XML value.
    public static final float MAX_STEP_SECONDS = Float.intBitsToFloat(0x3DAAAAAB);
    private SourceInputClock() {}

    /** Native nine-float object layout, including its reserved final field. */
    public record State(float frequency, float statisticsElapsed, float statisticsCount,
                        float deadline, float carry, float stepSeconds, float interval,
                        float totalElapsed, float reserved) {
        public static State initial() {
            return new State(0,0,0,0,0,0,1.0f/FORCED_UPDATE_HZ,0,0);
        }
        public float[] fields() {
            return new float[]{frequency,statisticsElapsed,statisticsCount,deadline,carry,
                    stepSeconds,interval,totalElapsed,reserved};
        }
    }
    public record Result(State state, boolean accepted) {}

    public static Result advance(State old, float elapsedSeconds) {
        if (!Float.isFinite(elapsedSeconds) || elapsedSeconds < 0) {
            throw new IllegalArgumentException("elapsed input-clock time must be finite and nonnegative");
        }
        float total=old.totalElapsed()+elapsedSeconds;
        float deadline=old.deadline()+elapsedSeconds;
        float statisticsElapsed=old.statisticsElapsed()+elapsedSeconds;
        float count=old.statisticsCount(),frequency=old.frequency();
        if (statisticsElapsed>=1.0f) {
            frequency=count/statisticsElapsed;count=0;statisticsElapsed=0;
        }
        float carry=old.carry(),step=old.stepSeconds();
        boolean accepted=deadline>0.0f;
        if (accepted) {
            count+=1.0f;
            step=carry+elapsedSeconds;
            if (step<=MAX_STEP_SECONDS || step>1.0f) carry=0;
            else { carry=step-MAX_STEP_SECONDS;step=MAX_STEP_SECONDS; }
            deadline-=old.interval();
            if (deadline>=2.0f) deadline=0;
        } else carry+=elapsedSeconds;
        return new Result(new State(frequency,statisticsElapsed,count,deadline,carry,step,
                old.interval(),total,old.reserved()),accepted);
    }
}
