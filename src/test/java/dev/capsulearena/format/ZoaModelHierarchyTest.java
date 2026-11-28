package dev.capsulearena.format;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ZoaModelHierarchyTest {
    private static final Path MODELS = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models"));

    @Test
    void unit10001SerializedParentsMatchEveryCurrentNativeNode() throws Exception {
        // Captured with current zoa_graphics.dll CNode::GetParentNode, not
        // geometric inference or the previous parser's all-root header field.
        int[] nativeParents = {-1,-1,1,2,3,4,5,5,7,7,7,4,11,12,13,14,13,13,17,
                12,19,12,11,4,23,24,25,26,26,28,26,30,25,24,24,23,3,36,36,
                36,36,2,1,42,43,44,45,46,45,48,48,44,43,42,53,54,55,56,
                55,58,58,54,53,-1,-1};
        var model = ZoaModParser.parse(Files.readAllBytes(MODELS.resolve("0209.mod")), "0209.mod");
        assertEquals(nativeParents.length, model.getBones().size());
        for (int index = 0; index < nativeParents.length; index++) {
            assertEquals(nativeParents[index], model.getBones().get(index).getParentId(),
                    model.getBones().get(index).getName());
        }
        assertEquals("BR", model.getBones().get(model.getBones().get(29).getParentId()).getName());
    }

    @Test
    void everyPackagedModelHasAnAcyclicLiteralHierarchy() throws Exception {
        var errors = new java.util.ArrayList<String>();
        try (var paths = Files.walk(MODELS)) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".mod")).toList()) {
                ZoaModFile model;
                try {
                    model = ZoaModParser.parse(Files.readAllBytes(path), path.getFileName().toString());
                } catch (IllegalArgumentException error) {
                    errors.add(path.getFileName() + ": " + error.getMessage());
                    continue;
                }
                for (ZoaBone bone : model.getBones()) {
                    var visited = new java.util.HashSet<Integer>();
                    int cursor = bone.getIndex();
                    while (cursor >= 0) {
                        assertTrue(cursor < model.getBones().size(),
                                path + ": missing serialized node " + cursor
                                        + ", parsed=" + model.getBones().size());
                        assertTrue(visited.add(cursor), path + ": hierarchy cycle at " + cursor);
                        cursor = model.getBones().get(cursor).getParentId();
                    }
                }
            }
        }
        assertTrue(errors.isEmpty(), String.join("\n", errors));
    }

    @Test
    void allNativeVariantFixturesMatchTheParsedHierarchy() throws Exception {
        var audit = com.google.gson.JsonParser.parseString(Files.readString(
                Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-hierarchy-native.json")))).getAsJsonObject();
        for (var element : audit.getAsJsonArray("fixtures")) {
            var fixture = element.getAsJsonObject();
            String id = fixture.get("modelId").getAsString();
            byte[] bytes = Files.readAllBytes(MODELS.resolve(id + ".mod"));
            assertEquals(fixture.get("modelSha256").getAsString(), java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)));
            var model = ZoaModParser.parse(bytes, id + ".mod");
            var parents = fixture.getAsJsonArray("parents");
            assertEquals(parents.size(), model.getBones().size(), id + " native node count");
            for (int i = 0; i < parents.size(); i++) {
                assertEquals(parents.get(i).getAsInt(), model.getBones().get(i).getParentId(),
                        id + ": " + model.getBones().get(i).getName());
            }
        }
    }
}
