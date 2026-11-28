package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceEffectResourceConstructionContractTest {
    @Test void nativeMakeResArrayEffectsAreConstructedHiddenBeforeAttach() throws Exception {
        String initialization = Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceModelSoundInitialization.java"));
        assertTrue(initialization.contains("store.getSourceResources().resources()"));
        assertTrue(initialization.contains("MechVfx.prepareObsEffectResource"));
        assertTrue(initialization.contains("prepareModelSoundDescriptor"));
        String vfx = Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        String preload = vfx.split("public static int prepareObsEffectResource")[1].split("public record LoadedEffectSnapshot")[0];
        assertTrue(preload.contains("setSourceControllerPersistent(true)"));
        assertTrue(preload.contains("setSourceModelParked(true)"));
        assertTrue(preload.contains("setSourceModelResourceOwned(true)"));
        assertTrue(vfx.contains("int existingEffectId = preloaded >= 0 ? preloaded"));
        String events = Files.readString(Path.of("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
        assertTrue(events.contains("store.getSourceResource(obsData, slot)"));
        assertTrue(events.contains("MODEL_OWNER.get(), descriptor.index()"));
        assertTrue(vfx.contains("table.asset().getObsDataStore() == store"),
                "a different action carrier's same numeric index must not alias the visual model's table");
    }
}
