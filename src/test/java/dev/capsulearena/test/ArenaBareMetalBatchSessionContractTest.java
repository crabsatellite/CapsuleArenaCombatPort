package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

final class ArenaBareMetalBatchSessionContractTest {
    @Test void rawFunnelCaptureCannotOverwriteAuditedAcceptance() throws Exception {
        var producer=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalFunnelTest.java"));
        assertFalse(producer.contains("funnel-phase-client.json"));
        assertFalse(producer.contains("funnel-sword-light-client.json"));
        assertTrue(producer.contains("(ContentIdentity.researchPrefix()+\"status/funnel-phase-latest-raw.json\")"));
    }
    // Pure/static wiring only: the standalone JVM lane deliberately has no
    // Minecraft Packet classes. Actual reset and rendering use the client gate.
    private String source() throws Exception {
        return Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalBatchSession.java"));
    }
    @Test void singleWorldCaseUsesTheSameSessionRouteAsMultipleCases() throws Exception {
        String source = source();
        assertTrue(source.contains("return !REQUESTED.isEmpty()"));
        assertTrue(source.contains("spec.startsWith(\"runtime_input_\")"));
        assertTrue(source.contains("spec.startsWith(\"runtime_render_\")"));
        assertTrue(source.contains("spec.equals(\"runtime_render_unit10001_beam_no_flicker\") ? List.of(spec) : List.of()"));
        String wrapper = Files.readString(Path.of("scripts/run_client_smoke.ps1"));
        assertTrue(wrapper.contains("^(runtime_input_|runtime_input_content_|runtime_render_|runtime_network_reaction_journal(_respawn)?$|runtime_render_unit10001_beam_no_flicker$)"));
    }
    @Test void initialWorldFenceAndHotbarSynchronizationAreDeclared() throws Exception {
        String source = source();
        assertTrue(source.indexOf("if (!initialCleanupCompleted)") < source.indexOf("String scenario = REQUESTED.get(scenarioIndex)"));
        assertTrue(source.contains("initialCleanupPassed = passed"));
        assertTrue(source.contains("player.getInventory().selected = 0"));
        assertTrue(source.contains("ClientboundSetCarriedItemPacket(0)"));
        assertTrue(source.contains("client retained a selected weapon/item slot"));
        assertTrue(source.contains("root.addProperty(\"initialCleanupPassed\", initialCleanupPassed)"));
        assertTrue(source.contains("client retained OBS sound resource aliases after entity-removal fence"));
        assertTrue(source.contains("result.remainingObsSoundResourceAliases()"));
    }
    @Test void reactionNetworkCasesDeclareOwnedResetAndStandaloneRoutes() throws Exception {
        var batch=source();var fixture=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaReactionJournalClientTest.java"));
        assertTrue(batch.contains("ArenaReactionJournalClientTest.handles(spec)"));
        assertTrue(batch.contains("ArenaReactionJournalClientTest.cleanup()"));
        assertTrue(fixture.indexOf("g.addTag(ArenaTestFixtures.TAG)")<fixture.indexOf("addFreshEntity(g)"));
        assertTrue(batch.contains("client retained reaction journal actor/cursor after entity removal"));
    }
    @Test void reusedProducerArtifactsAreFrozenPerCaseBeforeReset()throws Exception {
        String source=source();
        int append=source.indexOf("RESULTS.add(new Result(scenario");
        int freeze=source.indexOf("SCENARIO_ARTIFACTS.add(collectScenarioArtifacts(RESULTS.getLast()))",append);
        int reset=source.indexOf("beginReset(minecraft)",append);
        assertTrue(append<freeze&&freeze<reset);
        assertTrue(source.contains("return artifacts.deepCopy()"));
        assertTrue(source.contains("SCENARIO_ARTIFACTS.get(scenarios.size()).deepCopy()"));
        assertTrue(source.contains("SCENARIO_ARTIFACTS.size()!=RESULTS.size()"));
        String writer=source.substring(source.indexOf("private static void writeReceipt()"));
        assertFalse(writer.contains("ArenaCinematicSelectionClientTest.artifacts()"),
                "final harness must not read only the last case's static producer");
    }
    @Test void destructiveWorldResetIsGuardedBeforePersistentMutation() throws Exception {
        String source = source();
        assertTrue(source.contains("worldPath.getFileName().toString().equals(ArenaRuntimeTests.AUTO_WORLD_NAME)"));
        assertTrue(source.indexOf("refusing fixture reset outside the dedicated test world") < source.indexOf("player.stopRiding()"));
        assertTrue(source.contains("Arrays.stream(spec.split(\",\", -1))"));
    }
    @Test void ownedArchiveMustDrainBeforeResetWithoutBlockingRender()throws Exception {
        var source=source();
        int poll=source.indexOf("Integer archiveFailures=ArenaActorPacketClientTrace.finish(failures)");
        int fence=source.indexOf("if(archiveFailures==null)return null",poll);
        int reset=source.indexOf("beginReset(minecraft)",poll);
        assertTrue(poll>=0&&poll<fence&&fence<reset);
        assertTrue(source.contains("if(finishingScenarioFailures!=null)failures=finishingScenarioFailures"));
        var trace=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaActorPacketClientTrace.java"));
        assertTrue(trace.contains("!finishFuture.isDone()||!archive.terminated()"));
        assertFalse(trace.contains("archive.write(bytes)"));
        assertTrue(trace.contains("latencyObservationVersion\",3"));
    }
    @Test void resourcesRetireOnlyAfterClientRemovalAndLiveOwnerFence() throws Exception {
        String source = source();
        String begin = source.substring(source.indexOf("private static void beginReset("),
                source.indexOf("private static String clientRemovalLeak("));
        for (String operation : new String[]{"resetTestRuntimeInstances()", "clearAllTestCaches()",
                "SourceUnitAudio.clearAll()", "SourceCombatItemAudio.clearAll()",
                "ArenaSwordLightRuntime.clearAll()", "SourceObsSoundInstance.clearEntity("})
            assertFalse(begin.contains(operation), "pre-removal reset cannot destroy " + operation);
        assertFalse(begin.contains("ArenaSameAssetFormSoundClientTest.cleanup()"));
        assertFalse(begin.contains("ArenaObsSoundResourceClientTest.cleanup()"));
        assertFalse(begin.contains("ArenaSoundAdmissionClientTest.cleanup()"));
        String reset = source.substring(source.indexOf("private static Integer tickReset("),
                source.indexOf("private static void beginReset("));
        assertTrue(reset.indexOf("!resetFuture.isDone()") < reset.indexOf("clientRemovalLeak(minecraft)"));
        assertTrue(reset.indexOf("resetWaitTicks < 8") < reset.indexOf("clientRemovalLeak(minecraft)"));
        int fence = reset.indexOf("if (!removalLeak.isEmpty())");
        int clear = reset.indexOf("clearRetiredSceneResources()");
        assertTrue(fence >= 0 && reset.indexOf("return null;", fence) < clear);
        assertTrue(reset.contains("if (!resetResourcesCleared)"));
        assertTrue(clear < reset.indexOf("resetResourcesCleared = true"));
        assertTrue(source.contains("resetResourcesCleared = false"));
        String removal = source.substring(source.indexOf("private static String clientRemovalLeak("),
                source.indexOf("private static void clearRetiredSceneResources()"));
        for (String observation : new String[]{"entitiesForRendering()", "SourceLiveUnitModelRegistry.size()",
                "SourceLiveUnitModelRegistry.pendingRetirements()", "SourceLiveUnitModelRegistry.cleanupFailures()",
                "MechVfx.preparedResourceTableCount(entityId)", "SourceObsSoundInstance.trackedResourceCount()"})
            assertTrue(removal.contains(observation), "missing pre-clear retirement observation: " + observation);
    }
}
