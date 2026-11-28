package dev.capsulearena.hud;

/** The camera overlay's scale envelope, evaluated once per content update. */
public final class ScopeOverlayClock {
    public record Profile(float initial, float engageTarget, float settled,
                          float engageRate, float releaseRate, float releaseThreshold) {
        public Profile {
            if (!(Float.isFinite(initial) && engageTarget > 0 && engageTarget < settled
                    && settled < releaseThreshold && releaseThreshold < initial
                    && engageRate > 0 && engageRate <= 1 && releaseRate > 0 && releaseRate <= 1)) {
                throw new IllegalArgumentException("invalid scope overlay scale envelope");
            }
        }
    }

    private enum Phase { IDLE, ENGAGING, SCOPED, RELEASING }
    private final Profile profile;
    private Phase phase = Phase.IDLE;
    private float scale;

    public ScopeOverlayClock(Profile profile) {
        this.profile = profile;
        scale = profile.initial();
    }

    public float scale() {
        return scale;
    }

    public float advance(boolean scoped) {
        switch (phase) {
            case IDLE -> {
                if (scoped) phase = Phase.ENGAGING;
            }
            case ENGAGING -> {
                scale = Math.max(profile.settled(),
                        scale + (profile.engageTarget() - scale) * profile.engageRate());
                if (scale == profile.settled()) phase = Phase.SCOPED;
            }
            case SCOPED -> {
                if (!scoped) phase = Phase.RELEASING;
            }
            case RELEASING -> {
                scale += (profile.initial() - scale) * profile.releaseRate();
                if (scale >= profile.releaseThreshold()) {
                    scale = profile.initial();
                    phase = Phase.IDLE;
                }
            }
        }
        return scale;
    }
}
