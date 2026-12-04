package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.ContentPacks;
import dev.capsulearena.battle.SourceRoomUnitBanks;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** The number of units the loaded content declares: the unit documents of the content packs, otherwise the
 * bundled unit index. Unit-keyed tables are checked against it, so a pack that adds units (with their table
 * rows) keeps them consistent; the original content declares exactly 1111. */
public final class SourceUnitCount {
    private static volatile int count = -1;

    private SourceUnitCount() { }

    public static int declared() {
        int value = count;
        if (value < 0) {
            synchronized (SourceUnitCount.class) {
                if (count < 0) count = read();
                value = count;
            }
        }
        return value;
    }

    /** The ordinary world catalogue excludes explicitly declared room actors. */
    public static int worldCatalogCount() {
        var roomOnly=SourceRoomUnitBanks.roomOnlyUnitIds();
        if (!roomOnly.isEmpty()) {
            var packs=ContentPacks.get();
            if (packs==null || !packs.units().keySet().containsAll(roomOnly))
                throw new IllegalStateException("room-only unit declarations require matching packed units");
        }
        return declared()-roomOnly.size();
    }

    /** Unit ids an imported unit catalogue supplies (declared by the content's unit index;
     * empty for the original content). Original-content pins count the other units. */
    /** The content index's own units minus imported unit-catalogue ids: the original content
     * (authored built-in packs are not indexed there). */
    public static java.util.Set<String> originalUnitIds() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/unit-index.json"))) {
            if (stream == null) {
                if (dev.capsulearena.content.ContentPacks.get() != null) return java.util.Set.of();
                throw new IllegalStateException("missing bundled unit index");
            }
            var index = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var result = new java.util.HashSet<String>();
            index.getAsJsonArray("unitIds").forEach(e -> result.add(e.getAsString()));
            if (index.has("overlayUnitIds")) index.getAsJsonArray("overlayUnitIds").forEach(e -> result.remove(e.getAsString()));
            return java.util.Set.copyOf(result);
        } catch (IOException error) {
            throw new IllegalStateException("bundled unit index unreadable", error);
        }
    }

    public static java.util.Set<String> overlayUnitIds() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/unit-index.json"))) {
            if (stream == null) return java.util.Set.of();
            var index = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!index.has("overlayUnitIds")) return java.util.Set.of();
            var result = new java.util.HashSet<String>();
            index.getAsJsonArray("overlayUnitIds").forEach(e -> result.add(e.getAsString()));
            return java.util.Set.copyOf(result);
        } catch (IOException error) {
            throw new IllegalStateException("bundled unit index unreadable", error);
        }
    }

    private static int read() {
        var packs = dev.capsulearena.content.ContentPacks.get();
        if (packs != null) return packs.units().size();
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/unit-index.json"))) {
            if (stream == null) throw new IllegalStateException("missing bundled unit index");
            var index = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            return index.getAsJsonArray("unitIds").size();
        } catch (IOException error) {
            throw new IllegalStateException("bundled unit index unreadable", error);
        }
    }
}
