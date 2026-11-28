package dev.capsulearena.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.HostDataDocument;
import dev.combatcontent.protocol.PackInput;
import dev.combatcontent.protocol.PackManifest;
import dev.combatcontent.protocol.UnitDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContentPackStartupCacheTest {
    @TempDir Path temporary;

    @Test void sourceClipCacheKeepsVerifiedBytesAndRespectsPackIdentity() throws Exception {
        String name = ContentIdentity.root() + "/animations/shared.ani";
        var firstReads = new AtomicInteger();
        var first = sourceClip(name, new byte[]{1, 2, 3}, firstReads, true);
        byte[] mutable = ContentPacks.clip(first, name);
        mutable[0] = 42;
        assertArrayEquals(new byte[]{1, 2, 3}, ContentPacks.clip(first, name));
        assertEquals(1, firstReads.get());

        var second = sourceClip(name, new byte[]{4, 5}, new AtomicInteger(), true);
        assertArrayEquals(new byte[]{4, 5}, ContentPacks.clip(second, name));
        var empty = new ContentPacks.Loaded(Map.of(), Map.of(), Map.of(), Map.of(), List.of(), 0, "empty");
        assertNull(ContentPacks.clip(empty, name));

        var invalid = sourceClip(name, new byte[]{7}, new AtomicInteger(), false);
        assertThrows(java.io.IOException.class, () -> ContentPacks.clip(invalid, name));
    }

    private ContentPacks.Loaded sourceClip(String name, byte[] bytes, AtomicInteger reads, boolean validDigest) {
        var body = new JsonObject();
        body.addProperty("bytes", Base64.getEncoder().encodeToString(bytes));
        body.addProperty("sha256", FolderPack.sha256(validDigest ? bytes : new byte[]{0}));
        var id = new ContentId("test:clip/source");
        byte[] encoded = new HostDataDocument(id, ContentPacks.CLIP_SOURCE_PROFILE, body).encode();
        var entry = new PackManifest.Entry(id, "host_data", "clip.json", FolderPack.sha256(encoded));
        var manifest = new PackManifest(new ContentId("test:pack/clips"), "CC0-1.0", List.of(entry));
        var input = PackInput.of(manifest, (requested, limit) -> {
            reads.incrementAndGet();
            return encoded;
        });
        var pack = new ContentPacks.Pack(temporary, input);
        var source = new ContentPacks.Member(pack, id.value(), "host_data");
        var clip = new ContentPacks.Clip(null, null, null, source);
        return new ContentPacks.Loaded(Map.of(), Map.of(), Map.of(name, clip), Map.of(), List.of(), 1,
                FolderPack.sha256(manifest.encode()));
    }

    @Test void sameSizeUpdateWithPreservedTimestampLoadsNewUnit() throws Exception {
        Path root = Files.createDirectory(temporary.resolve("packs"));
        Path pack = Files.createDirectory(root.resolve("synthetic"));
        Path cache = temporary.resolve("cache");
        Path manifest = pack.resolve("pack.json");
        writePack(pack, "First");
        long length = Files.size(manifest);
        var timestamp = Files.getLastModifiedTime(manifest);
        var firstLoad = ContentPacks.load(List.of(root), cache);
        assertEquals("First", unitName(firstLoad));

        writePack(pack, "Later");
        Files.setLastModifiedTime(manifest, timestamp);
        assertEquals(length, Files.size(manifest));
        assertEquals(timestamp, Files.getLastModifiedTime(manifest));
        var laterLoad = ContentPacks.load(List.of(root), cache);
        assertEquals("Later", unitName(laterLoad));
        assertNotEquals(firstLoad.manifestFingerprint(), laterLoad.manifestFingerprint());
        var cachedLoad = ContentPacks.load(List.of(root), cache);
        assertEquals("Later", unitName(cachedLoad));
        assertEquals(laterLoad.manifestFingerprint(), cachedLoad.manifestFingerprint());
    }

    @Test void identicalManifestsMatchAcrossPathsAndExtraPresentationResources() throws Exception {
        Path server = Files.createDirectory(temporary.resolve("server"));
        Path serverPack = Files.createDirectory(server.resolve("published"));
        writePack(serverPack, "First");
        Path client = Files.createDirectory(temporary.resolve("client"));
        Path clientPack = Files.createDirectory(client.resolve("relocated"));
        Files.copy(serverPack.resolve("pack.json"), clientPack.resolve("pack.json"));
        Files.copy(serverPack.resolve("unit.json"), clientPack.resolve("unit.json"));
        Files.writeString(Files.createDirectory(client.resolve("visuals")).resolve("pack.mcmeta"),
                "{\"pack\":{\"pack_format\":34,\"description\":\"Local presentation\"}}");

        var serverContent = ContentPacks.load(List.of(server), null);
        var clientContent = ContentPacks.load(List.of(client), null);
        assertEquals(serverContent.manifestFingerprint(), clientContent.manifestFingerprint());
        assertEquals(1, clientContent.resources().size());
    }

    private static String unitName(ContentPacks.Loaded loaded) {
        String definition = new String(loaded.units().get("567"), StandardCharsets.UTF_8);
        return JsonParser.parseString(definition).getAsJsonObject().get("name").getAsString();
    }

    private static void writePack(Path pack, String name) throws Exception {
        var definition = new JsonObject();
        definition.addProperty("name", name);
        var id = new ContentId("test:unit/example");
        byte[] unit = new UnitDocument(id, ContentPacks.UNIT_PROFILE, 567, definition).encode();
        Files.write(pack.resolve("unit.json"), unit);
        var entry = new PackManifest.Entry(id, "unit", "unit.json", FolderPack.sha256(unit));
        byte[] manifest = new PackManifest(new ContentId("test:pack/demo"), "CC0-1.0", List.of(entry)).encode();
        Files.write(pack.resolve("pack.json"), manifest);
    }
}
