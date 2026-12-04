package dev.capsulearena.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuiltinDefaultPacksTest {
    private String prevIdentityProp;
    private String prevPacksProp;
    private String prevDefaultUnitsProp;
    private String prevReqExtProp;

    @BeforeEach
    void saveAndReset() {
        prevIdentityProp = System.getProperty(ContentIdentity.PROPERTY);
        prevPacksProp = System.getProperty(ContentPacks.PROPERTY);
        prevDefaultUnitsProp = System.getProperty(BuiltinDefaultPacks.ENABLED_PROPERTY);
        prevReqExtProp = System.getProperty(BuiltinDefaultPacks.REQUIRE_EXTERNAL_PROPERTY);
        clearProp(ContentIdentity.PROPERTY);
        clearProp(ContentPacks.PROPERTY);
        clearProp(BuiltinDefaultPacks.ENABLED_PROPERTY);
        clearProp(BuiltinDefaultPacks.REQUIRE_EXTERNAL_PROPERTY);
        ContentPacks.resetForTests();
        ContentIdentity.resetForTests();
        BuiltinDefaultPacks.setSuppressLegacyCheckForTests(true);
    }

    @AfterEach
    void restore() {
        restoreProp(ContentIdentity.PROPERTY, prevIdentityProp);
        restoreProp(ContentPacks.PROPERTY, prevPacksProp);
        restoreProp(BuiltinDefaultPacks.ENABLED_PROPERTY, prevDefaultUnitsProp);
        restoreProp(BuiltinDefaultPacks.REQUIRE_EXTERNAL_PROPERTY, prevReqExtProp);
        ContentPacks.resetForTests();
        ContentIdentity.resetForTests();
    }

    private static void clearProp(String key) {
        System.clearProperty(key);
    }

    private static void restoreProp(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    @Test
    void standaloneEmptyUserRootsLoadsOnlyFourAiGirlsAndThreeFunnelActors(@TempDir Path temp) throws Exception {
        Path cache = temp.resolve("cache");
        BuiltinDefaultPacks.setCacheDirectoryForTests(cache);
        BuiltinDefaultPacks.Resolution res = BuiltinDefaultPacks.resolve(List.of());
        assertEquals(1, res.extraRoots().size());
        assertTrue(res.prependExtraRoots());
        assertNotNull(res.identityFile());
        assertTrue(Files.isRegularFile(res.identityFile()));

        assertEquals("capsulecontent", ContentIdentity.namespace());
        assertEquals("arena", ContentIdentity.root());
        ContentPacks.Loaded loaded = ContentPacks.load(res.extraRoots());
        assertEquals(Set.of("90001", "90002", "90003", "90004"), loaded.units().keySet());
        assertTrue(loaded.models().keySet().containsAll(Set.of(
                "arena/models/90001.mod", "arena/models/90002.mod", "arena/models/90003.mod",
                "arena/models/90004.mod", "arena/models/90005.mod", "arena/models/90006.mod",
                "arena/models/90007.mod", "arena/models/0435.mod", "arena/models/90009.mod")));
        byte[] catalogBytes = loaded.tables().get("world-catalog.json");
        assertNotNull(catalogBytes);
        var catalog = JsonParser.parseString(new String(catalogBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(4, catalog.getAsJsonArray("entries").size());
    }

    @Test
    void customPacksWithoutContentIdentityMergeWithStandaloneBase(@TempDir Path temp) throws Exception {
        Path cache = temp.resolve("cache");
        Path userRoot = temp.resolve("user");
        writeMinimalUnitPack(userRoot.resolve("custom-unit"), 88001, false, null);

        BuiltinDefaultPacks.setCacheDirectoryForTests(cache);
        BuiltinDefaultPacks.Resolution res = BuiltinDefaultPacks.resolve(List.of(userRoot));
        assertEquals(1, res.extraRoots().size());
        assertTrue(res.prependExtraRoots());

        ContentPacks.Loaded loaded = ContentPacks.load(List.of(res.extraRoots().getFirst(), userRoot));
        assertTrue(loaded.units().containsKey("88001"));
        assertTrue(loaded.units().keySet().containsAll(Set.of("90001", "90002", "90003", "90004")));
    }

    @Test
    void externalPacksWithCustomIdentityMissingAiGirlsGetAdaptedCopy(@TempDir Path temp) throws Exception {
        Path cache = temp.resolve("cache");
        Path extRoot = temp.resolve("external");
        Files.createDirectories(extRoot);
        Files.writeString(extRoot.resolve(ContentIdentity.FILE), """
                {
                  "format": "capsule-arena-content-identity",
                  "version": 1,
                  "namespace": "customns",
                  "root": "customroot",
                  "contentMod": "custommod",
                  "researchPrefix": "custom_"
                }
                """, StandardCharsets.UTF_8);
        writeMinimalUnitPack(extRoot.resolve("ext-base"), 10001, true, "customns/customroot");

        System.setProperty(ContentPacks.PROPERTY, extRoot.toString());
        System.setProperty(BuiltinDefaultPacks.ENABLED_PROPERTY, "true");
        BuiltinDefaultPacks.setCacheDirectoryForTests(cache);
        BuiltinDefaultPacks.Resolution res = BuiltinDefaultPacks.resolve(List.of(extRoot));
        assertEquals(1, res.extraRoots().size());
        assertFalse(res.prependExtraRoots());

        assertEquals("customns", ContentIdentity.namespace());
        assertEquals("customroot", ContentIdentity.root());
        ContentPacks.Loaded loaded = ContentPacks.load(List.of(extRoot, res.extraRoots().getFirst()));
        assertTrue(loaded.units().containsKey("10001"));
        assertTrue(loaded.units().keySet().containsAll(Set.of("90001", "90002", "90003", "90004")));
        assertTrue(loaded.models().keySet().containsAll(Set.of(
                "customroot/models/90001.mod", "customroot/models/90005.mod",
                "customroot/models/90006.mod", "customroot/models/90007.mod")));
        assertTrue(loaded.tables().containsKey("world-catalog.json"));
    }

    @Test
    void externalPacksAlreadyDeclaringAllFourAiGirlsAddZeroBuiltinRoots(@TempDir Path temp) throws Exception {
        Path cache = temp.resolve("cache");
        Path extRoot = temp.resolve("full");
        Files.createDirectories(extRoot);
        Files.writeString(extRoot.resolve(ContentIdentity.FILE), """
                {
                  "format": "capsule-arena-content-identity",
                  "version": 1,
                  "namespace": "customns",
                  "root": "customroot",
                  "contentMod": "custommod",
                  "researchPrefix": "custom_"
                }
                """, StandardCharsets.UTF_8);
        for (int uid : List.of(90001, 90002, 90003, 90004)) {
            writeMinimalUnitPack(extRoot.resolve("unit-" + uid), uid, false, null);
        }

        BuiltinDefaultPacks.setCacheDirectoryForTests(cache);
        BuiltinDefaultPacks.Resolution res = BuiltinDefaultPacks.resolve(List.of(extRoot));
        assertTrue(res.extraRoots().isEmpty());
    }

    @Test
    void localExternalStackCoexistenceMatchesExpectedUnitCounts(@TempDir Path temp) throws Exception {
        String prop = System.getProperty("capsulearena.tests.localContentRootsFile");
        Assumptions.assumeTrue(prop != null && !prop.isBlank(), "local content-roots.txt property not supplied");
        Path rootsFile = Path.of(prop);
        Assumptions.assumeTrue(Files.isRegularFile(rootsFile), "local content-roots.txt missing: " + rootsFile);
        Path gameDir = rootsFile.toAbsolutePath().normalize().getParent().getParent();
        List<Path> allRoots = Files.readAllLines(rootsFile, StandardCharsets.UTF_8).stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !s.startsWith("#"))
                .map(s -> {
                    Path p = Path.of(s);
                    return p.isAbsolute() ? p.normalize() : gameDir.resolve(p).normalize();
                })
                .toList();
        Assumptions.assumeTrue(allRoots.size() >= 2 && Files.isDirectory(allRoots.getFirst()));

        // Case C1: layer-00 alone (has content-identity.json, lacks 90001..90004)
        {
            Path layer00 = allRoots.getFirst();
            System.setProperty(ContentPacks.PROPERTY, layer00.toString());
            System.setProperty(BuiltinDefaultPacks.ENABLED_PROPERTY, "true");
            BuiltinDefaultPacks.setCacheDirectoryForTests(temp.resolve("cache-c1"));
            BuiltinDefaultPacks.Resolution res1 = BuiltinDefaultPacks.resolve(List.of(layer00));
            assertEquals(1, res1.extraRoots().size());
            assertFalse(res1.prependExtraRoots());
            ContentPacks.Loaded loaded1 = ContentPacks.load(List.of(layer00, res1.extraRoots().getFirst()));
            assertTrue(loaded1.units().keySet().containsAll(Set.of("90001", "90002", "90003", "90004")));
            assertEquals(1885, loaded1.units().size());
            String rootName = ContentIdentity.root();
            assertTrue(loaded1.models().keySet().containsAll(Set.of(
                    rootName + "/models/90001.mod", rootName + "/models/90005.mod",
                    rootName + "/models/90006.mod", rootName + "/models/90007.mod")));
        }

        // Case C2: full 12-layer external stack (already includes 90001..90004)
        ContentPacks.resetForTests();
        ContentIdentity.resetForTests();
        String joined = allRoots.stream().map(Path::toString).collect(java.util.stream.Collectors.joining(java.io.File.pathSeparator));
        System.setProperty(ContentPacks.PROPERTY, joined);
        BuiltinDefaultPacks.setCacheDirectoryForTests(temp.resolve("cache-c2"));
        BuiltinDefaultPacks.Resolution res12 = BuiltinDefaultPacks.resolve(allRoots);
        assertTrue(res12.extraRoots().isEmpty());
        ContentPacks.Loaded loaded12 = ContentPacks.load(allRoots);
        assertEquals(1915, loaded12.units().size());
    }

    private static void writeMinimalUnitPack(Path packDir, int unitId, boolean includeCatalogSkel, String prefix) throws IOException {
        Files.createDirectories(packDir);
        String unitJson = "{\"format\":\"combat-unit\",\"version\":1,\"id\":\"test:unit/" + unitId + "\",\"profile\":\"capsulearena:sd-unit/1\",\"numericId\":" + unitId + ",\"definition\":{\"name\":\"Unit" + unitId + "\"}}";
        byte[] unitBytes = unitJson.getBytes(StandardCharsets.UTF_8);
        Files.write(packDir.resolve("unit.cunit.json"), unitBytes);
        StringBuilder entries = new StringBuilder();
        entries.append("{\"id\":\"test:unit/").append(unitId).append("\",\"kind\":\"unit\",\"path\":\"unit.cunit.json\",\"sha256\":\"").append(sha256(unitBytes)).append("\"}");
        if (includeCatalogSkel) {
            String frag = "{\"format\":\"combat-table-fragment\",\"version\":1,\"id\":\"test:tables/base\",\"rows\":[{\"table\":\"world-catalog.json\",\"path\":[],\"key\":null,\"position\":0,\"value\":{\"schemaVersion\":1,\"entries\":[],\"entryCount\":{\"derivedCount\":[\"entries\"]},\"sprites\":{},\"textures\":{}}}]}";
            byte[] fragBytes = frag.getBytes(StandardCharsets.UTF_8);
            Files.write(packDir.resolve("tables.ctable.json"), fragBytes);
            entries.append(",{\"id\":\"test:tables/base\",\"kind\":\"table_fragment\",\"path\":\"tables.ctable.json\",\"sha256\":\"").append(sha256(fragBytes)).append("\"}");
        }
        String packJson = "{\"format\":\"combat-pack\",\"version\":1,\"id\":\"test:" + unitId + "\",\"license\":\"LicenseRef-Test\",\"entries\":[" + entries + "]}";
        Files.writeString(packDir.resolve("pack.json"), packJson, StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
