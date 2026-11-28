package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Wiring only, not a Minecraft delivery acceptance receipt. */
final class DeliveryClientContractTest {
    private String source(String name) throws Exception {
        return Files.readString(Path.of("src/main/java/dev/capsulearena/test/" + name + ".java"));
    }
    @Test void matrixActionsCannotShortcutCombatAndClearlyBoundTheClaims() throws Exception {
        var s = source("ArenaDeliveryClientTest");
        for (var forbidden : new String[]{".hurt(", ".die(", ".sourceHit(", ".reloadAmmo(", ".requestIdle("})
            assertFalse(s.contains(forbidden), forbidden);
        // Persistence arranges a damaged, depleted SAVED actor before input.
        // Act/observe/cleanup must never manufacture that causal shot outcome.
        int arrangeStart=s.indexOf("private static void arrange()"),arrangeEnd=s.indexOf("private static Sample poll()");
        assertTrue(arrangeStart>=0&&arrangeEnd>arrangeStart);
        String outsideArrange=s.substring(0,arrangeStart)+s.substring(arrangeEnd);
        assertFalse(outsideArrange.contains(".setHealth("));assertFalse(outsideArrange.contains(".consumeAmmo("));
        assertFalse(outsideArrange.contains(".setSourceSpForTest("), "no mid-test SP refill or fabricated admission");
        String arrange=s.substring(arrangeStart,arrangeEnd);
        assertEquals(1, arrange.split("\\.setSourceSpForTest\\(", -1).length - 1);
        assertTrue(arrange.contains("if(active.nodeLifecycle())g.setSourceSpForTest(30000);"),
                "full SP is an initial legal fixture only for the natural lifecycle case");
        int persistenceStart=arrange.indexOf("if(active.persistence())"),persistenceEnd=arrange.indexOf("serverTarget = create(");
        assertTrue(persistenceStart>=0&&persistenceEnd>persistenceStart);
        String outsidePersistence=arrange.substring(0,persistenceStart)+arrange.substring(persistenceEnd);
        assertFalse(outsidePersistence.contains(".setHealth("));assertFalse(outsidePersistence.contains(".consumeAmmo("));
        assertTrue(arrange.contains("EntityType.loadEntityRecursive"));assertTrue(s.contains("naturalFireAfterLoad" )||s.contains("worldPersistenceS2CPilotStateObserved"));
        assertTrue(s.contains("ArenaKeyboardFixture.tapSlot(active.slot())"));
        assertTrue(s.contains("KeyMapping.click(mc.options.keyPickItem.getKey())"));
        assertTrue(s.contains("active.rapid() ? 10_000 : 3"));
        assertTrue(s.contains("sniper-unscoped; status-damage-only"));
        assertTrue(s.contains("sample.hitWeapon() == active.weapon()"));
        assertTrue(s.contains("removedIds.stream().anyMatch"));
    }
    @Test void matrixIsPartOfTheSharedQueueAndImmutableArtifactFence() throws Exception {
        var s = source("ArenaBareMetalBatchSession");
        assertTrue(s.contains("ArenaDeliveryClientTest.resetForScenario(scenario)"));
        assertTrue(s.contains("ArenaDeliveryClientTest.cleanup()"));
        assertTrue(s.contains("return ArenaDeliveryClientTest.tick()"));
        assertTrue(s.contains("ArenaDeliveryClientTest.artifacts(result.scenario())"));
        assertTrue(source("ArenaScenarioTests").contains("ArenaDeliveryClientTest.CASES.stream()"));
    }
    @Test void normalFakeFixtureMustNotChangeTheProductionReacquisitionRadius() throws Exception {
        var s = source("ArenaActiveActorClientChecks");
        assertTrue(s.contains("SourceFunnelActorProfile.forWeapon(test.weapon)"));
        assertTrue(s.contains("profile.actorTypeRaw() == 2"));
        assertTrue(s.contains("needsNearTarget ? \"active_main_funnel\" : \"funnel\""));
        assertTrue(s.contains("List.of(CASES.get(3))"));
        assertTrue(s.contains("fixtureDistanceSourceUnits\", 800"));
        assertTrue(s.contains("nativeReacquisitionRadiusSourceUnits\", 1200"));
        var projectile = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/ArenaProjectileEntity.java"));
        assertTrue(projectile.contains("double radius = ArenaCombatSpatialAdapter.toMinecraftRange(1200)"));
        assertTrue(source("ArenaBareMetalBatchSession").contains("case ArenaActiveActorClientChecks.NORMAL_FAKE_SCENARIO"));
    }
}
