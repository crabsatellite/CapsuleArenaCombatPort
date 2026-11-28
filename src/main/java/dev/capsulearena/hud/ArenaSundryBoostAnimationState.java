package dev.capsulearena.hud;

/**
 * Client visual state for the real {@code CSundryInfo} Boost consumer.
 *
 * <p>Source: original client {@code FUN_006254C0} and {@code FUN_00625790}. The
 * original update loop runs at 60 Hz; Minecraft advances three source updates
 * per 20 Hz game tick. The smoothed value is retained because CSundryInfo owns
 * it, but the authenticated draw consumer clips the bar from the live Boost
 * current/max values.
 */
public final class ArenaSundryBoostAnimationState {
    public static final int SOURCE_UPDATES_PER_MINECRAFT_TICK = 3;
    public static final float PREVIOUS_WEIGHT = 0.8f;
    public static final float CURRENT_WEIGHT = 0.2f;
    public static final int FULL_HOLD_MILLISECONDS = 1_000;
    public static final int FADE_OUT_ALPHA_PER_SOURCE_UPDATE = 2;
    public static final int FADE_IN_ALPHA_PER_SOURCE_UPDATE = 12;
    private static final double SOURCE_UPDATE_MILLISECONDS = 1000.0 / 60.0;
    private static final int MAX_CATCH_UP_SOURCE_UPDATES = 60 * 60;

    private int carrierId = Integer.MIN_VALUE;
    private double lastSourceClockMilliseconds = Double.NaN;
    private float smoothedBoost;
    private int alpha = 255;
    private Phase phase = Phase.VISIBLE;
    private double sourceTimeMilliseconds;
    private double fullFadeDeadlineMilliseconds;
    private boolean initialized;

    public VisualState advanceMinecraftTick(
            int currentCarrierId, long minecraftTick, ArenaBattleHudState state) {
        return advanceSourceClock(
                currentCarrierId, minecraftTick * 50.0, state);
    }

    /** Quantized 60 Hz client-render entry; independent of physical FPS. */
    public VisualState advanceSourceClock(
            int currentCarrierId, double sourceClockMilliseconds,
            ArenaBattleHudState state) {
        if (!Double.isFinite(sourceClockMilliseconds)) {
            throw new IllegalArgumentException("source clock must be finite");
        }
        boolean reset = !initialized || carrierId != currentCarrierId
                || (!Double.isNaN(lastSourceClockMilliseconds)
                        && sourceClockMilliseconds < lastSourceClockMilliseconds);
        if (reset) {
            reset(currentCarrierId, state.boost());
            lastSourceClockMilliseconds = sourceClockMilliseconds;
            // Binding initializes the cached Boost, then the normal update pass
            // observes full/not-full state in the same source frame.
            sourceUpdate(state.boost(), state.maxBoost());
        } else {
            double elapsed = sourceClockMilliseconds - lastSourceClockMilliseconds;
            int updates = (int) Math.min(
                    Math.floor((elapsed + 1.0e-7) / SOURCE_UPDATE_MILLISECONDS),
                    MAX_CATCH_UP_SOURCE_UPDATES);
            for (int index = 0; index < updates; index++) {
                sourceUpdate(state.boost(), state.maxBoost());
                lastSourceClockMilliseconds += SOURCE_UPDATE_MILLISECONDS;
            }
        }
        return snapshot(state.boost(), state.maxBoost(),
                state.meleeBoostDrainFactor(), state.rangeBoostDrainFactor(),
                state.specialBoostDrainFactor());
    }

    /** Deterministic source-frame entry used by JUnit and GameTest. */
    public VisualState advanceSourceUpdates(
            int currentCarrierId, int sourceUpdates,
            float boost, float maxBoost,
            float meleeDrain, float rangeDrain, float specialDrain) {
        if (sourceUpdates < 0) {
            throw new IllegalArgumentException("sourceUpdates must be non-negative");
        }
        if (!initialized || carrierId != currentCarrierId) {
            reset(currentCarrierId, boost);
        }
        for (int index = 0; index < sourceUpdates; index++) {
            sourceUpdate(boost, maxBoost);
        }
        return snapshot(boost, maxBoost, meleeDrain, rangeDrain, specialDrain);
    }

    public static VisualState immediate(ArenaBattleHudState state) {
        return new VisualState(
                fraction(state.boost(), state.maxBoost()),
                fraction(state.boost(), state.maxBoost()),
                255,
                selectFill(state.meleeBoostDrainFactor(),
                        state.rangeBoostDrainFactor(),
                        state.specialBoostDrainFactor()),
                isFull(state.boost(), state.maxBoost())
                        ? Phase.FULL_HOLD : Phase.VISIBLE);
    }

