package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;

import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Literal {@code CUnit::GetCombatOrigin} ({@code original client 0x006703D0}). */
public final class SourceCombatOriginRuntime {
    public static final float SOURCE_BASE_SCALE_RAW = 1.0f;
    public static final float SOURCE_HALF_MAX_Y = 0.5f;
    private static final String MODEL_ROOT = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/");
    private static final Map<String, Float> MODEL_MAX_Y = new ConcurrentHashMap<>();

    private SourceCombatOriginRuntime() {}

    /**
     * BEC750 returns resource-common+68; returned+10 is common+78 MAX Y.
     * BEBBA0 transforms/merges serialized node AABBs, not geometry height.
     */
    public static float sourceModelMaximumYRaw(String modelId) {
        String normalized = normalizeModelId(modelId);
        return MODEL_MAX_Y.computeIfAbsent(normalized,
                SourceCombatOriginRuntime::loadSourceModelMaximumYRaw);
    }

    /** {@code CUnit+0xC88 = Unit+0x25B * CUnit+0xC8C(1) * CUnit+0x2EEC}. */
    public static float effectiveSourceUnitScaleRaw(
            float unitScaleRaw25B, float speedMultiplierRaw2EEC) {
        if (!(unitScaleRaw25B > 0.0f) || !Float.isFinite(unitScaleRaw25B)
                || !(speedMultiplierRaw2EEC > 0.0f)
                || !Float.isFinite(speedMultiplierRaw2EEC)) {
            throw new IllegalArgumentException("invalid source combat-origin scale");
        }
        return unitScaleRaw25B * SOURCE_BASE_SCALE_RAW * speedMultiplierRaw2EEC;
    }

    public static float minecraftYOffset(
            String modelId,
            float unitScaleRaw25B,
            float speedMultiplierRaw2EEC,
            float sourceUnitsPerMinecraftBlock) {
        if (!(sourceUnitsPerMinecraftBlock > 0.0f)
                || !Float.isFinite(sourceUnitsPerMinecraftBlock)) {
            throw new IllegalArgumentException("invalid source spatial adapter");
        }
        return sourceModelMaximumYRaw(modelId) * SOURCE_HALF_MAX_Y
                * effectiveSourceUnitScaleRaw(
                unitScaleRaw25B, speedMultiplierRaw2EEC)
                / sourceUnitsPerMinecraftBlock;
    }

    private static float loadSourceModelMaximumYRaw(String modelId) {
        String resource = MODEL_ROOT + modelId + ".mod";
        try {
            var packed = dev.capsulearena.content.ModelInputs.fromPacks("models/" + modelId + ".mod", modelId + ".mod");
            ZoaModFile model;
            if (packed != null) model = packed.geometry();
            else try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(resource)) {
                if (stream == null) {
                    throw new IllegalStateException("missing source combat-origin model " + resource);
                }
                model = ZoaModParser.parse(stream.readAllBytes(), modelId + ".mod");
            }
            float maximumY=model.getSourceCommonBounds().maxY();
            if (!Float.isFinite(maximumY)) {
                throw new IllegalStateException(
                        "source model has nonfinite serialized common maxY " + resource);
            }
            return maximumY;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "failed to derive source combat-origin common maxY " + resource, exception);
        }
    }

    private static String normalizeModelId(String modelId) {
        if (modelId == null) throw new IllegalArgumentException("modelId is required");
        String normalized = modelId.trim().toLowerCase(Locale.ROOT)
                .replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        if (slash >= 0) normalized = normalized.substring(slash + 1);
        if (normalized.endsWith(".mod")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        if (normalized.isBlank() || normalized.contains("..")) {
            throw new IllegalArgumentException("invalid modelId " + modelId);
        }
        return normalized;
    }
}
