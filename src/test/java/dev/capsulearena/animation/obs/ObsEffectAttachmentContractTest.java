package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.vfx.ArenaEffectManager;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObsEffectAttachmentContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void obsEffectPathsResolveToGeneratedZfxResources() {
        assertEquals((ContentIdentity.root()+"/fxrs/0143.zfx"),
                ArenaEffectManager.effectResourcePathFromObsPath("Fxrs\\0143.zfx"));
        assertEquals((ContentIdentity.root()+"/fxrs/0107.zfx"),
                ArenaEffectManager.effectResourcePathFromObsPath("fxrs/0107"));
    }

    @Test
    void attachEffectHandlerUsesGeneratedZfxAndMechVfxBridge() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
        assertFalse(source.contains("TODO: Resolve ArenaEffect instance from effectPath"));
        assertTrue(source.contains("MechVfx.loadObsEffectDefinition("));
        String bridge = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/MechVfx.java"));
        assertTrue(bridge.contains("getOrLoadEffectDefForModel(asset.getSourceAssetModelKey(),resource.path())"));
        assertTrue(source.contains("MechVfx.attachObsEffect"));
        assertTrue(source.contains("MechVfx.detachObsEffect"));
    }
}