    /** Deterministic client-test fence; production callers never reset the live carrier. */
    public void resetForTest(int currentCarrierId, float boost) {
        reset(currentCarrierId, boost);
    }

    /** Positive modifiers have the same precedence as FUN_00625790. */
    public static ArenaBattleHudLayout.SundryBoostFill selectFill(
            float meleeDrain, float rangeDrain, float specialDrain) {
        if (positive(meleeDrain) || positive(rangeDrain) || positive(specialDrain)) {
            return ArenaBattleHudLayout.SundryBoostFill.DRAIN_DISCOUNT;
        }
        if (negative(meleeDrain) || negative(rangeDrain) || negative(specialDrain)) {
            return ArenaBattleHudLayout.SundryBoostFill.DRAIN_PENALTY;
        }
        return ArenaBattleHudLayout.SundryBoostFill.DEFAULT;
    }

    private void reset(int currentCarrierId, float boost) {
        carrierId = currentCarrierId;
        lastSourceClockMilliseconds = Double.NaN;
        smoothedBoost = finiteOrZero(boost);
        alpha = 255;
        phase = Phase.VISIBLE;
        sourceTimeMilliseconds = 0.0;
        fullFadeDeadlineMilliseconds = 0.0;
        initialized = true;
    }

    private void sourceUpdate(float boost, float maxBoost) {
        sourceTimeMilliseconds += SOURCE_UPDATE_MILLISECONDS;
        float live = finiteOrZero(boost);
        float maximum = finiteOrZero(maxBoost);
        smoothedBoost = smoothedBoost * PREVIOUS_WEIGHT + live * CURRENT_WEIGHT;
        smoothedBoost = Math.clamp(smoothedBoost, 0.0f, Math.max(0.0f, maximum));

        if (isFull(live, maximum)) {
            if (phase == Phase.VISIBLE) {
                phase = Phase.FULL_HOLD;
                fullFadeDeadlineMilliseconds =
                        sourceTimeMilliseconds + FULL_HOLD_MILLISECONDS;
            }
        } else {
            phase = Phase.FADING_IN;
        }

        switch (phase) {
            case FULL_HOLD -> {
                if (fullFadeDeadlineMilliseconds < sourceTimeMilliseconds) {
                    phase = Phase.FADING_OUT;
                }
            }
            case FADING_OUT -> {
                alpha = Math.clamp(
                        alpha - FADE_OUT_ALPHA_PER_SOURCE_UPDATE, 0, 255);
                if (alpha == 0) phase = Phase.HIDDEN;
            }
            case FADING_IN -> {
                alpha = Math.clamp(
                        alpha + FADE_IN_ALPHA_PER_SOURCE_UPDATE, 0, 255);
                if (alpha == 255) phase = Phase.VISIBLE;
            }
            case VISIBLE, HIDDEN -> {
                // Source states 0 and 3 are stable until full/not-full changes.
            }
        }
    }

    private VisualState snapshot(
            float boost, float maxBoost,
            float meleeDrain, float rangeDrain, float specialDrain) {
        return new VisualState(
                fraction(boost, maxBoost), fraction(smoothedBoost, maxBoost),
                alpha, selectFill(meleeDrain, rangeDrain, specialDrain), phase);
    }

    private static boolean isFull(float value, float maximum) {
        return Float.isFinite(value) && Float.isFinite(maximum)
                && maximum > 0.0f && value == maximum;
    }

    private static boolean positive(float value) {
        return Float.isFinite(value) && value > 0.0f;
    }

    private static boolean negative(float value) {
        return Float.isFinite(value) && value < 0.0f;
    }

    private static float finiteOrZero(float value) {
        return Float.isFinite(value) ? value : 0.0f;
    }

    private static float fraction(float value, float maximum) {
        if (!Float.isFinite(value) || !Float.isFinite(maximum) || maximum <= 0.0f) {
            return 0.0f;
        }
        return Math.clamp(value / maximum, 0.0f, 1.0f);
    }

    public enum Phase {
        VISIBLE,
        FULL_HOLD,
        FADING_OUT,
        HIDDEN,
        FADING_IN
    }

    public record VisualState(
            float liveFraction,
            float smoothedFraction,
            int alpha,
            ArenaBattleHudLayout.SundryBoostFill fill,
            Phase phase
    ) {
        public VisualState {
            liveFraction = Math.clamp(liveFraction, 0.0f, 1.0f);
            smoothedFraction = Math.clamp(smoothedFraction, 0.0f, 1.0f);
            alpha = Math.clamp(alpha, 0, 255);
            if (fill == null || phase == null) {
                throw new IllegalArgumentException("Boost visual state must be complete");
            }
        }
    }
}
