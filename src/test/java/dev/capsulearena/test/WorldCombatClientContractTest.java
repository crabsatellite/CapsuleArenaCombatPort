package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Wiring only; gameplay acceptance MUST use the real hidden client. */
final class WorldCombatClientContractTest {
    private String source(String name) throws Exception {
        return Files.readString(Path.of("src/main/java/dev/capsulearena/"+name+".java"));
    }
    @Test void combatActionsCannotUseLethalDamageAmmoOrCancellationShortcuts() throws Exception {
        var s=source("test/ArenaWorldCombatClientTest");
        for(var shortcut:new String[]{".hurt(",".die(",".setHealth(",".consumeAmmo(",".reloadAmmo(",".sourceHit(",".requestIdle(","genericKill()"})
            assertFalse(s.contains(shortcut),"prohibited act shortcut "+shortcut);
        assertTrue(s.contains("ArenaKeyboardFixture.tapSlot"));
        assertTrue(s.contains("capsulearena$injectMouseMotion"));
        assertTrue(s.contains("pressPrimaryAttack(10_000)"));
        assertTrue(s.contains("sample.tick()-partialStart>=85"));
        assertTrue(s.contains("natural-world-destruction-S2C-removal"));
        assertTrue(s.contains("key1-melee-reentry-natural-hit"));
    }
    @Test void queueOwnsBothCasesAndBindsImmutableSemanticReceipts() throws Exception {
        var s=source("test/ArenaBareMetalBatchSession");
        for(var id:new String[]{"FIRE","MELEE","AUDIO","SP","SWEEP","MCA"})
            assertTrue(s.contains("ArenaWorldCombatClientTest."+id));
        assertTrue(s.contains("ArenaWorldCombatClientTest.resetForScenario(scenario)"));
        assertTrue(s.contains("ArenaWorldCombatClientTest.cleanup()"));
        assertTrue(s.contains("ArenaWorldCombatClientTest.artifacts(result.scenario())"));
        assertTrue(source("test/ArenaWorldCombatClientTest").contains("receipt.addProperty(\"fullCombatFeelPassed\",false)"));
    }
    @Test void weaponSelectionMustNotCompareAgainstTheLastActionCarrier() throws Exception {
        var fsm=source("combat/AttackFSM");
        assertTrue(fsm.contains("requested == runtimeBridge.selectedWeaponSlot(owner, activeSlot)"));
        assertFalse(fsm.contains("requested == activeSlot ||"));
        assertTrue(source("entity/UnitEntity").contains("@Override public int selectedWeaponSlot"));
    }
    @Test void audioGateUsesActualChannelsAndSourceOnlyFootsteps() throws Exception {
        var entity=source("entity/UnitEntity");
        assertTrue(entity.contains("protected void playStepSound(BlockPos position"));
        assertFalse(entity.contains("super.playStepSound"));
        var s=source("test/ArenaWorldCombatClientTest");
        assertTrue(s.contains("PlaySoundSourceEvent"));
        assertTrue(s.contains("actualAudioChannelStarts"));
        assertTrue(s.contains("vanillaFootstepChannels"));
        assertTrue(s.contains("EVENT_BUS.unregister(AUDIO_LISTENER)"));
        assertTrue(s.contains("activeOwnedSoundInstancesAfterReset"));
        assertTrue(s.contains("getSoundManager().stop(sound)"));
        assertTrue(s.contains("getSoundManager()::isActive"));
        assertFalse(s.contains("getSoundManager().stopAll"));
    }
    @Test void naturalSpScenarioCannotUseAnAccumulatorOrDamageShortcut() throws Exception {
        var s=source("test/ArenaWorldCombatClientTest");
        assertTrue(s.contains("actual-zero-SP-key4-rejected"));
        assertTrue(s.contains("natural-special-damage-and-camera-complete"));
        assertFalse(s.contains(".setSourceSpForTest("));
        assertFalse(s.contains("sourceSpSystem.restore("));
        assertFalse(s.contains("sourceSpSystem.addUnitSp("));
    }
    @Test void cleanupMustResolveExplicitOwnershipBeforeDiscardAndRefuseForeignArena() throws Exception {
        var fixtures=source("test/ArenaTestFixtures");
        assertTrue(fixtures.contains("entity.getTags().contains(TAG)"));
        assertTrue(fixtures.contains("projectile.getOwner().getTags().contains(TAG)"));
        assertTrue(fixtures.indexOf("requireDedicatedWorld(level);")<fixtures.indexOf("owned.forEach(Entity::discard)"));
        assertTrue(fixtures.indexOf("var ids = owned.stream()")<fixtures.indexOf("owned.forEach(Entity::discard)"));
        var batch=source("test/ArenaBareMetalBatchSession");
        assertTrue(batch.contains("unowned combat entity preserved; refusing ambiguous arena"));
        assertTrue(batch.contains("removedFixtureIds.contains(entity.getId())"));
        var network=source("network/ArenaNetwork");
        assertTrue(network.contains("ArenaTestFixtures.owns(previous)"));
        assertFalse(network.contains("stale.forEach(Entity::discard)"));
        assertFalse(network.contains("previous.discard()"));
        assertTrue(network.contains("fixtureLevel instanceof net.minecraft.server.level.ServerLevel"));
        assertTrue(source("entity/ArenaProjectileEntity").contains("addTag(dev.capsulearena.test.ArenaTestFixtures.TAG)"));
    }
}
