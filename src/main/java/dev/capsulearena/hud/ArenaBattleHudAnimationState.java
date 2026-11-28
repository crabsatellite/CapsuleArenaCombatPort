package dev.capsulearena.hud;

import java.util.function.IntSupplier;

/**
 * Client-side visual history for source HUD values that intentionally lag the
 * server-authored carrier. Gameplay values never flow back through this class.
 */
public final class ArenaBattleHudAnimationState {
    /** Exact binary constants used by FUN_00A9CD70 before CPlayerInfo drawing. */
    public static final double CURRENT_WEIGHT = 0.05000000074505806;
    public static final double PREVIOUS_WEIGHT = 0.949999988079071;
    public static final int SOURCE_UPDATES_PER_MINECRAFT_TICK = 3;
    public static final int DAMAGE_SHAKE_MILLISECONDS = 250;
    public static final float DAMAGE_SHAKE_MIN_OFFSET = -10.0f;
    public static final float DAMAGE_SHAKE_MAX_OFFSET = 10.0f;
    private static final double SOURCE_UPDATE_MILLISECONDS = 1000.0 / 60.0;
    private static final int MAX_CATCH_UP_SOURCE_UPDATES = 60 * 60;

    private int carrierId = Integer.MIN_VALUE;
    private int smoothedHealth;
    private int smoothedSpecialPoints;
    private int cachedLiveHealth;
    private float playerInfoOffsetX;
    private float playerInfoOffsetY;
    private ShakeState shakeState = ShakeState.STABLE;
    private double shakeDeadlineMilliseconds;
    private double sourceTimeMilliseconds;
    private double lastSourceClockMilliseconds = Double.NaN;
    private boolean initialized;
    private final IntSupplier sourceRandom15;

    public ArenaBattleHudAnimationState() {
        this(new VisualCrtRandom());
    }

    ArenaBattleHudAnimationState(IntSupplier sourceRandom15) {
        if (sourceRandom15 == null) {
            throw new IllegalArgumentException("sourceRandom15 is required");
        }
        this.sourceRandom15 = sourceRandom15;
    }

    /** Advance one authenticated 60 Hz source update; used by headless tests. */
    public VisualState advance(int currentCarrierId, ArenaBattleHudState state) {
        return advanceValues(currentCarrierId, SourceValues.from(state));
    }

    public VisualState advanceValues(
            int currentCarrierId, SourceValues values) {
        if (!initialized || carrierId != currentCarrierId) {
            reset(currentCarrierId, values);
            sourceTimeMilliseconds += SOURCE_UPDATE_MILLISECONDS;
            updateDamageShake(
                    Math.max(0, (int) values.health()), sourceTimeMilliseconds);
            return snapshot(values);
        }
        sourceTimeMilliseconds += SOURCE_UPDATE_MILLISECONDS;
        sourceUpdate(values, sourceTimeMilliseconds);
        return snapshot(values);
    }

    /**
     * Advance from a render clock quantized to the source 60 Hz update rate.
     * Rendering the same Minecraft tick at 30, 60, or 144 FPS therefore cannot
     * change HP smoothing or the 250 ms damage-shake duration.
     */
    public VisualState advanceSourceClock(
            int currentCarrierId, double sourceClockMilliseconds,
            ArenaBattleHudState state) {
        return advanceSourceClockValues(
                currentCarrierId, sourceClockMilliseconds, SourceValues.from(state));
    }

    public VisualState advanceSourceClockValues(
            int currentCarrierId, double sourceClockMilliseconds,
            SourceValues values) {
        if (!Double.isFinite(sourceClockMilliseconds)) {
            throw new IllegalArgumentException("source clock must be finite");
        }
        boolean reset = !initialized || carrierId != currentCarrierId
                || (!Double.isNaN(lastSourceClockMilliseconds)
                        && sourceClockMilliseconds < lastSourceClockMilliseconds);
        if (reset) {
            reset(currentCarrierId, values);
            lastSourceClockMilliseconds = sourceClockMilliseconds;
            sourceTimeMilliseconds = sourceClockMilliseconds;
            updateDamageShake(
                    Math.max(0, (int) values.health()), sourceTimeMilliseconds);
        } else {
            double elapsed = sourceClockMilliseconds - lastSourceClockMilliseconds;
            int updates = (int) Math.min(
                    Math.floor((elapsed + 1.0e-7) / SOURCE_UPDATE_MILLISECONDS),
                    MAX_CATCH_UP_SOURCE_UPDATES);
            for (int index = 0; index < updates; index++) {
                lastSourceClockMilliseconds += SOURCE_UPDATE_MILLISECONDS;
                sourceTimeMilliseconds = lastSourceClockMilliseconds;
                sourceUpdate(values, sourceTimeMilliseconds);
            }
        }
        return snapshot(values);
    }

    public VisualState advanceMinecraftTick(
            int currentCarrierId, long minecraftTick, ArenaBattleHudState state) {
        return advanceSourceClock(
                currentCarrierId, minecraftTick * 50.0, state);
    }

    private void reset(int currentCarrierId, SourceValues values) {
        carrierId = currentCarrierId;
        smoothedHealth = Math.max(0, (int) values.health());
        smoothedSpecialPoints = Math.max(0, values.specialPoints());
        // CPlayerInfo's constructor clears +0x1A0. Its first update therefore
        // observes the initial live HP as a change, exactly like FUN_0052EC60.
        cachedLiveHealth = 0;
        playerInfoOffsetX = 0.0f;
        playerInfoOffsetY = 0.0f;
        shakeState = ShakeState.STABLE;
        shakeDeadlineMilliseconds = 0.0;
        sourceTimeMilliseconds = 0.0;
        lastSourceClockMilliseconds = Double.NaN;
        initialized = true;
    }

