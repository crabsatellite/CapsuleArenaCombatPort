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
        var heading = ArenaMiniMapTerrainPlan.heading(contact.ownerYawDegrees());
        double right = heading.right(contact.relativeX(), contact.relativeZ());
        double forward = heading.forward(contact.relativeX(), contact.relativeZ());
        float pixelRight = (float) right * PIXELS_PER_BLOCK;
        float pixelForward = (float) forward * PIXELS_PER_BLOCK;
        return projectOffset(contact, CENTER_X, CENTER_Y, pixelRight, -pixelForward, RADIUS_PIXELS, false);
    }

    public static ProjectedContact projectOnTerrain(ArenaBattleHudState.RadarContact contact,
            double ownerX, double ownerZ, ArenaMiniMapTerrainPlan.Projection terrain) {
        float center = ArenaMiniMapTerrainPlan.TEXTURE_SIZE * 0.5f;
        var pixel = terrain.markerPixel(ownerX + contact.relativeX(), ownerZ + contact.relativeZ());
        // Keep off-map arrow sprites inside the terrain frame.
        return projectOffset(contact, ArenaMiniMapTerrainPlan.DESTINATION_X + center,
                ArenaMiniMapTerrainPlan.DESTINATION_Y + center, pixel.x() - center, pixel.y() - center, center - 10, true);
    }

    private static ProjectedContact projectOffset(ArenaBattleHudState.RadarContact contact,
            float centerX, float centerY, float pixelX, float pixelY, float radius, boolean square) {
        float radialPixels = (float) Math.sqrt(pixelX * pixelX + pixelY * pixelY);
        float distanceToLimit = square ? Math.max(Math.abs(pixelX), Math.abs(pixelY)) : radialPixels;
        boolean inside = distanceToLimit < radius;
        float projectedX;
        float projectedY;
        float rotationDegrees;
        ContactType projectedType;
        if (inside) {
            projectedX = centerX + pixelX;
            projectedY = centerY + pixelY;
            rotationDegrees = wrapDegrees(contact.targetYawDegrees()
                    - contact.ownerYawDegrees());
            projectedType = contact.type();
        } else {
            float boundaryScale = radius / distanceToLimit;
            float boundaryX = pixelX * boundaryScale;
            float boundaryY = pixelY * boundaryScale;
            projectedX = centerX + boundaryX;
            projectedY = centerY + boundaryY;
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
