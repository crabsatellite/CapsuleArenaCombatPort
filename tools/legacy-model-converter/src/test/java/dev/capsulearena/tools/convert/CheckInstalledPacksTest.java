package dev.capsulearena.tools.convert;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.HostDataDocument;
import dev.combatcontent.protocol.PackManifest;
import dev.combatcontent.protocol.TableFragmentDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CheckInstalledPacksTest {
    @TempDir Path temporary;

    @Test void acceptsEqualContentWhenProtocolPacksAreRelocated() throws Exception {
        Path server = installation("server", "published");
        Path client = installation("client", "relocated");
        var output = new ByteArrayOutputStream();
        assertEquals(0, verify(server, client, output));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("\"protocolMembersPerSide\":1"));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("\"sharedResourceFilesPerSide\":2"));
    }

    @Test void equalManifestsCannotHideAnAlteredOrMissingMember() throws Exception {
        Path server = installation("server", "published");
        Path client = installation("client", "published");
        Files.writeString(client.resolve("published/input.json"), "{\"test\":2}");
        var output = new ByteArrayOutputStream();
        IOException changed = assertThrows(IOException.class, () -> verify(server, client, output));
        assertTrue(changed.getMessage().contains("digest differs: input.json"));
        Files.delete(client.resolve("published/input.json"));
        assertThrows(IOException.class, () -> verify(server, client, output));
        assertEquals(0, output.size());
    }

    @Test void detectsChangedBytesInTheSeparateSharedResourcePack() throws Exception {
        Path server = installation("server", "published");
        Path client = installation("client", "published");
        Files.writeString(client.resolve("resources/assets/demo/value.txt"), "different");
        IOException failure = assertThrows(IOException.class,
                () -> verify(server, client, new ByteArrayOutputStream()));
        assertTrue(failure.getMessage().contains("shared resource differs: resources/assets/demo/value.txt"));
    }

    @Test void singleCollectionProofIsStableAcrossRelocationAndChangesWithResources() throws Exception {
        Path server = installation("server", "published");
        Path client = installation("client", "relocated");
        String digest = verifySingle(server);
        assertTrue(digest.matches("[0-9a-f]{64}"));
        assertEquals(digest, verifySingle(client));
        Files.writeString(client.resolve("resources/assets/demo/value.txt"), "different");
        assertNotEquals(digest, verifySingle(client));
    }

    @Test void acceptsTheSamePacksAcrossDifferentConfiguredRoots() throws Exception {
        Path server = installation("server", "published");
        Path client = installation("client", "relocated");
        Path clientAssets = Files.createDirectory(temporary.resolve("client-assets"));
        Files.move(client.resolve("resources"), clientAssets.resolve("resources"));
        Files.writeString(server.resolve("content-identity.json"), "{\"identity\":\"example\"}");
        Files.copy(server.resolve("content-identity.json"), clientAssets.resolve("content-identity.json"));
        var output = new ByteArrayOutputStream();
        assertEquals(0, verify(server.toString(), client + File.pathSeparator + clientAssets, output));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("\"sharedResourceFilesPerSide\":2"));
    }

    @Test void rejectsOppositeResourceLayerOrderAcrossRoots() throws Exception {
        Path content = installation("content", "published");
        Path other = Files.createDirectory(temporary.resolve("overlay"));
        Files.createDirectory(other.resolve("second-layer"));
        Files.copy(content.resolve("resources/pack.mcmeta"), other.resolve("second-layer/pack.mcmeta"));
        String server = content + File.pathSeparator + other;
        String client = other + File.pathSeparator + content;
        IOException failure = assertThrows(IOException.class, () -> verify(server, client, new ByteArrayOutputStream()));
        assertTrue(failure.getMessage().contains("shared resource pack order differs at layer 1"));
    }

    @Test void rejectsAResourcePackIdCollisionEvenWhenBothSidesMatch() throws Exception {
        Path content = installation("content", "published");
        Path other = Files.createDirectory(temporary.resolve("overlay"));
        Files.createDirectory(other.resolve("Resources"));
        Files.copy(content.resolve("resources/pack.mcmeta"), other.resolve("Resources/pack.mcmeta"));
        String roots = content + File.pathSeparator + other;
        IOException failure = assertThrows(IOException.class, () -> verify(roots, roots, new ByteArrayOutputStream()));
        assertTrue(failure.getMessage().contains("Duplicate shared resource pack ID: resources"));
    }

    @Test void rejectsTheSameEngineMediaInTwoProtocolRoots() throws Exception {
        Path primary = mediaCollection("primary", "{\"clip\":\"example:clip\",\"rig\":\"example:rig\",\"layout\":\"example:layout\"}");
        Path supplemental = mediaCollection("supplemental", "{\"source\":\"example:source\"}");
        assertTrue(verifySingle(primary).matches("[0-9a-f]{64}"));
        assertTrue(verifySingle(supplemental).matches("[0-9a-f]{64}"));
        String roots = primary + File.pathSeparator + supplemental;
        var output = new ByteArrayOutputStream();
        IOException failure = assertThrows(IOException.class, () -> verify(roots, roots, output));
        assertTrue(failure.getMessage().contains("duplicate engine media: demo/animations/one.ani"));
        assertEquals(0, output.size());
    }

    @Test void verifiesThatMatchingCollectionsCanCombineTheirTableFragments() throws Exception {
        String skeleton = "{\"forms\":[]}";
        Path primary = tableCollection("primary", skeleton, 0, "basic");
        Path compatible = tableCollection("compatible", skeleton, 1, "alternate");
        Path conflictingSkeleton = tableCollection("skeleton", "{\"forms\":[],\"timers\":[]}", 1, "alternate");
        Path conflictingRow = tableCollection("position", skeleton, 0, "alternate");
        for (Path extension : List.of(compatible, conflictingSkeleton, conflictingRow)) {
            assertTrue(verifySingle(extension).matches("[0-9a-f]{64}"));
        }
        var output = new ByteArrayOutputStream();
        String valid = primary + File.pathSeparator + compatible;
        assertEquals(0, verify(valid, valid, output));
        for (Path extension : List.of(conflictingSkeleton, conflictingRow)) {
            output.reset();
            String invalid = primary + File.pathSeparator + extension;
            IOException failure = assertThrows(IOException.class, () -> verify(invalid, invalid, output));
            assertTrue(failure.getMessage().contains("Protocol tables cannot be combined: conflicting table"));
            assertEquals(0, output.size());
        }
    }

    private Path tableCollection(String name, String skeleton, long position, String form) throws IOException {
        Path root = Files.createDirectory(temporary.resolve(name));
        Path protocol = Files.createDirectory(root.resolve("tables"));
        var fragment = new TableFragmentDocument(new ContentId("example:tables/" + name), List.of(
                new TableFragmentDocument.Row("forms.json", List.of(), null, 0, JsonParser.parseString(skeleton)),
                new TableFragmentDocument.Row("forms.json", List.of("forms"), null, position, new JsonPrimitive(form))));
        byte[] bytes = fragment.encode();
        var member = new PackManifest.Entry(fragment.id(), "table_fragment", "forms.ctable.json", FolderPack.sha256(bytes));
        var manifest = new PackManifest(new ContentId("example:collection/" + name), "CC0-1.0", List.of(member));
        Files.write(protocol.resolve("forms.ctable.json"), bytes);
        Files.write(protocol.resolve("pack.json"), manifest.encode());
        return root;
    }

    private static int verify(Path server, Path client, ByteArrayOutputStream output) throws IOException {
        return verify(server.toString(), client.toString(), output);
    }

    private static int verify(String server, String client, ByteArrayOutputStream output) throws IOException {
        return ModelConverterCli.run(new String[]{"--verify-play-packs", server, client},
                new PrintStream(output, false, StandardCharsets.UTF_8));
    }

    private static String verifySingle(Path root) throws IOException {
        var output = new ByteArrayOutputStream();
        assertEquals(0, ModelConverterCli.run(new String[]{"--verify-play-packs", root.toString()},
                new PrintStream(output, false, StandardCharsets.UTF_8)));
        return JsonParser.parseString(output.toString(StandardCharsets.UTF_8)).getAsJsonObject()
                .get("bundleSha256").getAsString();
    }

    private Path installation(String name, String folder) throws IOException {
        Path root = Files.createDirectory(temporary.resolve(name));
        Path protocol = Files.createDirectory(root.resolve(folder));
        byte[] input = "{\"test\":1}".getBytes(StandardCharsets.UTF_8);
        Files.write(protocol.resolve("input.json"), input);
        var member = new PackManifest.Entry(new ContentId("example:fixture/input"), "host_data",
                "input.json", FolderPack.sha256(input));
        var manifest = new PackManifest(new ContentId("example:fixture/collection"), "CC0-1.0", List.of(member));
        Files.write(protocol.resolve("pack.json"), manifest.encode());
        Files.createDirectories(root.resolve("resources/assets/demo"));
        Files.writeString(root.resolve("resources/pack.mcmeta"), "{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}");
        Files.writeString(root.resolve("resources/assets/demo/value.txt"), "shared");
        return root;
    }

    private Path mediaCollection(String name, String fields) throws IOException {
        Path root = Files.createDirectory(temporary.resolve(name));
        Path protocol = Files.createDirectory(root.resolve("assets"));
        var mappings = JsonParser.parseString("{\"demo/animations/one.ani\":" + fields + "}").getAsJsonObject();
        var index = new HostDataDocument(new ContentId("example:media/" + name), "capsulearena:media-index/1", mappings);
        byte[] bytes = index.encode();
        var member = new PackManifest.Entry(index.id(), "media_index", "media-index.json", FolderPack.sha256(bytes));
        var manifest = new PackManifest(new ContentId("example:collection/" + name), "CC0-1.0", List.of(member));
        Files.write(protocol.resolve("media-index.json"), bytes);
        Files.write(protocol.resolve("pack.json"), manifest.encode());
        return root;
    }
}
