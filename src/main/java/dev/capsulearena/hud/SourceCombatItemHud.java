package dev.capsulearena.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** External item HUD carriers, resolved by the equipped item's use-weapon ID. */
public final class SourceCombatItemHud {
    public record Icons(String normal, String selected) {}
    private static JsonObject table;

    private SourceCombatItemHud() {}

    public static Icons icons(int weaponId) {
        if (table == null) table = load();
        if (table.isEmpty()) return new Icons("", "");
        var weapons = table.getAsJsonObject("weapons");
        var row = weapons.getAsJsonObject(Integer.toString(weaponId));
        return row == null
                ? new Icons(weaponId == 0 ? table.get("empty").getAsString() : "", "")
                : new Icons(row.get("normal").getAsString(), row.get("selected").getAsString());
    }

    public record TextureSize(int width, int height) {}

    public static TextureSize selectedSize(String textureId) {
        if (table == null) table = load();
        var sizes = table.getAsJsonObject("textureSizes");
        var size = sizes == null ? null : sizes.getAsJsonArray(textureId);
        return size == null ? new TextureSize(256, 256)
                : new TextureSize(size.get(0).getAsInt(), size.get(1).getAsInt());
    }

    public static void reload() { table = null; }

    private static JsonObject load() {
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
                + "/runtime/combat_item_hud.json";
        try (var stream = PrivateContentStreams.open(path)) {
            if (stream == null) return new JsonObject();
            var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (data.get("schemaVersion").getAsInt() != 1)
                throw new IllegalArgumentException("unsupported item HUD schema");
            return data;
        } catch (IOException failure) {
            throw new IllegalStateException("unable to read item HUD content", failure);
        }
    }
}
