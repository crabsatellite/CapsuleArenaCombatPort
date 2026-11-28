package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;

/**
 * Current-client CFang scene-contact continuation from
 * {@code original client:0x0048773E..0x00487B9E}.
 *
 * <p>After the source scene collision solver has selected a contact point and
 * plane normal, the remaining movement is projected onto that plane.  It is
 * not reflected.  The actor is placed at the contact point plus the projected
 * remainder, and its next facing direction is the normalized chord from the
 * update start to that final position.</p>
 */
public final class SourceFangSurfaceContactRuntime {
    private static final double EPSILON = 1.0E-12;

    private SourceFangSurfaceContactRuntime() {}

    /**
     * Consume the source post-contact plane projection after a world adapter
     * has supplied a contact point and outward unit normal.
     */
    public static Response projectRemainingMotion(
            Vec3 updateStart, Vec3 intendedMovement,
            Vec3 contactPoint, Vec3 outwardNormal) {
        if (updateStart == null || intendedMovement == null
                || contactPoint == null || outwardNormal == null) {
            throw new IllegalArgumentException("source Fang contact vectors must be non-null");
        }
        double movementLength = intendedMovement.length();
        double normalLengthSqr = outwardNormal.lengthSqr();
        if (!(movementLength > EPSILON) || !(normalLengthSqr > EPSILON)) {
            return new Response(contactPoint, Vec3.ZERO, Vec3.ZERO,
                    0.0, 0.0);
        }

        Vec3 direction = intendedMovement.scale(1.0 / movementLength);
        Vec3 normal = outwardNormal.scale(1.0 / Math.sqrt(normalLengthSqr));
        double travelled = Math.clamp(
                updateStart.distanceTo(contactPoint), 0.0, movementLength);
        double remaining = movementLength - travelled;

        // 0x004878AA..0x00487995: remaining *
        // (direction - dot(direction, normal) * normal).
        Vec3 planeDirection = direction.subtract(normal.scale(direction.dot(normal)));
        Vec3 projectedRemainder = planeDirection.scale(remaining);
        Vec3 resolvedPosition = contactPoint.add(projectedRemainder);

        // 0x004879D3..0x00487A4F: normalize(finalPosition - updateStart).
        Vec3 chord = resolvedPosition.subtract(updateStart);
        Vec3 nextDirection = chord.lengthSqr() > EPSILON
                ? chord.normalize() : direction;
        return new Response(resolvedPosition, projectedRemainder, nextDirection,
                travelled, remaining);
    }

    public record Response(
            Vec3 resolvedPosition,
            Vec3 projectedRemainder,
            Vec3 nextDirection,
            double travelledDistance,
            double remainingDistance) {}
}
