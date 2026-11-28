package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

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

    private TextureResolver() {}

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
        String id = extractTextureId(sourceTexturePath);
        if (id == null) return null;
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURE_PATH_PREFIX + id + TEXTURE_EXTENSION);
    }

    /** Native emitter fields are literal. The definition's packaged identity
     * owns their version, independently of the current entity/form. */
    @Nullable
    public static ResourceLocation resolveEffect(String effectResourcePath, @Nullable String nativeTexturePath) {
        String id = extractTextureId(nativeTexturePath);
        if (id == null) return null;
        String key = dev.capsulearena.data.SourceAssetNamespace.effectTextureKey(effectResourcePath, id);
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURE_PATH_PREFIX + key + TEXTURE_EXTENSION);
    }

    /**
     * Extracts the texture name from an original texture path.
     * <p>
     * Examples:
     * <pre>
     *   "mdrs\\NNNN.txr"  → "NNNN"
     *   "fxrs\\NNNN.txr"  → "NNNN"
     *   "Txrs\\NNNN.txr"  → "NNNN"
     *   "NNNN.txr"        → "NNNN"   (no directory prefix)
     *   "Txrs\\skinO2.txr" → "skino2" (named leaf, resource case)
     *   ""                → null
     *   null              → null
     *   "name #5.bmp.txr" → null     (not a plain resource name)
     * </pre>
     *
     * @param sourceTexturePath raw texture path from the material
     * @return numeric id or lower-cased name, or {@code null}
     */
    @Nullable
    public static String extractTextureId(@Nullable String sourceTexturePath) {
        if (sourceTexturePath == null || sourceTexturePath.isEmpty()) return null;

        // Normalise directory separators (original uses backslash on Windows)
        String normalised = sourceTexturePath.replace('\\', '/');

        // Strip directory prefix — take only the last path component
        int slash = normalised.lastIndexOf('/');
        String basename = (slash >= 0) ? normalised.substring(slash + 1) : normalised;

        // Strip extension
        int dot = basename.lastIndexOf('.');
        String stem = (dot >= 0) ? basename.substring(0, dot) : basename;

        // Numeric ids ("0445") and named leaves ("glow7a"); anything else is not a resource name.
        if (stem.isEmpty() || !stem.matches("[A-Za-z0-9_-]+")) return null;

        return stem.toLowerCase(java.util.Locale.ROOT);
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
