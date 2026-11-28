package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Immutable UIR/SPR carrier. Per-screen dynamic bindings never mutate these resources. */
public final class SourceUiLibrary {
    private final Map<String, Dialog> dialogs;
    private final Map<String, Sprite> sprites;
    private final Map<String, Texture> textures;

    public record Pack(String path, float offsetX, float offsetY, boolean autoPlay) {}
    public record Point(float x, float y) {}
    public record Widget(String name, int typeRaw, float x, float y, float z, int width, int height,
                         boolean visible, boolean enabled, boolean rectHit, boolean polygonHit,
                         List<Point> polygon, int active, List<Pack> packs, int textPackCount,
                         String staticText, int opaqueBytes) {
        public boolean contains(double localX, double localY) {
            // Owner resolves effective visibility/enabled, including dynamic source bindings.
            if (polygonHit && polygon.size() >= 3) {
                boolean inside = false;
                for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
                    Point a = polygon.get(i), b = polygon.get(j);
                    if ((a.y > localY) != (b.y > localY)
                            && localX < (b.x - a.x) * (localY - a.y) / (b.y - a.y) + a.x) inside = !inside;
                }
                return inside;
            }
            // +167 enables the rectangle hit path; visibility is independently +162.
            return rectHit && localX >= 0 && localY >= 0 && localX < width && localY < height;
        }
    }
    public record Dialog(String id, Widget root, List<Widget> children) {
        public Widget widget(String name) {
            return children.stream().filter(w -> w.name.equals(name)).findFirst().orElse(null);
        }
    }
    public record Frame(int duration, int width, int height, float u0, float v0, float u1, float v1,
                        int argb, String texturePath) {}
    public record Sprite(float rate, List<Frame> frames) {}
    public record Texture(String resource, int width, int height) {}

    private SourceUiLibrary(Map<String, Dialog> dialogs, Map<String, Sprite> sprites, Map<String, Texture> textures) {
        this.dialogs = Map.copyOf(dialogs); this.sprites = Map.copyOf(sprites); this.textures = Map.copyOf(textures);
    }

    private static final class Bundled { private static final SourceUiLibrary VALUE = load(); }
    public static SourceUiLibrary bundled() { return Bundled.VALUE; }
    public Set<String> dialogIds() { return dialogs.keySet(); }
    public Dialog dialog(String id) { return dialogs.get(id); }
    public Sprite sprite(String path) { return sprites.get(path.toLowerCase(Locale.ROOT)); }
    public Texture texture(String path) { return textures.get(path.toLowerCase(Locale.ROOT)); }

    /** Merge a namespaced extension. Never override a pre-existing carrier. */
    public SourceUiLibrary withGraphics(JsonObject graphics) {
        var carrier = graphics.deepCopy(); carrier.add("layouts", new JsonObject());
        var extension = parse(carrier);
        Map<String, Sprite> mergedSprites = new LinkedHashMap<>(sprites);
        Map<String, Texture> mergedTextures = new LinkedHashMap<>(textures);
        extension.sprites.forEach((k,v) -> { if (mergedSprites.putIfAbsent(k,v) != null) throw new IllegalArgumentException("UI sprite collision " + k); });
        extension.textures.forEach((k,v) -> { if (mergedTextures.putIfAbsent(k,v) != null) throw new IllegalArgumentException("UI texture collision " + k); });
        return new SourceUiLibrary(dialogs,mergedSprites,mergedTextures);
    }

    private static SourceUiLibrary load() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-ui.json"))) {
            if (stream == null) throw new IllegalStateException("missing source UI carrier");
            return parse(JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (java.io.IOException e) { throw new IllegalStateException("source UI carrier", e); }
    }

    public static SourceUiLibrary parse(JsonObject object) {
        if (object==null || !object.has("schemaVersion") || !object.has("layouts") || !object.has("sprites") || !object.has("textures"))
            throw new IllegalArgumentException("incomplete source UI carrier");
        if (object.get("schemaVersion").getAsInt() != 1) throw new IllegalArgumentException("source UI schema");
        Map<String, Texture> textures = new LinkedHashMap<>();
        object.getAsJsonObject("textures").entrySet().forEach(entry -> {
            var t = entry.getValue().getAsJsonObject();
            var texture = new Texture(t.get("resource").getAsString(), t.get("width").getAsInt(), t.get("height").getAsInt());
            if (texture.width <= 0 || texture.height <= 0 || !(texture.resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/source-ui/"))
                    || texture.resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/catalog-ui/"))
                    || texture.resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/world-ui/"))
                    || texture.resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tag-ui/"))
                    || texture.resource.startsWith((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/room-ui/"))))
                throw new IllegalArgumentException("source UI texture");
            textures.put(entry.getKey().toLowerCase(Locale.ROOT), texture);
        });
        Map<String, Sprite> sprites = new LinkedHashMap<>();
        object.getAsJsonObject("sprites").entrySet().forEach(entry -> {
            var s = entry.getValue().getAsJsonObject(); List<Frame> frames = new ArrayList<>();
            for (var element : s.getAsJsonArray("frames")) {
                var f = element.getAsJsonObject(); var uv = f.getAsJsonObject("uv");
                String texturePath = f.get("texturePath").getAsString().toLowerCase(Locale.ROOT);
                if (!texturePath.isEmpty() && !textures.containsKey(texturePath)) throw new IllegalArgumentException("unresolved UI sprite texture");
                var frame = new Frame(f.get("durationSourceUpdates").getAsInt(), f.get("width").getAsInt(), f.get("height").getAsInt(),
                        uv.get("left").getAsFloat(), uv.get("top").getAsFloat(), uv.get("right").getAsFloat(), uv.get("bottom").getAsFloat(),
                        (int) f.get("colorArgb").getAsLong(), texturePath);
                if (frame.duration < 0 || frame.width <= 0 || frame.height <= 0
                        || !Float.isFinite(frame.u0 + frame.u1 + frame.v0 + frame.v1)) throw new IllegalArgumentException("UI frame");
                frames.add(frame);
            }
            float rate = s.get("playbackRate").getAsFloat();
            if (frames.isEmpty() || !Float.isFinite(rate) || rate < 0) throw new IllegalArgumentException("UI sprite");
            sprites.put(entry.getKey().toLowerCase(Locale.ROOT), new Sprite(rate, List.copyOf(frames)));
        });
        Map<String, Dialog> dialogs = new LinkedHashMap<>();
        object.getAsJsonObject("layouts").entrySet().forEach(entry -> {
            var l = entry.getValue().getAsJsonObject(); List<Widget> children = new ArrayList<>(); Set<String> names = new HashSet<>();
            var root = widget(l.getAsJsonObject("root"), sprites);
            if (root.typeRaw != 2) throw new IllegalArgumentException("UI root");
            for (var child : l.getAsJsonArray("children")) {
                var w = widget(child.getAsJsonObject(), sprites);
                if (!names.add(w.name)) throw new IllegalArgumentException("duplicate UI widget");
                children.add(w);
            }
            if (l.get("childCount").getAsInt() != children.size()) throw new IllegalArgumentException("UI child count");
            dialogs.put(entry.getKey(), new Dialog(entry.getKey(), root, List.copyOf(children)));
        });
        return new SourceUiLibrary(dialogs, sprites, textures);
    }

    private static Widget widget(JsonObject w, Map<String, Sprite> sprites) {
        List<Pack> packs = new ArrayList<>(); List<Point> polygon = new ArrayList<>();
        for (var e : w.getAsJsonArray("spritePacks")) {
            var p = e.getAsJsonObject(); String path = p.get("path").getAsString().toLowerCase(Locale.ROOT);
            if (!path.isEmpty() && !sprites.containsKey(path)) throw new IllegalArgumentException("unresolved UI pack");
            float x = p.get("offsetX").getAsFloat(), y = p.get("offsetY").getAsFloat();
            if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("UI pack offset");
            packs.add(new Pack(path, x, y, p.get("autoPlay").getAsBoolean()));
        }
        for (var e : w.getAsJsonArray("collisionPolygon")) {
            var p = e.getAsJsonArray(); float x = p.get(0).getAsFloat(), y = p.get(1).getAsFloat();
            if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("UI hit polygon");
            polygon.add(new Point(x, y));
        }
        String text = w.get("staticText").isJsonNull() ? "" : w.getAsJsonObject("staticText").get("text").getAsString();
        var widget = new Widget(w.get("name").getAsString(), w.get("typeRaw").getAsInt(), w.get("x").getAsFloat(), w.get("y").getAsFloat(),
                w.get("z").getAsFloat(), w.get("width").getAsInt(), w.get("height").getAsInt(), w.get("visible").getAsBoolean(),
                w.get("enabled").getAsBoolean(), w.get("rectHitRaw").getAsBoolean(), w.get("polygonHitRaw").getAsBoolean(),
                List.copyOf(polygon), w.get("activeTextureRaw").getAsInt(), List.copyOf(packs), w.getAsJsonArray("textPacks").size(),
                text, w.get("opaqueTrailerSize").getAsInt());
        if (!Float.isFinite(widget.x) || !Float.isFinite(widget.y) || !Float.isFinite(widget.z)
                || widget.width < 0 || widget.height < 0) throw new IllegalArgumentException("UI widget geometry");
        return widget;
    }
}
