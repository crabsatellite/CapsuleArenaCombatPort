package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceParkedModelEffectTest {
    @Test void managerHonoursParkedQueueAndRemovalDestroysTheOwnedParkedResources() throws Exception {
        // Source wiring only. Real effect age/render observations belong to the actual-client gate.
        var effect = Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        assertTrue(effect.contains("if (sourceModelParked) return"));
        assertTrue(effect.contains("return !sourceModelParked && renderEnabled"));
        var manager = Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffectManager.java"));
        assertTrue(manager.contains("if (effect.isSourceModelParked()) continue"));
        var bridge = Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        assertTrue(bridge.contains("parkAttachedEffects(saved, true)"));
        assertTrue(bridge.contains("parkAttachedEffects(restored, false)"));
        assertTrue(bridge.contains("parked.values().forEach(MechVfx::destroySavedModelEffects)"));
        assertTrue(bridge.contains("effect != null && effect.isBoneAttached()"), "detached/world effects are not frozen as model children");
    }
}
