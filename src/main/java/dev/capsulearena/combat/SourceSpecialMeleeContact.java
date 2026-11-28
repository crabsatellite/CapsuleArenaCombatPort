package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;

/** 006C6B20 ATTACK_POINT: special acquisition is not weapon+range contact.
 * Literal Unit+25B sphere, distinct from ordinary weapon collision dimensions. */
public final class SourceSpecialMeleeContact {
    private SourceSpecialMeleeContact() { }
    public record Dimensions(double forwardBlocks, double heightBlocks, float radiusBlocks) { }
    public static Dimensions dimensions(float unitScale) {
        if (!Float.isFinite(unitScale) || unitScale <= 0)
            throw new IllegalArgumentException("invalid special contact unit scale");
        return new Dimensions(unitScale * 10.0 / 40,unitScale * 10.0 / 40,unitScale * 50.0f / 6.0f / 40.0f);
    }
    public static SourceMeleeCollision.Sphere sphere(Vec3 base, Vec3 forward, float unitScale) {
        var d = dimensions(unitScale);
        return new SourceMeleeCollision.Sphere(base.add(forward.normalize().scale(d.forwardBlocks()))
                .add(0,d.heightBlocks(),0),d.radiusBlocks());
    }
}
