package dev.capsulearena.client.renderer;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Prevents stale model telemetry from turning a failed unit reload into a false corpus pass. */
class UnitModelTelemetryContractTest {
    @Test void unitChangeClearsPreviousModelBeforeTheNextProductionDraw() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int reset=source.indexOf("if (!def.getUnitId().equals(animState.lastUnitId))");
        int put=source.indexOf("LAST_RENDERED_MODEL.put(entity.getId(), modelLoc)");
        int resolve=source.indexOf("ResourceLocation modelLoc = def.getModelLocation()");
        int clear=source.indexOf("LAST_RENDERED_MODEL.remove(entity.getId())",resolve);
        assertTrue(reset>=0 && resolve>=0 && clear>resolve && put>clear,
                "model telemetry must be cleared before model load and published only after a successful model load");
    }
}
