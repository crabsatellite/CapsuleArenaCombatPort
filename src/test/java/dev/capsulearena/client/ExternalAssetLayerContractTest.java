package dev.capsulearena.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalAssetLayerContractTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void externalAssetsAreAnOverrideLayerBeforePackagedResources() throws IOException {
        String loader = read("src/main/java/dev/capsulearena/client/ExternalAssetLoader.java");
        String models = read("src/main/java/dev/capsulearena/client/model/ArenaModelManager.java");
        String animations = read("src/main/java/dev/capsulearena/client/animation/ArenaAnimationManager.java");

        assertTrue(loader.contains("packaged Minecraft resource layer"));
        assertTrue(models.contains("External assets override generated packaged resources."));
        assertTrue(models.contains("Packaged resource layer."));
        assertTrue(animations.contains("External assets override generated packaged resources."));
        assertTrue(animations.contains("Packaged resource layer."));

        assertFalse(loader.contains("fall back"));
        assertFalse(models.contains("Fall back to resource system"));
        assertFalse(animations.contains("Fall back to resource system"));
    }

    private static String read(String relativePath) throws IOException {
        return Files.readString(ROOT.resolve(relativePath));
    }
}
