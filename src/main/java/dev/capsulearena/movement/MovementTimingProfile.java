package dev.capsulearena.movement;

/**
 * Central timing profile for movement-state phase windows.
 *
 * <p>original advances several movement phases from animation-complete callbacks.
 * Until OBS animation callbacks are fed back into {@link MovementFSM}, the Java
 * runtime uses this profile as the single source of truth for those tick windows.
 */
public final class MovementTimingProfile {

    public static final MovementTimingProfile DEFAULT = new MovementTimingProfile(
            5,   // boost_start -> boost_dash window for boost_*_01
            10,  // boost_end maximum deceleration window for boost_*_03
            5,   // thrust_start -> thrust_dash window for boost_left/right_01
            10,  // thrust_dash maximum deceleration window
            5,   // thrust_end recovery window for boost_left/right_03
            20,  // transform animation window
            10,  // post-transform settle window
            8,   // quick dash window
            20,  // hurt recovery window
            KnockbackCalculator.KNOCKDOWN_DURATION_TICKS,
            15,  // knockdown get-up animation window
            5,   // knock-up landing grace before recovery
            10   // appear animation window
    );

    private final int boostStartTicks;
    private final int boostEndTicks;
    private final int thrustStartTicks;
    private final int thrustDashTicks;
    private final int thrustEndTicks;
    private final int transformTicks;
    private final int transformRecoveryTicks;
    private final int dashTicks;
    private final int hurtRecoveryTicks;
    private final int knockdownRecoveryTicks;
    private final int knockdownGetupTicks;
    private final int knockUpLandingGraceTicks;
    private final int appearTicks;

    public MovementTimingProfile(
            int boostStartTicks,
            int boostEndTicks,
            int thrustStartTicks,
            int thrustDashTicks,
            int thrustEndTicks,
            int transformTicks,
            int transformRecoveryTicks,
            int dashTicks,
            int hurtRecoveryTicks,
            int knockdownRecoveryTicks,
            int knockdownGetupTicks,
            int knockUpLandingGraceTicks,
            int appearTicks) {
        this.boostStartTicks = positive("boostStartTicks", boostStartTicks);
        this.boostEndTicks = positive("boostEndTicks", boostEndTicks);
        this.thrustStartTicks = positive("thrustStartTicks", thrustStartTicks);
        this.thrustDashTicks = positive("thrustDashTicks", thrustDashTicks);
        this.thrustEndTicks = positive("thrustEndTicks", thrustEndTicks);
        this.transformTicks = positive("transformTicks", transformTicks);
        this.transformRecoveryTicks = positive("transformRecoveryTicks", transformRecoveryTicks);
        this.dashTicks = positive("dashTicks", dashTicks);
        this.hurtRecoveryTicks = positive("hurtRecoveryTicks", hurtRecoveryTicks);
        this.knockdownRecoveryTicks = positive("knockdownRecoveryTicks", knockdownRecoveryTicks);
        this.knockdownGetupTicks = positive("knockdownGetupTicks", knockdownGetupTicks);
        this.knockUpLandingGraceTicks = positive("knockUpLandingGraceTicks", knockUpLandingGraceTicks);
        this.appearTicks = positive("appearTicks", appearTicks);
    }

    public int boostStartTicks() {
        return boostStartTicks;
    }

    public int boostEndTicks() {
        return boostEndTicks;
    }

    public int thrustStartTicks() {
        return thrustStartTicks;
    }

    public int thrustDashTicks() {
        return thrustDashTicks;
    }

    public int thrustEndTicks() {
        return thrustEndTicks;
    }

    public int transformTicks() {
        return transformTicks;
    }

    public int transformRecoveryTicks() {
        return transformRecoveryTicks;
    }

    public int dashTicks() {
        return dashTicks;
    }

    public int hurtRecoveryTicks() {
        return hurtRecoveryTicks;
    }

    public int knockdownRecoveryTicks() {
        return knockdownRecoveryTicks;
    }

    public int knockdownGetupTicks() {
        return knockdownGetupTicks;
    }

    public int knockUpLandingGraceTicks() {
        return knockUpLandingGraceTicks;
    }

    public int appearTicks() {
        return appearTicks;
    }

    private static int positive(String name, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
