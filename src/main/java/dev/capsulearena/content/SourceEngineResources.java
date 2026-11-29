package dev.capsulearena.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Resources the engine itself names rather than a unit's data: the sounds and effects of engine
 * events, the models its fallbacks compare against, its interface atlases and its interface panels,
 * read by role from {@code runtime/engine_resources.json}. The framework carries no original
 * resource name; the distribution supplies them, as read from the original client.
 *
 * <p>Roles. Sounds: {@code acquired} (target acquisition and the shared four-sample 2D voice),
 * {@code funnelAcquired}, {@code attackRefusalEmpty}, {@code attackRefusalCooling},
 * {@code unitDestroyed}, {@code unitDestroyedAlternate}. Effects: {@code dive},
 * {@code boostForward}, {@code specialBoostForward}, {@code specialBoostRight},
 * {@code specialBoostLeft}, {@code customCritical}, {@code unitDestruction}, {@code mapDefeat},
 * {@code skillActivation}, {@code skillActivationAlternate}, {@code missileFallback}. Models:
 * {@code standardFallbackMissile}, {@code splitHomingFallbackMissile}. Textures:
 * {@code gridHudAtlas}, {@code playerInfoAtlas}, {@code radarAtlas}, {@code miniMapAtlas},
 * {@code miniMapOverlay}, {@code expandedMiniMapAtlas}, {@code sundryInfoAtlas},
 * {@code weaponSlotAtlas}, {@code cursorAtlas}, {@code scopeCursorAtlas},
 * {@code cursorLabelAtlas}, {@code targetReticleAtlas}, {@code unitHealthAtlas}; each texture's
 * pixel size is in {@code textureSizes}. Panels: {@code respawnPanel}, {@code unitCatalogPanel},
 * {@code roomSetupPanel}, {@code roomLobbyPanel}. {@code skillActivationAlternateRange} is the
 * inclusive skill id range that shows the alternate activation effect.</p>
 */
public final class SourceEngineResources {
    public record Size(int width, int height) {}

    public record MobContactEffect(String impactEffectPath, float impactScaleRaw) {
        public MobContactEffect {
            if (impactEffectPath == null || impactEffectPath.isBlank()
                    || !Float.isFinite(impactScaleRaw) || impactScaleRaw < 0) {
                throw new IllegalArgumentException("invalid Minecraft mob contact effect");
            }
        }
    }

    public record Table(Map<String, String> sounds, Map<String, String> effects, Map<String, String> models,
                        Map<String, String> textures, Map<String, String> panels, Map<String, Size> textureSizes,
                        int skillActivationAlternateFirst, int skillActivationAlternateLast,
                        MobContactEffect mobContactEffect) {
        public Table(Map<String, String> sounds, Map<String, String> effects, Map<String, String> models,
                     Map<String, String> textures, Map<String, String> panels, Map<String, Size> textureSizes,
                     int skillActivationAlternateFirst, int skillActivationAlternateLast) {
            this(sounds, effects, models, textures, panels, textureSizes,
                    skillActivationAlternateFirst, skillActivationAlternateLast, null);
        }

        public String sound(String role) { return required(sounds, "sound", role); }
        public String effect(String role) { return required(effects, "effect", role); }
        public String model(String role) { return required(models, "model", role); }
        public String texture(String role) { return required(textures, "texture", role); }
        public String panel(String role) { return required(panels, "panel", role); }

        /** The texture's resource id: its file name without folder or extension. */
        public String textureId(String role) { return id(texture(role)); }
        /** The panel's resource id: its file name without folder or extension. */
        public String panelId(String role) { return id(panel(role)); }

        public Size textureSize(String role) {
            Size size = textureSizes.get(texture(role));
            if (size == null) throw new IllegalStateException("engine resources give no size for texture " + role);
            return size;
        }

        private static String required(Map<String, String> group, String kind, String role) {
            String path = group.get(role);
            if (path == null) throw new IllegalStateException("engine resources name no " + kind + " " + role);
            return path;
        }
    }

    private static Table table;

    private SourceEngineResources() {}

    public static synchronized Table get() {
        Table resources = loadIfPresent();
        if (resources == null) throw new IllegalStateException("missing engine resources table");
        return resources;
    }

    /** Content may opt into an authored impact carrier for attacks by external mobs. */
    public static synchronized MobContactEffect mobContactEffect() {
        Table resources = loadIfPresent();
        return resources == null ? null : resources.mobContactEffect();
    }

    private static Table loadIfPresent() {
        if (table != null) return table;
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/engine_resources.json";
        try (var stream = PrivateContentStreams.open(path)) {
            if (stream == null) return null;
            table = parse(JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            return table;
        } catch (Exception error) {
            throw new IllegalStateException("cannot load engine resources table", error);
        }
    }

    /** Uses a table supplied directly instead of the content's, as tests and tools do. */
    public static synchronized void install(Table supplied) {
        table = supplied;
    }

    /** A resource name's id: the file name after the last slash or backslash, without its extension. */
    public static String id(String path) {
        String leaf = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
        int dot = leaf.lastIndexOf('.');
        return dot > 0 ? leaf.substring(0, dot) : leaf;
    }

    public static Table parse(JsonObject root) {
        if (root.get("schemaVersion").getAsInt() != 2) throw new IllegalStateException("engine resources schema differs");
        var range = root.getAsJsonArray("skillActivationAlternateRange");
        Map<String, String> textures = group(root, "textures");
        Map<String, Size> sizes = new HashMap<>();
        for (var entry : root.getAsJsonObject("textureSizes").entrySet()) {
            var size = entry.getValue().getAsJsonArray();
            int width = size.size() == 2 ? size.get(0).getAsInt() : 0, height = size.size() == 2 ? size.get(1).getAsInt() : 0;
            if (width <= 0 || height <= 0)
                throw new IllegalStateException("engine resource texture size " + entry.getKey() + " is invalid");
            sizes.put(entry.getKey(), new Size(width, height));
        }
        for (var entry : textures.entrySet())
            if (!sizes.containsKey(entry.getValue()))
                throw new IllegalStateException("engine resource texture " + entry.getKey() + " has no size");
        MobContactEffect mobContactEffect = null;
        if (root.has("mobContactEffect")) {
            var mobContact = root.getAsJsonObject("mobContactEffect");
            mobContactEffect = new MobContactEffect(mobContact.get("impactEffectPath").getAsString(),
                    mobContact.get("impactScaleRaw").getAsFloat());
        }
        return new Table(group(root, "sounds"), group(root, "effects"), group(root, "models"), textures,
                group(root, "panels"), Map.copyOf(sizes), range.get(0).getAsInt(), range.get(1).getAsInt(), mobContactEffect);
    }

    private static Map<String, String> group(JsonObject root, String name) {
        Map<String, String> paths = new HashMap<>();
        for (var entry : root.getAsJsonObject(name).entrySet()) {
            String path = entry.getValue().getAsString();
            if (path.isBlank()) throw new IllegalStateException("engine resource " + name + "/" + entry.getKey() + " is blank");
            paths.put(entry.getKey(), path);
        }
        return Map.copyOf(paths);
    }
}
