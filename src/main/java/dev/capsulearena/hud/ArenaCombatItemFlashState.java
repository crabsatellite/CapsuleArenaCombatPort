package dev.capsulearena.hud;

/**
 * Source-frame state for the full-screen battle-item flash.
 *
 * <p>{@code original client 0x004ADA40} starts at alpha zero with a +10 step and
 * white RGB for Feature 22. {@code 0x004ADA70} restarts at alpha 255 with a
 * -1 step when the active item expires. The main frame update in
 * {@code 0x004BC620} applies the integer step once per 60 Hz source update,
 * clamps at 0/255, and clears the transition state. The draw path in
 * {@code 0x004AF850} combines {@code alpha << 24 | rgb} over the literal
 * 1024x768 source viewport.p>
 */
public final class ArenaCombatItemFlashState {
    public static final int FADE_IN_STEP = 10;
    public static final int FADE_OUT_STEP = 1;
    public static final int COLOR_RGB = 0x00FFFFFF;
    private static final double SOURCE_UPDATE_MILLISECONDS = 1000.0 / 60.0;
    private static final int MAX_CATCH_UP_SOURCE_UPDATES = 60 * 60;

    private int carrierId = Integer.MIN_VALUE;
    private double lastSourceClockMilliseconds = Double.NaN;
    private int alpha;
    private Phase phase = Phase.CLEAR;
    private boolean active;
    private boolean initialized;

    /** Quantized 60 Hz client-render entry; independent of physical FPS. */
    public VisualState advanceSourceClock(
            int currentCarrierId, double sourceClockMilliseconds,
            boolean flashStatusActive) {
        if (!Double.isFinite(sourceClockMilliseconds)) {
            throw new IllegalArgumentException("source clock must be finite");
        }
        boolean reset = !initialized || carrierId != currentCarrierId
                || (!Double.isNaN(lastSourceClockMilliseconds)
                && sourceClockMilliseconds < lastSourceClockMilliseconds);
        if (reset) {
            reset(currentCarrierId, flashStatusActive);
            lastSourceClockMilliseconds = sourceClockMilliseconds;
            sourceUpdate();
        } else {
            transition(flashStatusActive);
            double elapsed = sourceClockMilliseconds - lastSourceClockMilliseconds;
            int updates = (int) Math.min(
                    Math.floor((elapsed + 1.0e-7) / SOURCE_UPDATE_MILLISECONDS),
                    MAX_CATCH_UP_SOURCE_UPDATES);
            for (int index = 0; index < updates; index++) {
                sourceUpdate();
                lastSourceClockMilliseconds += SOURCE_UPDATE_MILLISECONDS;
            }
        }
        return snapshot();
    }

    /** Deterministic source-frame entry used by JUnit and GameTest. */
    public VisualState advanceSourceUpdates(
            int currentCarrierId, int sourceUpdates,
            boolean flashStatusActive) {
        if (sourceUpdates < 0) {
            throw new IllegalArgumentException("sourceUpdates must be non-negative");
        }
        if (!initialized || carrierId != currentCarrierId) {
            reset(currentCarrierId, flashStatusActive);
        } else {
            transition(flashStatusActive);
        }
        for (int index = 0; index < sourceUpdates; index++) {
            sourceUpdate();
        }
        return snapshot();
    }

    public void clear() {
        carrierId = Integer.MIN_VALUE;
        lastSourceClockMilliseconds = Double.NaN;
        alpha = 0;
        phase = Phase.CLEAR;
        active = false;
        initialized = false;
    }

    private void reset(int currentCarrierId, boolean flashStatusActive) {
        carrierId = currentCarrierId;
        lastSourceClockMilliseconds = Double.NaN;
        alpha = 0;
        phase = flashStatusActive ? Phase.FADING_IN : Phase.CLEAR;
        active = flashStatusActive;
        initialized = true;
    }

    private void transition(boolean flashStatusActive) {
        if (flashStatusActive == active) return;
        active = flashStatusActive;
        if (active) {
            // FUN_004ADA40(10, 0xFFFFFF)
            alpha = 0;
            phase = Phase.FADING_IN;
        } else {
            // FUN_004ADA70(1) deliberately restarts from full alpha.
            alpha = 255;
            phase = Phase.FADING_OUT;
        }
    }

    private void sourceUpdate() {
        if (phase == Phase.FADING_IN) {
            alpha = Math.min(255, alpha + FADE_IN_STEP);
            if (alpha == 255) phase = Phase.SOLID;
        } else if (phase == Phase.FADING_OUT) {
            alpha = Math.max(0, alpha - FADE_OUT_STEP);
            if (alpha == 0) phase = Phase.CLEAR;
        }
    }

    private VisualState snapshot() {
        return new VisualState(alpha, COLOR_RGB, phase, active);
    }

    public enum Phase {
        CLEAR,
        FADING_IN,
        SOLID,
        FADING_OUT
    }

    public record VisualState(int alpha, int colorRgb, Phase phase, boolean active) {
        public VisualState {
            alpha = Math.clamp(alpha, 0, 255);
            colorRgb &= 0x00FFFFFF;
            if (phase == null) throw new IllegalArgumentException("phase is required");
        }

        public int argb() {
            return alpha << 24 | colorRgb;
        }
    }
}
