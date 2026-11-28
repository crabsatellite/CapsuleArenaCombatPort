package dev.capsulearena.movement;

import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;

/** Ordered ForceMove displacement, including the terminal damped Wait step. */
public final class SourceMapFlight {
    public enum Status { IDLE, ACTIVE, LANDING, COMPLETED, INTERRUPTED }

    public record LandingProfile(float runStep, float gravity, double unitsPerBlock) {
        public LandingProfile {
            if (!Float.isFinite(runStep) || runStep <= 0 || !Float.isFinite(gravity) || gravity <= 0
                    || !Double.isFinite(unitsPerBlock) || unitsPerBlock <= 0)
                throw new IllegalArgumentException("invalid ordinary landing profile");
        }
    }

    public record Arrival(Vec3 support, LandingProfile profile, int updates, double contactTolerance) {
        public boolean acceptsContact(Vec3 actual) {
            return actual.subtract(support).horizontalDistance() <= contactTolerance
                    && Math.abs(actual.y - support.y) <= contactTolerance;
        }
    }

    /**
     * Post-Force Move/Jump handoff. The Force tail damps the horizontal carrier twice,
     * while Jump retains the last once-damped vertical carrier. Ordinary goal mode 1
     * applies the live run coefficient until its ten-step arrival radius is reached.
     */
    private static final class AirGoal {
        private final Vec3 support;
        private final LandingProfile profile;
        private Vec3 rawVelocity;
        private boolean atGoal;

        AirGoal(Vec3 forceStep, Vec3 support, LandingProfile profile) {
            this.support = support;
            this.profile = profile;
            Vec3 terminal = forceStep.scale(profile.unitsPerBlock());
            double idle = (double) .9f;
            rawVelocity = new Vec3((float) (terminal.x * idle * idle),
                    (float) (terminal.y * idle), (float) (terminal.z * idle * idle));
        }

        Vec3 next(Vec3 position) {
            Vec3 toward = support.subtract(position).multiply(1, 0, 1);
            atGoal |= toward.horizontalDistance() * profile.unitsPerBlock() <= profile.runStep() * 10.0;
            Vec3 input = atGoal ? Vec3.ZERO : toward.normalize().scale(profile.runStep());
            double retention = atGoal ? (double) .9f : (double) .6f;
            rawVelocity = new Vec3((float) (rawVelocity.x * retention + input.x),
                    (float) (rawVelocity.y * (double) .98f - profile.gravity() * (double) .2f),
                    (float) (rawVelocity.z * retention + input.z));
            return rawVelocity.scale(1.0 / profile.unitsPerBlock());
        }

        int updateBound(Vec3 position) {
            // The default Jump recurrence approaches -10 * D10. Compute the
            // updates to half that terminal speed, then bound the remaining drop.
            double terminal = 10.0 * profile.gravity();
            double excess = rawVelocity.y + terminal;
            double retention = (double) .98f;
            double half = terminal * .5;
            double convergence = excess > half ? Math.ceil(Math.log(half / excess) / Math.log(retention)) : 0;
            double retained = Math.pow(retention, convergence);
            double height = (position.y - support.y) * profile.unitsPerBlock()
                    + excess * retention * (1 - retained) / (1 - retention) - terminal * convergence;
            double limit = convergence + Math.ceil(Math.max(0, height) / half) + 2;
            return Double.isFinite(limit) && limit < Integer.MAX_VALUE - 1 ? (int) limit : 0;
        }
    }

    /** Predict with the same recurrence consumed at the real post-Force movement boundary. */
    public static Arrival forecastArrival(Vec3 exit, Vec3 forceStep, Vec3 support,
            LandingProfile profile, double contactTolerance, BiPredicate<Vec3, Vec3> clearSegment) {
        var motion = new AirGoal(forceStep, support, profile);
        int limit = motion.updateBound(exit);
        Vec3 from = exit;
        for (int frame = 1; frame <= limit; frame++) {
            Vec3 step = motion.next(from);
            Vec3 next = from.add(step);
            if (step.y < 0 && from.y >= support.y && next.y <= support.y) {
                double fraction = (support.y - from.y) / step.y;
                Vec3 crossing = from.add(step.scale(fraction)).with(net.minecraft.core.Direction.Axis.Y, support.y);
                var arrival = new Arrival(support, profile, frame, contactTolerance);
                return motion.atGoal && arrival.acceptsContact(crossing)
                        && crossing.subtract(support).horizontalDistance() * profile.unitsPerBlock() <= profile.runStep() * 10.0
                        && clearSegment.test(from, crossing) && clearSegment.test(crossing, support) ? arrival : null;
            }
            if (!clearSegment.test(from, next)) return null;
            from = next;
        }
        return null;
    }

    private final Vec3 velocity;
    private final int updates;
    private final Arrival arrival;
    private final AirGoal air;
    private int current;
    private int landingUpdates;

    public SourceMapFlight(Vec3 velocity, int updates, Arrival arrival) {
        if (!Double.isFinite(velocity.x) || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)
                || velocity.lengthSqr() <= 0 || updates < 1 || updates > 300)
            throw new IllegalArgumentException("invalid forced movement");
        this.velocity = velocity;
        this.updates = updates;
        this.arrival = arrival;
        air = arrival == null ? null : new AirGoal(velocity, arrival.support(), arrival.profile());
    }

    public boolean forcing() { return current <= updates; }

    public Arrival arrival() { return arrival; }

    public boolean landingExpired() { return arrival != null && landingUpdates > arrival.updates(); }

    public Vec3 nextStep(Vec3 position) {
        if (forcing()) return velocity.scale(current++ == updates ? .81 : .9);
        if (air == null) throw new IllegalStateException("force step already completed");
        landingUpdates++;
        return air.next(position);
    }
}
