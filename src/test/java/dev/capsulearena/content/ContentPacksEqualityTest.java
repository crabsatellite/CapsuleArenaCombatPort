package dev.capsulearena.content;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** The packs exported from the original content (content/packs/<namespace>, made by the importer)
 * give the engine exactly the original units and tables: same members, order and number text. */
@Tag("content-packs")
class ContentPacksEqualityTest {
    private static final Path ORIGINAL = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static final Path PACKS = Path.of(("content/packs/"+ContentIdentity.namespace()));
    private static final Gson ORDERED = new GsonBuilder().serializeNulls().create();

    private static String ordered(byte[] json) {
        return ORDERED.toJson(JsonParser.parseString(new String(json, StandardCharsets.UTF_8)));
    }

    @Test void exportedPacksReproduceEveryOriginalTableAndUnit() throws Exception {
        assertTrue(Files.isDirectory(PACKS), "exported packs absent; run scripts/import_local_assets.ps1");
        var loaded = ContentPacks.load(ContentPacks.roots(PACKS.toString()));
        var tables = new TreeSet<String>();
        for (Path folder : List.of(ORIGINAL, ORIGINAL.resolve("runtime")))
            try (var list = Files.list(folder)) {
                for (Path file : list.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".json")).toList())
                    tables.add(ORIGINAL.relativize(file).toString().replace('\\', '/'));
            }
        assertEquals(tables, loaded.tables().keySet(), "table set");
        for (String table : tables) {
            assertEquals(ordered(Files.readAllBytes(ORIGINAL.resolve(table))), ordered(loaded.tables().get(table)), table);
            assertTrue(ContentPacks.served(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/") + table), table);
        }
        var units = new TreeSet<String>();
        try (var list = Files.list(ORIGINAL.resolve("units"))) {
            list.forEach(p -> units.add(p.getFileName().toString().replace(".json", "")));
        }
        assertEquals(units, loaded.units().keySet(), "unit set");
        for (String unit : units)
            assertEquals(ordered(Files.readAllBytes(ORIGINAL.resolve("units/" + unit + ".json"))), ordered(loaded.units().get(unit)), unit);
        assertFalse(ContentPacks.served(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/effects/0001.json")));
        assertFalse(ContentPacks.served(loaded, ("assets/"+ContentIdentity.namespace()+"/sounds.json")));
        clipsCoverEveryOriginalClipAndProjectItsBytes(loaded);
        modelsCoverEveryOriginalModelWithExactGeometryAndObs(loaded);
        everyOtherOriginalFileIsInTheResourceFolderByteForByte(loaded);
    }

    /** Everything the protocol packs do not cover is in the packs' resource folder, byte for byte, and
     * the input boundary's pack-mode lookup finds it there; together the packs hold every original file. */
    private static void everyOtherOriginalFileIsInTheResourceFolderByteForByte(ContentPacks.Loaded loaded) throws Exception {
        Path namespace = Path.of(("content/original/assets/"+ContentIdentity.namespace()));
        var expected = new TreeSet<String>();
        try (var walk = Files.walk(namespace)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String relative = namespace.relativize(p).toString().replace('\\', '/');
                boolean protocol = relative.startsWith((ContentIdentity.root()+"/units/")) || relative.startsWith((ContentIdentity.root()+"/runtime/")) || relative.startsWith((ContentIdentity.root()+"/animations/"))
                        || relative.startsWith((ContentIdentity.root()+"/models/")) || relative.startsWith((ContentIdentity.root()+"/obs-carriers/"))
                        || relative.startsWith((ContentIdentity.root()+"/")) && relative.endsWith(".json") && relative.indexOf('/', (ContentIdentity.root()+"/").length()) < 0;
                if (!protocol) expected.add(relative);
            });
        }
        assertEquals(1, loaded.resources().size(), "one resource folder");
        Path resources = loaded.resources().getFirst().resolve(("assets/"+ContentIdentity.namespace()));
        var actual = new TreeSet<String>();
        try (var walk = Files.walk(resources)) {
            walk.filter(Files::isRegularFile).forEach(p -> actual.add(resources.relativize(p).toString().replace('\\', '/')));
        }
        assertEquals(expected, actual, "resource file set");
        for (String relative : expected)
            assertArrayEquals(Files.readAllBytes(namespace.resolve(relative)), Files.readAllBytes(resources.resolve(relative)), relative);
        try (var stream = ContentPacks.resource(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/") + Files.list(namespace.resolve((ContentIdentity.root()+"/fxrs"))).findFirst().orElseThrow().getFileName())) {
            assertNotNull(stream, "boundary finds effect files in the resource folder");
        }
        assertNull(ContentPacks.resource(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/absent.zfx")));
    }

    /** Every original model and OBS carrier is provided; on a fixed spread of models the engine's
     * materialisation gives the exact geometry bytes and the same OBS API identity as decoding the
     * original (the exporter checks every model the same way). */
    private static void modelsCoverEveryOriginalModelWithExactGeometryAndObs(ContentPacks.Loaded loaded) throws Exception {
        var report = JsonParser.parseString(Files.readString(PACKS.resolve("models-export-report.json"))).getAsJsonObject();
        assertEquals(0, report.getAsJsonObject("refused").size(), "refused models: " + report.get("refused"));
        var names = new TreeSet<String>();
        for (String folder : List.of("models", "obs-carriers"))
            try (var list = Files.list(ORIGINAL.resolve(folder))) {
                list.filter(p -> p.toString().endsWith(".mod")).forEach(p -> names.add((ContentIdentity.root()+"/") + folder + "/" + p.getFileName()));
            }
        assertEquals(names, new TreeSet<>(loaded.models().keySet()), "model set");
        int index = 0, checked = 0;
        for (String name : names) {
            if (index++ % 25 != 0 && !name.startsWith((ContentIdentity.root()+"/obs-carriers/"))) continue;
            byte[] original = Files.readAllBytes(ORIGINAL.resolve(name.substring((ContentIdentity.root()+"/").length())));
            String filename = name.substring(name.lastIndexOf('/') + 1);
            var model = loaded.models().get(name);
            assertEquals(dev.combatcontent.protocol.FolderPack.sha256(original), model.sourceSha256(), name);
            var parsed = dev.capsulearena.format.ZoaModParser.parse(original, filename);
            var prefix = dev.capsulearena.format.SourceModelGeometryProjection.materialize(
                    dev.combatcontent.protocol.ModelRigDocument.decode(model.rig().read()),
                    dev.combatcontent.protocol.MeshDataDocument.decode(model.mesh().read()),
                    dev.combatcontent.protocol.HostDataDocument.decode(model.layout().read()).data().toString()
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8), filename).sourcePrefix();
            assertArrayEquals(java.util.Arrays.copyOf(original, parsed.getKudizOffset()), prefix, name);
            var packed = ContentPacks.model(loaded, name, filename);
            assertEquals(dev.capsulearena.animation.obs.SourcePresentationProjection.identity(
                            dev.capsulearena.animation.obs.ObsDataStore.parse(original, parsed.getKudizOffset())),
                    dev.capsulearena.animation.obs.SourcePresentationProjection.identity(packed.obs()), name);
            byte[] saved = dev.capsulearena.animation.obs.SourceObsApiIdentity.bytes(packed.obs());
            assertArrayEquals(saved, dev.capsulearena.animation.obs.SourceObsApiIdentity.bytes(
                    dev.capsulearena.animation.obs.SourceObsApiIdentity.restore(saved)), "saved presentation " + name);
            assertEquals(parsed.getBoneCount(), packed.geometry().getBoneCount(), name);
            assertEquals(parsed.getMeshCount(), packed.geometry().getMeshCount(), name);
            checked++;
        }
        assertTrue(checked > 60, "checked models " + checked);
        assertTrue(ContentPacks.served(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod")));
        assertNull(ContentPacks.bytes(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod")), "raw model bytes are never served");
    }

    /** Every original clip is provided (the exporter refuses none; any refusal is reported) and the
     * engine's loader projects the original bytes of every one of them; the input boundary serves a
     * fixed spread of them the same way. */
    private static void clipsCoverEveryOriginalClipAndProjectItsBytes(ContentPacks.Loaded loaded) throws Exception {
        var report = JsonParser.parseString(Files.readString(PACKS.resolve("clips-export-report.json"))).getAsJsonObject();
        assertEquals(0, report.getAsJsonObject("refused").size(), "refused clips: " + report.get("refused"));
        var names = new TreeSet<String>();
        try (var list = Files.list(ORIGINAL.resolve("animations"))) {
            list.forEach(p -> names.add((ContentIdentity.root()+"/animations/") + p.getFileName()));
        }
        assertEquals(names, new TreeSet<>(loaded.clips().keySet()), "clip set");
        var remainders = report.getAsJsonObject("sourceRemainders").keySet();
        int index = 0, checked = 0;
        for (String name : names) {
            String clipName = name.substring((ContentIdentity.root()+"/animations/").length(), name.length() - ".ani".length());
            byte[] original = Files.readAllBytes(ORIGINAL.resolve(name.substring((ContentIdentity.root()+"/").length())));
            assertArrayEquals(original, ContentPacks.clip(loaded, name), name);
            if (index++ % 40 == 0 || remainders.contains(clipName))
                assertArrayEquals(original, ContentPacks.bytes(loaded, ("assets/"+ContentIdentity.namespace()+"/") + name), name);
            checked++;
        }
        assertEquals(names.size(), checked, "checked clips");
        assertTrue(ContentPacks.served(loaded, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/0001.ani")));
    }
}
