package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** A raw identity gate, deliberately not a render/pixel-parity test. */
class UnitBodyLineageContractTest {
    @Test void originalCurrentTypeThreeFormsNeverUseAwakeningNamedBody() throws Exception {
        var root=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"unit-body-lineage.json")))).getAsJsonObject();
        assertTrue(root.get("passed").getAsBoolean());var count=root.getAsJsonObject("counts");
        assertEquals(1072,count.get("currentLiteralBodies").getAsInt());assertEquals(39,count.get("legacyBodies").getAsInt());
        assertEquals(25,count.get("legacyNonliteralCurrentBodies").getAsInt());
        assertEquals(5,count.get("semanticLegacyBodyRecoveries").getAsInt());
        assertEquals(20,count.get("historicalLiteralBodyRecoveries").getAsInt());
        assertEquals(0,count.get("historicalLiteralBodyMismatches").getAsInt());
        assertEquals(5,count.get("historicalLiteralBodyUnavailable").getAsInt());
        assertEquals(35,count.get("legacyExtractedCarrierByteMatches").getAsInt());
        assertEquals(4,count.get("historicalBankBodies").getAsInt());
        assertEquals(4,root.getAsJsonArray("historicalBankUnits").size());
        var oldPair=root.getAsJsonObject("historicalPair");
        assertEquals("3173",oldPair.getAsJsonArray("bodyModels").get(0).getAsString());
        assertEquals("3177",oldPair.getAsJsonArray("bodyModels").get(1).getAsString());
        assertEquals(515,oldPair.getAsJsonArray("sourceBodyRows").get(0).getAsJsonObject().get("modelOffset").getAsInt());
        var pair=root.getAsJsonObject("showcase");assertEquals(24011,pair.get("source").getAsInt());
        assertEquals(24012,pair.get("target").getAsInt());assertEquals("3173",pair.getAsJsonArray("bodyModels").get(0).getAsString());
        assertEquals("3177",pair.getAsJsonArray("bodyModels").get(1).getAsString());
        String shots=Files.readString(Path.of("src/main/java/dev/capsulearena/showcase/ArenaShowcaseShots.java"));
        String transform=shots.substring(shots.indexOf("static List<Scene> transform()"),shots.indexOf("// ---------------------------------------------------------------- special attacks"));
        assertTrue(transform.contains("\"24011\""));assertFalse(transform.contains("\"12027\""));
        for(String cue:new String[]{"t == 25","t, 70","t >= 100 && t < 140","t == 150","t == 165","t >= 190 && t < 230","t >= 250"})
            assertTrue(transform.contains(cue),"original promo cue changed: "+cue);
    }
}