    private void sourceUpdate(SourceValues values, double nowMilliseconds) {
        int currentHealth = Math.max(0, (int) values.health());
        int currentSpecial = Math.max(0, values.specialPoints());
        smoothedHealth = sourceWeightedStep(currentHealth, smoothedHealth);
        smoothedSpecialPoints = sourceWeightedStep(
                currentSpecial, smoothedSpecialPoints);
        updateDamageShake(currentHealth, nowMilliseconds);
    }

    private void updateDamageShake(int currentHealth, double nowMilliseconds) {
        if (currentHealth <= 0) {
            shakeState = ShakeState.STABLE;
        }
        switch (shakeState) {
            case STABLE -> {
                playerInfoOffsetX = 0.0f;
                playerInfoOffsetY = 0.0f;
            }
            case RANDOM_OFFSET_NEXT -> {
                playerInfoOffsetX = sourceRandomOffset(sourceRandom15.getAsInt());
                playerInfoOffsetY = sourceRandomOffset(sourceRandom15.getAsInt());
                shakeState = shakeDeadlineMilliseconds < nowMilliseconds
                        ? ShakeState.STABLE : ShakeState.BASE_RESET_NEXT;
            }
            case BASE_RESET_NEXT -> {
                playerInfoOffsetX = 0.0f;
                playerInfoOffsetY = 0.0f;
                shakeState = ShakeState.RANDOM_OFFSET_NEXT;
            }
        }
        if (shakeState == ShakeState.STABLE
                && currentHealth != cachedLiveHealth && currentHealth != 0) {
            shakeState = ShakeState.RANDOM_OFFSET_NEXT;
            shakeDeadlineMilliseconds =
                    nowMilliseconds + DAMAGE_SHAKE_MILLISECONDS;
            cachedLiveHealth = currentHealth;
        }
    }

    private VisualState snapshot(SourceValues values) {
        return new VisualState(
                fraction(smoothedHealth, values.maxHealth()),
                fraction(values.health(), values.maxHealth()),
                values.shieldFraction(),
                fraction(values.specialPoints(), values.maxSpecialPoints()),
                playerInfoOffsetX, playerInfoOffsetY, shakeState);
    }

    public static VisualState immediate(ArenaBattleHudState state) {
        return new VisualState(state.healthFraction(), state.healthFraction(),
                state.shieldFraction(), state.specialFraction(),
                0.0f, 0.0f, ShakeState.STABLE);
    }

    public static int sourceWeightedStep(int current, int previous) {
        return Math.max(0, (int) (current * CURRENT_WEIGHT
                + previous * PREVIOUS_WEIGHT));
    }

    public static float sourceRandomOffset(int random15) {
        int bounded = Math.clamp(random15, 0, 0x7fff);
        return DAMAGE_SHAKE_MIN_OFFSET
                + Math.abs(DAMAGE_SHAKE_MAX_OFFSET - DAMAGE_SHAKE_MIN_OFFSET)
                * (bounded / 32767.0f);
    }

    private static float fraction(int value, float maximum) {
        if (!Float.isFinite(maximum) || maximum <= 0.0f) return 0.0f;
        return Math.clamp(value / maximum, 0.0f, 1.0f);
    }

    private static float fraction(float value, float maximum) {
        if (!Float.isFinite(value) || !Float.isFinite(maximum)
                || maximum <= 0.0f) return 0.0f;
        return Math.clamp(value / maximum, 0.0f, 1.0f);
    }

    public record VisualState(
            float smoothedHealthFraction,
            float healthFraction,
            float shieldFraction,
            float specialFraction,
            float playerInfoOffsetX,
            float playerInfoOffsetY,
            ShakeState shakeState
    ) {
        public VisualState {
            smoothedHealthFraction = clamp(smoothedHealthFraction);
            healthFraction = clamp(healthFraction);
            shieldFraction = clamp(shieldFraction);
            specialFraction = clamp(specialFraction);
            if (!Float.isFinite(playerInfoOffsetX)
                    || !Float.isFinite(playerInfoOffsetY)
                    || playerInfoOffsetX < DAMAGE_SHAKE_MIN_OFFSET
                    || playerInfoOffsetX > DAMAGE_SHAKE_MAX_OFFSET
                    || playerInfoOffsetY < DAMAGE_SHAKE_MIN_OFFSET
                    || playerInfoOffsetY > DAMAGE_SHAKE_MAX_OFFSET
                    || shakeState == null) {
                throw new IllegalArgumentException("invalid CPlayerInfo visual state");
            }
        }

        private static float clamp(float value) {
            return Float.isFinite(value) ? Math.clamp(value, 0.0f, 1.0f) : 0.0f;
        }
    }

    public enum ShakeState {
        STABLE,
        RANDOM_OFFSET_NEXT,
        BASE_RESET_NEXT
    }

    public record SourceValues(
            float health,
            float maxHealth,
            float shieldFraction,
            int specialPoints,
            int maxSpecialPoints
    ) {
        public SourceValues {
            if (!Float.isFinite(health) || !Float.isFinite(maxHealth)
                    || !Float.isFinite(shieldFraction)) {
                throw new IllegalArgumentException("CPlayerInfo values must be finite");
            }
        }

        static SourceValues from(ArenaBattleHudState state) {
            return new SourceValues(
                    state.health(), state.maxHealth(), state.shieldFraction(),
                    state.specialPoints(), state.maxSpecialPoints());
        }
    }

    /** Local visual CRT adapter; the original shared seed schedule remains differential-open. */
    private static final class VisualCrtRandom implements IntSupplier {
        private int state = 1;

        @Override
        public int getAsInt() {
            state = state * 214013 + 2531011;
            return (state >>> 16) & 0x7fff;
        }
    }
}
