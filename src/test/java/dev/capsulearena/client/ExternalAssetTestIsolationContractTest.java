package dev.capsulearena.client;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Wiring guard; only the actual-client log/packaged render proves runtime. */
class ExternalAssetTestIsolationContractTest {
    @Test void silentClientLaneDisablesAllExternalCarriersButNormalPlayersRetainOverrides() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ExternalAssetLoader.java"));
        int guard=source.indexOf("Boolean.getBoolean(\"capsulearena.tests.enabled\")&&Boolean.getBoolean(\"capsulearena.tests.unattended\")");
        assertTrue(guard>=0&&guard<source.indexOf("if (!initialized)"));
        assertTrue(source.indexOf("return null;",guard)<source.indexOf("if (!initialized)"));
        assertTrue(source.contains("externalModelAnimationTextureUnitOverridesDisabled=true"));
        assertTrue(source.contains("return loadFile(MODELS_DIR"));assertTrue(source.contains("return loadFile(ANIMATIONS_DIR"));
        assertTrue(source.contains("return loadFile(TEXTURES_DIR"));
        assertTrue(source.contains("if (root == null) return result"));assertTrue(source.contains("if (root == null) return null"));
    }
}
