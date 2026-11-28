package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.security.MessageDigest;
import java.util.HexFormat;
import dev.capsulearena.format.ZoaModParser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCombatOriginRuntimeTest {
    @Test
    void unit10001UsesLiteralCommonMaximumYAndLiveScaleNotGeometryExtent() {
        float maximumY = SourceCombatOriginRuntime.sourceModelMaximumYRaw("0209");
        float offset = SourceCombatOriginRuntime.minecraftYOffset(
                "0209", 6.0f, 1.0f, 40.0f);
        System.out.println("unit 10001 source model common maxY raw=" + maximumY
                + " combat origin offset blocks=" + offset);
        assertEquals(16.6677094f, maximumY, 1.0E-5f);
        assertEquals(1.2500782f, offset, 1.0E-5f);
    }

    @Test
    void everySelectedModelUsesItsOwnCommonBoundsWithOriginalCurrentAndStaticHistoricalScopesSeparate() throws Exception {
        Path root = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
        Set<String> models = new LinkedHashSet<>();
        try (var paths = Files.list(root)) {
            for (Path path : paths.filter(value -> value.toString().endsWith(".json")).toList()) {
                var json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                models.add(json.get("model").getAsString());
            }
        }
        assertEquals(1053, models.size());
        var original=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-common-bounds.json")))).getAsJsonObject();
        var historical=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/historical-assets.json")))).getAsJsonObject();
        int currentCount=0;Set<String> historicalModels=new LinkedHashSet<>();
        for (String model : models) {
            if(model.startsWith("tw20120113_")){
                historicalModels.add(model);
                String name=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+model+".mod";
                var payload=historical.getAsJsonArray("assets").asList().stream().map(e->e.getAsJsonObject())
                        .filter(e->name.equals(e.get("path").getAsString())).findFirst().orElseThrow();
                byte[] bytes=Files.readAllBytes(Path.of("content/original",name));
                assertEquals(payload.get("sha256").getAsString(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
                // Qualified static bytes -> actual adapter. Not an executed
                // historical original-CModel oracle and never strip the bank key.
                float expected=ZoaModParser.parse(bytes,model+".mod").getSourceCommonBounds().maxY();
                assertTrue(Float.isFinite(expected));
                assertEquals(expected,SourceCombatOriginRuntime.sourceModelMaximumYRaw(model),model);
                continue;
            }
            currentCount++;
            var row=original.getAsJsonArray("cases").asList().stream().map(e->e.getAsJsonObject()).filter(e->e.get("model").getAsString().equals(model+".mod")).findFirst().orElseThrow();
            float expected=row.getAsJsonArray("commonBounds").get(4).getAsFloat();
            assertEquals(expected,SourceCombatOriginRuntime.sourceModelMaximumYRaw(model),Math.max(.0002f,Math.ulp(expected)*8),model);
        }
        assertEquals(1049,currentCount);
        assertEquals(Set.of("tw20120113_2824","tw20120113_3173","tw20120113_3174","tw20120113_3177"),historicalModels);
    }
}
