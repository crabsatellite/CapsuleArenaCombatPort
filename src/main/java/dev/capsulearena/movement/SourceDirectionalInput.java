package dev.capsulearena.movement;

/** original client 00670E10 command producer, on the 006729FE source-update clock.
 * Minecraft samples keys at 20 Hz; each sample contains three source polls.
 * This is not a claim about native intra-tick hardware event timing. */
public final class SourceDirectionalInput {
    public static final int IDLE = 1, RUN = 2, BOOST = 3;
    public static final int FORWARD = 1, BACKWARD = 2, RIGHT = 4, LEFT = 8;
    public static final int DOUBLE_TAP_SOURCE_FRAMES = 30;
    private int command = IDLE, direction, lastPrimary;
    private long tapAge = DOUBLE_TAP_SOURCE_FRAMES;
    private int previousKeys;
    private Integer previousMinecraftTick;
    private Frame frame = new Frame(snapshot(), snapshot(), snapshot());

    public record Sample(int command, int direction, int lastPrimary, long tapAge) {
        public boolean boosting() { return command == BOOST; }
    }

    public Sample snapshot() { return new Sample(command, direction, lastPrimary, tapAge); }
    /** Keep the pressed poll; it can differ from the following held polls. */
    public record Frame(Sample first, Sample second, Sample third) {}
    public Frame frameSnapshot() { return frame; }

    /** Depletion writes command 2 before the next poll copies the previous command. */
    public void finishDepletedBoost() {
        if (command == BOOST) command = RUN;
    }

    /** Native pressed/held queries are distinct and the command history is
     * copied before the new packet is reset to idle. Poll order is W,S,D,A. */
    public Sample sourcePoll(int pressed, int held) {
        if (((pressed | held) & ~15) != 0 || (pressed & ~held) != 0)
            throw new IllegalArgumentException("Invalid source directional keys");
        tapAge++;
        int previousCommand = command;
        command = IDLE;
        direction = 0;
        for (int index = 0; index < 4; index++) {
            int primary = index + 1;
            int bit = 1 << index;
            if ((pressed & bit) != 0) {
                if (lastPrimary == primary && tapAge < DOUBLE_TAP_SOURCE_FRAMES) {
                    command = BOOST;
                } else {
                    command = RUN;
                    tapAge = 0;
                }
                lastPrimary = direction = primary;
                return snapshot();
            }
            if ((held & bit) == 0) continue;
            if (previousCommand == BOOST && lastPrimary == primary) {
                command = BOOST;
                direction = primary;
                return snapshot();
            }
            command = RUN;
            lastPrimary = direction = primary;
            if (index < 2) {
                if ((held & LEFT) != 0) {
                    direction = index + 7;
                    return snapshot();
                }
                if ((held & RIGHT) != 0) {
                    direction = index + 5;
                    return snapshot();
                }
            }
            // The native held branch continues polling. Opposed held keys
            // therefore do not have the same priority as pressed edges.
        }
        return snapshot();
    }

    public Sample minecraftPoll(int tick, boolean forward, boolean backward, boolean right, boolean left) {
        int held = (forward ? FORWARD : 0) | (backward ? BACKWARD : 0)
                | (right ? RIGHT : 0) | (left ? LEFT : 0);
        int pressed = held & ~previousKeys;
        return minecraftPollSubsteps(tick, pressed, held, 0, held, 0, held);
    }

    public Sample minecraftPollSubsteps(int tick,
                                        int pressed0, int held0,
                                        int pressed1, int held1,
                                        int pressed2, int held2) {
        if (previousMinecraftTick != null) {
            long elapsed = (long) tick - previousMinecraftTick;
            if (elapsed <= 0) throw new IllegalStateException("Directional input polled twice or clock regressed");
            if (elapsed > 1) {
                tapAge += (elapsed - 1) * 3;
                previousKeys = 0;
                command = IDLE;
                pressed0 = held0;
            }
        }
        Sample first = sourcePoll(pressed0 & held0, held0);
        Sample second = sourcePoll(pressed1 & held1, held1);
        Sample third = sourcePoll(pressed2 & held2, held2);
        frame = new Frame(first, second, third);
        previousKeys = held2;
        previousMinecraftTick = tick;
        return snapshot();
    }
}
