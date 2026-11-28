package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native catalog identities plus separately named MC raster adapter resources.
 * Does NOT infer unlocks, playable disposition or selected state from node+8. */
public final class SourceUnitCatalog {
    public record Entry(int catalogId, int unitId, String name, boolean catalogEnabled,
                        String zeroNodeFlagSprite, String nonzeroNodeFlagSprite,
                        String labelSprite, boolean labelOverflow, List<Integer> missingGlyphs) {
        public String sprite(int nodeFlagRaw) { return nodeFlagRaw == 0 ? zeroNodeFlagSprite : nonzeroNodeFlagSprite; }
    }
    private final SourceUiLibrary library;
    private final List<Entry> entries;
    private final Map<Integer, Entry> byUnit;
    private SourceUnitCatalog(JsonObject carrier) {
        if (carrier.get("pageSize").getAsInt()!=21) throw new IllegalArgumentException("catalog page size");
        library = SourceUiLibrary.bundled().withGraphics(carrier);
        List<Entry> values = new ArrayList<>(); Map<Integer,Entry> indexed = new HashMap<>();
        for (var value : carrier.getAsJsonArray("entries")) {
            var e = value.getAsJsonObject(); List<Integer> missing = new ArrayList<>();
            e.getAsJsonArray("unsupportedNameCodepoints").forEach(c -> missing.add(c.getAsInt()));
            var entry = new Entry(e.get("id").getAsInt(), e.get("unitId").getAsInt(), e.get("name").getAsString(),
                    e.get("catalogEnabledByte5").getAsInt()!=0, "catalog/"+e.get("zeroNodeFlagSpritePath").getAsString(),
                    "catalog/"+e.get("nonzeroNodeFlagSpritePath").getAsString(),e.get("labelSpritePath").getAsString(),
                    e.has("labelOverflow") && e.get("labelOverflow").getAsBoolean(),List.copyOf(missing));
            if (library.sprite(entry.zeroNodeFlagSprite)==null || library.sprite(entry.nonzeroNodeFlagSprite)==null
                    || (!entry.labelSprite.isEmpty() && library.sprite(entry.labelSprite)==null)
                    || indexed.putIfAbsent(entry.unitId,entry)!=null) throw new IllegalArgumentException("catalog identity/assets");
            values.add(entry);
        }
        if (values.size()!=carrier.get("entryCount").getAsInt()) throw new IllegalArgumentException("catalog count");
        entries=List.copyOf(values); byUnit=Map.copyOf(indexed);
    }
    private static final class Bundled {
        static final SourceUnitCatalog VALUE = load();
        static SourceUnitCatalog load() {
            try (var stream=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/catalog-ui.json"))) {
                if (stream==null) throw new IllegalStateException("missing catalog UI");
                return new SourceUnitCatalog(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
            } catch(java.io.IOException e) { throw new IllegalStateException("catalog UI",e); }
        }
    }
    public static SourceUnitCatalog bundled() { return Bundled.VALUE; }
    private static final class World {
        static final SourceUnitCatalog VALUE = load();
        static SourceUnitCatalog load() {
            try (var stream=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/world-catalog.json"))) {
                if (stream==null) throw new IllegalStateException("missing full world catalog");
                return new SourceUnitCatalog(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject());
            } catch(java.io.IOException e) { throw new IllegalStateException("world catalog",e); }
        }
    }
    /** MC craftable access to packaged definitions, not native unlock flags. */
    public static SourceUnitCatalog world() { return World.VALUE; }
    public SourceUiLibrary library() { return library; }
    public List<Entry> entries() { return entries; }
    public Entry entry(int unitId) { return byUnit.get(unitId); }
}
