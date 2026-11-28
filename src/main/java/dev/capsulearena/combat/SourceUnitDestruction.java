package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Current CUnit message 2, 006869D7..00686D2F. No fabricated death ANI.
 * CUnit+C88 = Unit+25B * model scale modifier * speed multiplier.
 * The detached ZFX outlives removal of the destroyed scene object. */
public final class SourceUnitDestruction {
    /** The detached explosion (engine resource effects {@code unitDestruction} and {@code mapDefeat}). */
    public static String effect(boolean mapDefeat) {
        return effect(dev.capsulearena.content.SourceEngineResources.get(), mapDefeat);
    }

    public static String effect(dev.capsulearena.content.SourceEngineResources.Table resources, boolean mapDefeat) {
        return resources.effect(mapDefeat ? "mapDefeat" : "unitDestruction");
    }
    private SourceUnitDestruction() { }

    public static Presentation resolve(Vec3 base, float unitScale, float speedMultiplier) {
        if (!(Float.isFinite(unitScale) && unitScale > 0
                && Float.isFinite(speedMultiplier) && speedMultiplier > 0))
            throw new IllegalArgumentException("invalid source destruction scale");
        float effectiveScale = unitScale * speedMultiplier;
        return new Presentation(base.add(new Vec3(0, effectiveScale * 8.33329963684082 / 40.0, 0)),
                effectiveScale * .25f);
    }

    public record Presentation(Vec3 position, float effectScale) { }
}
