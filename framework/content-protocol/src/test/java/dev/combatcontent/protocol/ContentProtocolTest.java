package dev.combatcontent.protocol;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class ContentProtocolTest {
    @TempDir Path temporary;
    private static byte[] example() throws IOException {
        try (var stream = ContentProtocolTest.class.getResourceAsStream("/original-probe.cmodel.json")) {
            return Objects.requireNonNull(stream).readAllBytes();
        }
    }
    private static byte[] modified(Consumer<JsonObject> mutation) throws IOException {
        var root = JsonParser.parseString(new String(example(),StandardCharsets.UTF_8)).getAsJsonObject();
        mutation.accept(root); return ProtocolJson.encode(root);
    }
    private static PackManifest manifest(byte[] model) {
        return new PackManifest(new ContentId("example:training"),"LicenseRef-Private-Original-Example",
                List.of(new PackManifest.Entry(new ContentId("example:probe"),"model","models/probe.cmodel.json",FolderPack.sha256(model))));
    }
    private void install(byte[] model, PackManifest manifest) throws IOException {
        Files.createDirectories(temporary.resolve("models"));
        Files.write(temporary.resolve("models/probe.cmodel.json"),model);
        Files.write(temporary.resolve("pack.json"),manifest.encode());
    }

    @Test void originalHierarchySocketsGeometryAndFloat32RoundTrip() throws Exception {
        var model = ModelCodec.decode(example());
        assertEquals(new ContentId("example:probe"),model.id());
        assertEquals("hull",model.nodes().get(2).parent());
        assertEquals("emitter",model.sockets().getFirst().node());
        assertEquals(List.of(0,1,2),model.meshes().getFirst().indices());
        assertEquals(model,ModelCodec.decode(ModelCodec.encode(model)));
        byte[] special = modified(root -> {
            var vertex = root.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("vertices").get(0).getAsJsonArray();
            vertex.set(0,new JsonPrimitive(-0.0f)); vertex.set(1,new JsonPrimitive(Float.MIN_VALUE));
        });
        var precise = ModelCodec.decode(ModelCodec.encode(ModelCodec.decode(special)));
        assertEquals(Float.floatToRawIntBits(-0.0f),Float.floatToRawIntBits(precise.meshes().getFirst().vertices().getFirst().position().get(0)));
        assertEquals(Float.MIN_VALUE,precise.meshes().getFirst().vertices().getFirst().position().get(1));
        assertThrows(UnsupportedOperationException.class,() -> model.nodes().getFirst().localMatrix().set(0,9f));
    }

    @Test void rejectsAmbiguousVersionFeaturesJsonAndTextWithoutFallback() throws Exception {
        var mutations = List.<Consumer<JsonObject>>of(
                root -> root.addProperty("format","unknown-model"),
                root -> root.addProperty("version",2),
                root -> root.addProperty("version",1.5),
                root -> root.addProperty("version","1"),
                root -> root.addProperty("unrecognizedFlag",1),
                root -> root.remove("sockets"),
                root -> root.add("requiredFeatures",new JsonArray()),
                root -> root.getAsJsonArray("requiredFeatures").add("unknown_feature"));
        for (var mutation : mutations) assertThrows(IllegalArgumentException.class,() -> ModelCodec.decode(modified(mutation)));
        String good = new String(example(),StandardCharsets.UTF_8);
        for (String bad : List.of(good.replace("\"version\": 1","\"version\": 1, \"version\": 1"),good+"{}",good.replace("\"version\": 1","\"version\": NaN")))
            assertThrows(IllegalArgumentException.class,() -> ModelCodec.decode(bad.getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,() -> ModelCodec.decode(new byte[]{(byte)0xc3,0x28}));
        assertThrows(IllegalArgumentException.class,() -> ModelCodec.decode(new byte[ProtocolJson.MAX_DOCUMENT_BYTES+1]));
        String manifest=new String(manifest(example()).encode(),StandardCharsets.UTF_8);
        for(String license:List.of("illegal\nnewline","illegal\\'escape","illegal\\xescape"))
            assertThrows(IllegalArgumentException.class,()->PackManifest.decode(manifest.replace("LicenseRef-Private-Original-Example",license).getBytes(StandardCharsets.UTF_8)));
    }

    @Test void validatesWholeHierarchyMaterialAndMeshBindingsRatherThanOnlyFileExistence() throws Exception {
        var mutations = List.<Consumer<JsonObject>>of(
                root -> root.getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("parent","emitter"),
                root -> root.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("parent","missing"),
                root -> root.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("id","root"),
                root -> root.getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("localMatrix").set(0,new JsonPrimitive(0)),
                root -> root.getAsJsonArray("nodes").get(1).getAsJsonObject().getAsJsonArray("localMatrix").set(3,new JsonPrimitive(1)),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().addProperty("node","missing"),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().addProperty("material","missing"),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("indices").set(0,new JsonPrimitive(4)),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("indices").add(0),
                root -> root.getAsJsonArray("sockets").get(0).getAsJsonObject().addProperty("node","missing"),
                root -> root.getAsJsonArray("materials").get(0).getAsJsonObject().addProperty("alphaMode","magic"),
                root -> root.getAsJsonArray("materials").get(0).getAsJsonObject().getAsJsonArray("color").set(0,new JsonPrimitive(2)),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("vertices").get(0).getAsJsonArray().set(0,new JsonPrimitive(1e100)),
                root -> root.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("vertices").get(0).getAsJsonArray().set(5,new JsonPrimitive(0)));
        for (int i=0;i<mutations.size();i++) {
            byte[] bytes = modified(mutations.get(i));
            assertThrows(IllegalArgumentException.class,() -> ModelCodec.decode(bytes),"invalid model case "+i);
        }
    }

    @Test void externalFolderPackLoadsOnlyDeclaredHashedContentAndRejectsTampering() throws Exception {
        byte[] bytes = example(); var manifest = manifest(bytes); install(bytes,manifest);
        var loaded = FolderPack.load(temporary);
        assertEquals(manifest,loaded.manifest()); assertEquals(1,loaded.models().size());
        assertEquals(ModelCodec.decode(bytes),loaded.models().get(new ContentId("example:probe")));
        assertEquals(manifest,PackManifest.decode(manifest.encode()));
        assertThrows(UnsupportedOperationException.class,() -> loaded.models().clear());
        Files.writeString(temporary.resolve("models/probe.cmodel.json"),"{}");
        assertThrows(IOException.class,() -> FolderPack.load(temporary));
        byte[] wrong = modified(root -> root.addProperty("id","example:different"));
        install(wrong,manifest(wrong));
        assertThrows(IOException.class,() -> FolderPack.load(temporary));
        byte[] texture = modified(root -> root.getAsJsonArray("materials").get(0).getAsJsonObject().addProperty("texture","example:paint"));
        assertNotNull(ModelCodec.decode(texture).materials().getFirst().texture(),"structural references still roundtrip");
        install(texture,manifest(texture));
        assertThrows(IOException.class,() -> FolderPack.load(temporary),"unresolved texture references must never become a partial pack or fallback");
    }

    @Test void manifestRejectsPathTraversalUrlsDuplicateIdentityAndUnimplementedKinds() throws Exception {
        String hash = FolderPack.sha256(example());
        for (String path : List.of("../outside.json","models/../outside.json","/absolute.json","C:/private.json",
                "models\\probe.json","https://example.org/model.json","models//probe.json","Models/probe.json","./probe.json",
                "models/con.json","models/prn","models/com1.json","models/lpt9/data.json","models/probe.json."))
            assertThrows(IllegalArgumentException.class,() -> new PackManifest.Entry(new ContentId("example:model"),"model",path,hash));
        var entry = manifest(example()).entries().getFirst();
        assertThrows(IllegalArgumentException.class,() -> new PackManifest(new ContentId("example:pack"),"test",List.of(entry,entry)));
        assertThrows(IllegalArgumentException.class,() -> new PackManifest.Entry(entry.id(),"native_script",entry.path(),hash));
        assertThrows(IllegalArgumentException.class,() -> new PackManifest.Entry(entry.id(),"model",entry.path(),"not-a-hash"));
        for (String id : List.of("plain","example:../private","example:a/../../b","EXAMPLE:model"))
            assertThrows(IllegalArgumentException.class,() -> new ContentId(id));
    }

    @Test void folderLoaderDoesNotFallbackToOtherFilesOrWorkingDirectory() throws Exception {
        byte[] bytes = example(); install(bytes,manifest(bytes));
        Files.delete(temporary.resolve("models/probe.cmodel.json"));
        Files.write(temporary.resolve("probe.cmodel.json"),bytes);
        assertThrows(IOException.class,() -> FolderPack.load(temporary));
        Files.delete(temporary.resolve("pack.json"));
        assertThrows(IOException.class,() -> FolderPack.load(temporary));
    }
}
