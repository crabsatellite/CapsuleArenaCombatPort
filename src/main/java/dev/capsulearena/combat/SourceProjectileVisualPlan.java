package dev.capsulearena.combat;

/** Source-first texture selection shared by GameTest and projectile rendering. */
public record SourceProjectileVisualPlan(
        String ribbonTexturePath,
        String decalTexturePath,
        TextureSource textureSource,
        float sourceDecalScaleRaw,
        int sourceDecalLifetimeMsRaw,
        int sourceFlag42Raw,
        int sourceFlag43Raw) {

    /** CTerrainDecal::OnSetOrientation uses a source square from -32 to +32. */
    public static final float SOURCE_TERRAIN_DECAL_HALF_SIZE_RAW = 32.0f;
    /** Each generated terrain vertex is lifted one source unit above the height field. */
    public static final float SOURCE_TERRAIN_SURFACE_LIFT_RAW = 1.0f;
    /** 651C40 requires the 485A90 getter to be strictly greater than eight. */
    public static final int MISSILE_DECAL_MINIMUM_EFFECT_LEVEL_EXCLUSIVE = 8;

    /** 641CF0 inline terrain producer, not the ordinary 40B5F0 consumer. */
    public static final int FUNNEL_DECAL_MINIMUM_EFFECT_LEVEL_EXCLUSIVE = 4;
    public static final double FUNNEL_DECAL_NEAR_CAMERA_DISTANCE_RAW = 1750.0;

    /** Native query(3), +2B4, +54B, camera distance/local creator and 4090D0 gates.
     * The caller must declare its terrain-class/map-cell adapters; a hit flag
     * alone does not establish either native scene predicate. Endpoint ZFX is
     * deliberately not an input: the inline type6 producer is independent. */
    public boolean admitsFunnelTerrainDecal(boolean terrainClass, int effectLevel,
                                           double cameraDistanceRaw, boolean originalCreatorLocal,
                                           boolean mapCellAvailable) {
        return terrainClass && effectLevel > FUNNEL_DECAL_MINIMUM_EFFECT_LEVEL_EXCLUSIVE
                && !decalTexturePath.isBlank() && mapCellAvailable
                && Double.isFinite(cameraDistanceRaw) && cameraDistanceRaw >= 0
                && (cameraDistanceRaw <= FUNNEL_DECAL_NEAR_CAMERA_DISTANCE_RAW
                    || originalCreatorLocal);
    }

    /**
     * One necessary admission facet, not permission to manufacture a decal.
     * 40B5F0's ray producer has no such inner gate. The missile OBJ_MSG2/9F4,
     * owner/distance and terrain lookup predicates must still admit creation.
     */
    public static boolean passesSourceEffectLevelGate(boolean movingConstructor,
                                                      int effectLevel) {
        return !movingConstructor
                || effectLevel > MISSILE_DECAL_MINIMUM_EFFECT_LEVEL_EXCLUSIVE;
    }

    public static SourceProjectileVisualPlan compile(
            String trailTexturePath, String projectileTexturePath) {
        return compile(trailTexturePath, projectileTexturePath, 0.0f, 0, 0, 0);
    }

    public static SourceProjectileVisualPlan compile(
            String trailTexturePath, String projectileTexturePath,
            float sourceDecalScaleRaw, int sourceDecalLifetimeMsRaw,
            int sourceFlag42Raw, int sourceFlag43Raw) {
        String trail = clean(trailTexturePath);
        String projectile = clean(projectileTexturePath);
        if (!trail.isBlank()) {
            return new SourceProjectileVisualPlan(
                    trail, projectile, TextureSource.PROJECTILE_TRAIL_TEXTURE,
                    sourceDecalScaleRaw, Math.max(0, sourceDecalLifetimeMsRaw),
                    sourceFlag42Raw, sourceFlag43Raw);
        }
        if (!projectile.isBlank()) {
            return new SourceProjectileVisualPlan(
                    "", projectile, TextureSource.PROJECTILE_TEXTURE,
                    sourceDecalScaleRaw, Math.max(0, sourceDecalLifetimeMsRaw),
                    sourceFlag42Raw, sourceFlag43Raw);
        }
        return new SourceProjectileVisualPlan(
                "", "", TextureSource.UNRESOLVED_ADAPTER,
                sourceDecalScaleRaw, Math.max(0, sourceDecalLifetimeMsRaw),
                sourceFlag42Raw, sourceFlag43Raw);
    }

    public float minecraftRibbonHalfWidth(float declaredTrailSizeRaw,
                                          float collisionWidthFallback) {
        if (textureSource == TextureSource.PROJECTILE_TRAIL_TEXTURE
                && declaredTrailSizeRaw > 0.0f) {
            return Math.clamp(declaredTrailSizeRaw * 0.001f, 0.03f, 0.35f);
        }
        if (sourceDecalScaleRaw > 0.0f && Float.isFinite(sourceDecalScaleRaw)) {
            return minecraftDecalHalfExtent(collisionWidthFallback);
        }
        return collisionWidthFallback;
    }

    public float minecraftDecalHalfExtent(float collisionWidthFallback) {
        if (sourceDecalScaleRaw > 0.0f && Float.isFinite(sourceDecalScaleRaw)) {
            return sourceDecalScaleRaw * SOURCE_TERRAIN_DECAL_HALF_SIZE_RAW
                    * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
        }
        return collisionWidthFallback;
    }

    public float minecraftTerrainSurfaceLift() {
        return SOURCE_TERRAIN_SURFACE_LIFT_RAW
                * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    public int minecraftDecalLifetimeTicks() {
        if (sourceDecalLifetimeMsRaw <= 0) return 0;
        return Math.max(1, (sourceDecalLifetimeMsRaw + 49) / 50);
    }

    /** CDecalObject +0x42: unsigned alpha added once per 60 Hz source update. */
    public int sourceFadeInUpdates() {
        return sourceFlag42Raw > 0
                ? divideCeil(255, sourceFlag42Raw) : 0;
    }

    /** CDecalObject +0x43: unsigned alpha removed once per 60 Hz fade update. */
    public int sourceFadeOutUpdates() {
        return sourceFlag43Raw > 0
                ? divideCeil(255, sourceFlag43Raw) : 0;
    }

    /**
     * Source update at which state 2 changes to state 3.
     *
     * <p>The expiry comparison is strict ({@code expiry < timeGetTime()}).
     * State 1 also spends one update changing to state 2 after reaching alpha
     * 255, so an already-expired short decal cannot begin fading until the
     * following state-2 update.</p>
     */
    public int sourceFadeOutTransitionUpdate() {
        if (sourceDecalLifetimeMsRaw <= 0 || sourceFlag42Raw <= 0) return 0;
        long expiryCrossingUpdate = (long) sourceDecalLifetimeMsRaw
                * ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_SECOND / 1000L + 1L;
        long fadeInStateTransitionUpdate = (long) sourceFadeInUpdates() + 2L;
        return (int) Math.min(Integer.MAX_VALUE,
                Math.max(expiryCrossingUpdate, fadeInStateTransitionUpdate));
    }

    /** Full source-visible lifetime, including the post-expiry fade-out tail. */
    public int minecraftDecalRetentionTicks() {
        if (decalTexturePath.isBlank() || sourceFlag42Raw <= 0
                || sourceFlag43Raw <= 0 || sourceDecalLifetimeMsRaw <= 0) {
            return 0;
        }
        long sourceUpdates = (long) sourceFadeOutTransitionUpdate()
                + sourceFadeOutUpdates();
        return (int) Math.min(Integer.MAX_VALUE,
                divideCeil(sourceUpdates,
                        ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK));
    }

    /** Exact CDecalObject state-1/2/3 alpha at a Minecraft render age. */
    public float sourceAlphaAtMinecraftAgeTicks(float minecraftAgeTicks) {
        if (!Float.isFinite(minecraftAgeTicks) || minecraftAgeTicks < 0.0f
                || sourceFlag42Raw <= 0 || sourceFlag43Raw <= 0
                || sourceDecalLifetimeMsRaw <= 0) {
            return 0.0f;
        }
        long sourceUpdate = (long) Math.floor(minecraftAgeTicks
                * ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK);
        int fadeInUpdates = sourceFadeInUpdates();
        if (sourceUpdate <= fadeInUpdates) {
            return Math.min(255L, sourceUpdate * sourceFlag42Raw) / 255.0f;
        }
        int fadeTransitionUpdate = sourceFadeOutTransitionUpdate();
        if (sourceUpdate <= fadeTransitionUpdate) return 1.0f;
        long fadeUpdates = sourceUpdate - fadeTransitionUpdate;
        return Math.max(0L, 255L - fadeUpdates * sourceFlag43Raw) / 255.0f;
    }

    private static String clean(String value) {
        return value != null ? value.trim() : "";
    }

    private static int divideCeil(int value, int divisor) {
        return (value + divisor - 1) / divisor;
    }

    private static long divideCeil(long value, long divisor) {
        return (value + divisor - 1L) / divisor;
    }

    public enum TextureSource {
        PROJECTILE_TRAIL_TEXTURE,
        PROJECTILE_TEXTURE,
        UNRESOLVED_ADAPTER
    }
}
