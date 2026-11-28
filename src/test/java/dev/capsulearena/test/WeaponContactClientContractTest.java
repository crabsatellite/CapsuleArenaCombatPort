package dev.capsulearena.test;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Static wiring only; requires actual Minecraft input/movement receipt. */
class WeaponContactClientContractTest {
    private String source(String name) throws Exception {
        return Files.readString(Path.of("src/main/java/dev/capsulearena/test/"+name+".java"));
    }
    @Test void contactAndDrivingCannotMutateTheStatusDamageOrVelocity() throws Exception {
        var s=source("ArenaWeaponContactClientTest");
        for(var forbidden:new String[]{".hurt(",".setHealth(",".applySourceProjectileHit(",".setDeltaMovement(",".setSourceSpForTest(",".tickSourceCombatItemStatusForGameTest("})
            assertFalse(s.contains(forbidden),forbidden);
        assertTrue(s.contains("ArenaKeyboardFixture.tapSlot(CONFUSION_SCENARIO.equals(scenario)?1:2)"));
        assertTrue(s.contains("source selected slot/weapon mismatch before attack"));
        assertTrue(s.contains("sample.tick() - walkTick >= 20"));
        assertTrue(s.contains("synthetic-scene-pilot-handoff"));
        assertTrue(s.contains("sample.velocitySquared() > .00001"));
        assertTrue(s.contains("getSoundManager()::isActive"));
        assertFalse(s.contains("stopAll("));
    }
    @Test void queueBindsSemanticArtifactAndResetsBothActors() throws Exception {
        var s=source("ArenaBareMetalBatchSession");
        assertTrue(s.contains("ArenaWeaponContactClientTest.resetForScenario(scenario)"));
        assertTrue(s.contains("ArenaWeaponContactClientTest.cleanup()"));
        assertTrue(s.contains("case ArenaWeaponContactClientTest.SCENARIO"));
        assertTrue(s.contains("ArenaWeaponContactClientTest.artifacts(result.scenario())"));
    }
}
