package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import java.util.Locale;

/**
 * Minecraft resource identity adapter, not a recovered native game rule.
 * Original MOD/OBS resource strings stay literal; a version-scoped model owns
 * the resource keys used for its dependent ANI and material textures.
 *
 * <p>The content declares the version bank in {@code historical-assets.json}: its key prefix
 * ({@code adapterPrefix}) and the body and effect meshes recovered for it ({@code bodyModels},
 * {@code fxModels}). Content without that table has no historical bank.</p>
 */
public final class SourceAssetNamespace {
    /** The content's version bank: its key prefix and admitted model ids (none without the table). */
    public record HistoricalBank(String prefix, java.util.Set<String> models) {
        static final HistoricalBank NONE = new HistoricalBank(null, java.util.Set.of());
    }

    private static volatile HistoricalBank bank;

    private SourceAssetNamespace() { }

    public static HistoricalBank bank() {
        HistoricalBank current = bank;
        if (current != null) return current;
        synchronized (SourceAssetNamespace.class) {
            if (bank == null) bank = load();
            return bank;
        }
    }

    /** Uses a bank supplied directly instead of the content's, as tests and tools do. */
    public static synchronized void install(HistoricalBank supplied) {
        bank = supplied;
    }

    private static HistoricalBank load() {
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/historical-assets.json";
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) return HistoricalBank.NONE;
            var root = com.google.gson.JsonParser.parseString(
                    new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            String prefix = root.get("adapterPrefix").getAsString();
            if (!prefix.matches("[a-z0-9]+_")) throw new IllegalStateException("historical key prefix " + prefix);
            var models = new java.util.LinkedHashSet<String>();
            for (String field : new String[]{"bodyModels", "fxModels"})
                for (var model : root.getAsJsonArray(field)) {
                    String id = model.getAsString();
                    if (!id.matches("[0-9]+")) throw new IllegalStateException("historical model id " + id);
                    models.add(id);
                }
            return new HistoricalBank(prefix, java.util.Set.copyOf(models));
        } catch (java.io.IOException error) {
            throw new IllegalStateException("cannot read the historical asset table", error);
        }
    }

    /** The bank's key prefix, or null without a historical bank. */
    private static String prefix() { return bank().prefix(); }

    /** The content's recovered bodies and effect meshes. This does not select units or certify
     * supplied bytes; a current model with the same number is not an alias. */
    public static boolean historicalModel(String modelKey) {
        String prefix = prefix();
        if (prefix == null || modelKey == null || !modelKey.startsWith(prefix)) return false;
        String literal = modelKey.substring(prefix.length());
        if (!bank().models().contains(literal))
            throw new IllegalArgumentException("unadmitted historical model key: " + modelKey);
        return true;
    }

    public static String modelKeyFromFilename(String filename) {
        if (filename == null) return "";
        String normalized = filename.replace('\\', '/');
        String leaf = normalized.substring(normalized.lastIndexOf('/') + 1);
        String key = leaf.toLowerCase(Locale.ROOT).endsWith(".mod")
                ? leaf.substring(0, leaf.length() - 4) : leaf;
        historicalModel(key); // reject a malformed reserved namespace
        return key;
    }

    /** A source Common entry must keep the admitted ANRS root. */
    public static String animationKey(String modelKey, String nativeFilename) {
        String normalized = nativeFilename.replace('\\', '/');
        if (!normalized.matches("(?i)anrs/[A-Za-z0-9_-]+\\.ani"))
            throw new IllegalArgumentException("unadmitted source ANI root: " + nativeFilename);
        String key = normalized.substring(5, normalized.length() - 4).toLowerCase(Locale.ROOT);
        return historicalModel(modelKey) ? prefix() + key : key;
    }

    public static String animationPath(String modelKey, String nativeFilename) {
        return "animations/" + animationKey(modelKey, nativeFilename) + ".ani";
    }

    /** A material's TXRS leaf name: a numeric id or a named texture ("skin7"). Named
     * leaves fold to lower case like ANRS names; numeric ids are unchanged. */
    public static String textureKey(String modelKey, String literalTextureId) {
        if (literalTextureId == null) return null;
        if (!literalTextureId.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("literal material texture name required");
        String key = literalTextureId.toLowerCase(Locale.ROOT);
        return historicalModel(modelKey) ? prefix() + key : key;
    }

    /** OBS strings remain native; only the packaged resource identity is scoped.
     * This is not a rule for GDT-owned weapons or scene-owned resources. */
    public static String effectPath(String modelKey, String nativeFilename) {
        if (nativeFilename == null || !nativeFilename.replace('\\', '/').matches("(?i)fxrs/[0-9]+\\.zfx"))
            throw new IllegalArgumentException("literal FXRS effect path required: " + nativeFilename);
        String leaf = nativeFilename.replace('\\', '/').substring(5).toLowerCase(Locale.ROOT);
        return (ContentIdentity.root()+"/fxrs/") + (historicalModel(modelKey) ? prefix() : "") + leaf;
    }

    /** The definition is loaded under its actual bank-specific resource path.
     * Reject malformed uses of the reserved adapter prefix rather than silently
     * collapsing an unavailable historical dependency to its current basename. */
    private static boolean historicalEffect(String resourcePath) {
        String prefix = prefix();
        if (prefix == null || resourcePath == null || !resourcePath.contains(prefix)) return false;
        if (!resourcePath.matches((ContentIdentity.root()+"/fxrs/") + prefix + "[0-9]+\\.zfx"))
            throw new IllegalArgumentException("malformed historical effect resource: " + resourcePath);
        return true;
    }

    public static String effectMeshFilename(String effectResourcePath, String nativeFilename) {
        if (!historicalEffect(effectResourcePath)) return nativeFilename;
        if (nativeFilename == null || !nativeFilename.matches("[0-9]+\\.mod"))
            throw new IllegalArgumentException("literal historical FX mesh filename required: " + nativeFilename);
        String key = prefix() + nativeFilename.substring(0, nativeFilename.length() - 4);
        historicalModel(key); // a recovered mesh identity of the bank; no implicit current fallback
        return key + ".mod";
    }

    /** An emitter's texture leaf: CEffect::LoadCommon (zoa_graphics 0x10035DC0) passes the
     * literal 32-byte name to CParticleEmitterCommon::SetTexture, numeric or named. */
    public static String effectTextureKey(String effectResourcePath, String literalTextureId) {
        if (literalTextureId == null) return null;
        if (!literalTextureId.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("literal effect texture name required");
        String key = literalTextureId.toLowerCase(Locale.ROOT);
        return historicalEffect(effectResourcePath) ? prefix() + key : key;
    }

    /**
     * External overrides belong only to their exact current original resource root.
     * A nested bank/foreign namespace must not collapse to a current basename.
     * Scoped identities are packaged inputs, never unverified global overrides.
     */
    public static String externalOverrideKey(String namespace, String path, String root, String extension) {
        if (!ContentIdentity.namespace().equals(namespace) || path == null || !path.startsWith(root) || !path.endsWith(extension))
            return null;
        String leaf = path.substring(root.length(), path.length() - extension.length());
        if (leaf.isEmpty() || leaf.indexOf('/') >= 0 || leaf.indexOf('\\') >= 0
                || (prefix() != null && leaf.startsWith(prefix()))) return null;
        return leaf;
    }
}
