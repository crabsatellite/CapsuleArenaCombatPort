package dev.combatcontent.runtime;

/** Actor-owned script step and timers. The host supplies the ordered 60 Hz updates. */
public final class ScriptActorClock {
    private int step;
    private int eventCalls;
    private int timeOrigin;
    private int sampledElapsed;

    public int step() { return step; }

    public int changeStep(int requested) {
        step = requested == 0 ? step + 1 : requested;
        return step;
    }

    public void resetEventTime() { eventCalls = 0; }

    /** This timer counts calls whose threshold has not yet been met. */
    public boolean checkEventTime(int seconds) {
        if (seconds * 60 < eventCalls) return true;
        eventCalls++;
        return false;
    }

    public void initializeTimeCount(long sourceUpdate) {
        timeOrigin = (int) (sourceUpdate & 0xffff);
        sampledElapsed = 0;
    }

    /** Compare the preceding sample before reading the current 16-bit scene counter. */
    public boolean checkTimeCount(float seconds, long sourceUpdate) {
        if (seconds * 60.0f < (float) Integer.toUnsignedLong(sampledElapsed)) return true;
        sampledElapsed = (int) (sourceUpdate & 0xffff) - timeOrigin;
        return false;
    }
}
