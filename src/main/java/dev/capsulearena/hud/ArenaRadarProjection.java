package dev.capsulearena.hud;

import dev.capsulearena.combat.ArenaCombatSpatialAdapter;

/** Source CRadar world-to-9294 projection with an explicit Minecraft adapter. */
public final class ArenaRadarProjection {
    public static final float CENTER_X = 917.0f;
    public static final float CENTER_Y = 130.0f;
    public static final float RADIUS_PIXELS = 74.0f;
    public static final float SOURCE_UNITS_PER_PIXEL = 60.0f;
    public static final float PIXELS_PER_BLOCK =
            ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK
                    / SOURCE_UNITS_PER_PIXEL;
    public static final float RANGE_BLOCKS = RADIUS_PIXELS / PIXELS_PER_BLOCK;

    private ArenaRadarProjection() {}

    public static ProjectedContact project(ArenaBattleHudState.RadarContact contact) {
        double yaw = Math.toRadians(contact.ownerYawDegrees());
        double right = contact.relativeX() * Math.cos(yaw)
                + contact.relativeZ() * Math.sin(yaw);
        double forward = -contact.relativeX() * Math.sin(yaw)
                + contact.relativeZ() * Math.cos(yaw);
        float pixelRight = (float) right * PIXELS_PER_BLOCK;
        float pixelForward = (float) forward * PIXELS_PER_BLOCK;
        float radialPixels = (float) Math.sqrt(pixelRight * pixelRight
                + pixelForward * pixelForward);
        boolean inside = radialPixels < RADIUS_PIXELS;
        float projectedX;
        float projectedY;
        float rotationDegrees;
        ContactType projectedType;
        if (inside) {
            projectedX = CENTER_X + pixelRight;
            projectedY = CENTER_Y - pixelForward;
            rotationDegrees = wrapDegrees(contact.targetYawDegrees()
                    - contact.ownerYawDegrees());
            projectedType = contact.type();
        } else {
            float boundaryScale = RADIUS_PIXELS / radialPixels;
            float boundaryX = pixelRight * boundaryScale;
            float boundaryY = -pixelForward * boundaryScale;
            projectedX = CENTER_X + boundaryX;
            projectedY = CENTER_Y + boundaryY;
            rotationDegrees = wrapDegrees((float) Math.toDegrees(
                    Math.atan2(boundaryX, -boundaryY)));
            projectedType = contact.type().isAlly()
                    ? ContactType.OUTSIDE_ALLY : ContactType.OUTSIDE_ENEMY;
        }
        return new ProjectedContact(
                projectedX, projectedY, rotationDegrees,
                radialPixels, inside, projectedType);
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) wrapped -= 360.0f;
        if (wrapped < -180.0f) wrapped += 360.0f;
        return wrapped;
    }

    public enum ContactType {
        ALLY(1),
        ENEMY(2),
        OUTSIDE_ALLY(6),
        OUTSIDE_ENEMY(7),
        ENEMY_ALTERNATE(12),
        LOCKED_DEFAULT(16),
        LOCKED_ALTERNATE(17);

        private final int sourceType;

        ContactType(int sourceType) {
            this.sourceType = sourceType;
        }

        public int sourceType() {
            return sourceType;
        }

        public boolean isAlly() {
            return this == ALLY || this == OUTSIDE_ALLY;
        }
    }

    public record ProjectedContact(
            float centerX,
            float centerY,
            float rotationDegrees,
            float radialPixels,
            boolean inside,
            ContactType type
    ) {}
}
