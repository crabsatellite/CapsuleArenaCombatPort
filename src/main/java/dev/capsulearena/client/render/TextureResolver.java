package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves original material texture paths to Minecraft {@link ResourceLocation}s.
 * <p>
 * original texture paths stored in material data ({@code ZoaMaterial.texturePath()})
 * are Windows backslash-separated paths with a {@code .txr} extension, for example:
 * <pre>
 *   "mdrs\NNNN.txr"   → unit model texture
 *   "fxrs\NNNN.txr"   → effect texture
 *   "Txrs\NNNN.txr"   → general texture (mixed case directories observed)
 *   ""                → no texture (use unit primary texture instead)
 * </pre>
 * The base name maps 1:1 to a PNG loaded by
 * {@link dev.capsulearena.client.ArenaTextureManager} into the
 * {@code <namespace>:textures/<root>/<id>.png} namespace. Native loaders take the
 * literal name whatever it is (CEffect::LoadCommon, zoa_graphics 0x10035DC0,
 * hands the 32-byte emitter name to CParticleEmitterCommon::SetTexture; LoadKudiz
 * hands a material override's path to SetTexture), so a named leaf such as
 * {@code "glow7a.txr"} resolves too; it folds to lower case like ANRS names.
 * <p>
 * The directory prefix ({@code mdrs}, {@code fxrs}, {@code Txrs}, etc.) is
 * discarded: all converted textures live in the flat {@code textures/<root>/}
 * directory regardless of original subdirectory.
 */
public final class TextureResolver {

    /** Namespace used for all resolved original texture locations. */
    public static final String NAMESPACE = ContentIdentity.namespace();

    /** Path prefix under the namespace for original textures. */
    public static final String TEXTURE_PATH_PREFIX = ("textures/"+ContentIdentity.root()+"/");

    /** File extension appended to the numeric ID when building the ResourceLocation. */
    public static final String TEXTURE_EXTENSION = ".png";

    private static final ConcurrentHashMap<String, Optional<String>> ID_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Optional<ResourceLocation>> RESOLVE_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, ConcurrentHashMap<String, Optional<ResourceLocation>>> EFFECT_CACHE = new ConcurrentHashMap<>();

    private TextureResolver() {}

    public static void clearCaches() {
        ID_CACHE.clear();
        RESOLVE_CACHE.clear();
        EFFECT_CACHE.clear();
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Parses an original material texture path and resolves it to a Minecraft
     * {@link ResourceLocation}.
     * <p>
     * Resolution rules:
     * <ol>
     *   <li>Null or empty path → {@code null} (caller should use the unit's
     *       primary texture).</li>
     *   <li>Path with no numeric basename → {@code null}.</li>
     *   <li>Numeric basename → {@code <namespace>:textures/<root>/<id>.png}.</li>
     * </ol>
     *
     * @param sourceTexturePath raw texture path from the material binary data,
     *                        e.g. {@code "mdrs\\NNNN.txr"} or {@code "Txrs\NNNN.txr"}.
     *                        May be null.
     * @return resolved ResourceLocation, or {@code null} if the path is absent
     *         or non-numeric
     */
    @Nullable
    public static ResourceLocation resolve(@Nullable String sourceTexturePath) {
        if (sourceTexturePath == null || sourceTexturePath.isEmpty()) return null;
        Optional<ResourceLocation> cached = RESOLVE_CACHE.get(sourceTexturePath);
        if (cached != null) return cached.orElse(null);
        String id = extractTextureId(sourceTexturePath);
        ResourceLocation res = id == null ? null
                : ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURE_PATH_PREFIX + id + TEXTURE_EXTENSION);
        RESOLVE_CACHE.putIfAbsent(sourceTexturePath, Optional.ofNullable(res));
        return res;
    }

    /** Native emitter fields are literal. The definition's packaged identity
     * owns their version, independently of the current entity/form. */
    @Nullable
    public static ResourceLocation resolveEffect(String effectResourcePath, @Nullable String nativeTexturePath) {
        if (nativeTexturePath == null || nativeTexturePath.isEmpty()) return null;
        String nsKey = effectResourcePath == null ? "" : effectResourcePath;
        ConcurrentHashMap<String, Optional<ResourceLocation>> byTex =
                EFFECT_CACHE.computeIfAbsent(nsKey, ignored -> new ConcurrentHashMap<>());
        Optional<ResourceLocation> cached = byTex.get(nativeTexturePath);
        if (cached != null) return cached.orElse(null);
        String id = extractTextureId(nativeTexturePath);
        ResourceLocation res = id == null ? null
                : ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURE_PATH_PREFIX
                        + dev.capsulearena.data.SourceAssetNamespace.effectTextureKey(effectResourcePath, id) + TEXTURE_EXTENSION);
        byTex.putIfAbsent(nativeTexturePath, Optional.ofNullable(res));
        return res;
    }

    private static boolean isPlainTextureStem(String stem) {
        int len = stem.length();
        if (len == 0) return false;
        for (int i = 0; i < len; i++) {
            char c = stem.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    public static String extractTextureId(@Nullable String sourceTexturePath) {
        if (sourceTexturePath == null || sourceTexturePath.isEmpty()) return null;
        Optional<String> cached = ID_CACHE.get(sourceTexturePath);
        if (cached != null) return cached.orElse(null);

        // Normalise directory separators (original uses backslash on Windows)
        String normalised = sourceTexturePath.indexOf('\\') >= 0
                ? sourceTexturePath.replace('\\', '/') : sourceTexturePath;

        // Strip directory prefix — take only the last path component
        int slash = normalised.lastIndexOf('/');
        String basename = (slash >= 0) ? normalised.substring(slash + 1) : normalised;

        // Strip extension
        int dot = basename.lastIndexOf('.');
        String stem = (dot >= 0) ? basename.substring(0, dot) : basename;

        // Numeric ids ("0445") and named leaves ("glow7a"); anything else is not a resource name.
        String id = isPlainTextureStem(stem) ? stem.toLowerCase(java.util.Locale.ROOT) : null;
        ID_CACHE.putIfAbsent(sourceTexturePath, Optional.ofNullable(id));
        return id;
    }

    /**
     * Returns whether the given original texture path points to an effect texture
     * (stored in the {@code fxrs} directory).
     * <p>
     * Effect textures (particles, beams, explosions) may warrant different
     * filtering or mip-map settings than unit body textures.
     *
     * @param sourceTexturePath raw texture path
     * @return true if the path is in {@code fxrs\} (case-insensitive)
     */
    public static boolean isEffectTexture(@Nullable String sourceTexturePath) {
        if (sourceTexturePath == null || sourceTexturePath.isEmpty()) return false;
        String lower = sourceTexturePath.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("fxrs\\") || lower.startsWith("fxrs/");
    }

    /**
     * Returns whether the given original texture path points to a model texture
     * (stored in the {@code mdrs} directory).
     *
     * @param sourceTexturePath raw texture path
     * @return true if the path is in {@code mdrs\} (case-insensitive)
     */
    public static boolean isModelTexture(@Nullable String sourceTexturePath) {
        if (sourceTexturePath == null || sourceTexturePath.isEmpty()) return false;
        String lower = sourceTexturePath.toLowerCase(java.util.Locale.ROOT);
        return lower.startsWith("mdrs\\") || lower.startsWith("mdrs/");
    }
}
