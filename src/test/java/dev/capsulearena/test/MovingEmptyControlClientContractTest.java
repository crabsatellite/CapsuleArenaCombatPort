package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.format.ZoaModParser;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MovingEmptyControlClientContractTest {
    private static String source(String name) throws Exception {
        return Files.readString(Path.of(
                "src/main/java/dev/capsulearena/test/" + name + ".java"));
    }

    @Test
    void exactEmptyControlMovingActionRetainsItsClockWithoutFactorySideEffects()
            throws Exception {
        String scenario = source("ArenaRangedInitClientTest");
        String batch = source("ArenaBareMetalBatchSession");
        String registry = source("ArenaScenarioTests");

        assertTrue(scenario.contains(
                "runtime_render_ranged_empty_control_moving_release"));
        assertTrue(scenario.contains(
                "SourceActionControlRegistry.get(\"1974\",\"atk03_run_forward\",\"9793\")"));
        assertTrue(scenario.contains(
                "new BareMetalCombatFixturePayload(\"13028\",\"visual_melee_no_target\")"));
        assertTrue(scenario.contains("profile==null||!profile.controls().isEmpty()"));
        assertTrue(scenario.contains("List.of(5,8,11,14)"));
        assertTrue(scenario.contains(
                "!PROJECTILE_IDS.isEmpty()||!RELEASE_SELECTIONS.isEmpty()"));
        assertTrue(scenario.contains("ammoAfter!=ammoBefore"));
        assertTrue(scenario.contains("sourceObsSoundEventCount!=0"));
        assertTrue(scenario.contains(
                "weaponSoundSequenceAfter!=weaponSoundSequenceBefore"));
        assertTrue(scenario.contains(
                "\"sdrs\\\\0160.zsd\".equalsIgnoreCase(weapon.getSourceProfile().soundPath())"));
        assertTrue(scenario.contains(
                "row.add(\"singleActionClock\",gson.toJsonTree(UnitMeshRenderer.singleActionClock(owner)))"));
        assertTrue(scenario.contains("if(!AUDIO.isEmpty())"));
        assertTrue(scenario.contains("Screenshot.takeScreenshot"));
        assertTrue(scenario.contains("clock.renderTick()!=draw.renderTick()"));
        assertTrue(scenario.contains("!\"9793\".equals(clock.animation())"));
        assertTrue(scenario.contains("if(sequence==0)sequence=owner.getCombatActionSequence();"));
        assertTrue(batch.contains(
                "ArenaRangedInitClientTest.resetForScenario(scenario)"));
        assertTrue(batch.contains(
                "ArenaRangedInitClientTest.handles(scenario)"));
        assertTrue(registry.contains(
                "ArenaRangedInitClientTest.EMPTY_CONTROL_SCENARIO"));
    }

    @Test
    void clockProbeNamesTheBoundAnimationRatherThanStandingWeaponToken()
            throws Exception {
        String renderer = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int start = renderer.indexOf("animState.lastSingleActionClock = new SingleActionClockProbe(");
        assertTrue(start >= 0);
        int end = renderer.indexOf(";", start);
        String constructor = renderer.substring(start, end);
        assertTrue(constructor.contains("animState.currentAnimLoc.getPath()"));
        assertFalse(constructor.contains("slot.getAnimationId("));
    }

    @Test
    void rangedFramebufferFixturesDrainBoundedLosslessArchivesBeforeReceipts()
            throws Exception {
        for (String name : java.util.List.of(
                "ArenaRangedInitClientTest",
                "ArenaRangedLayerBoundaryClientTest")) {
            String scenario = source(name);
            assertTrue(scenario.contains("new BoundedFrameArchive<>"));
            assertTrue(scenario.contains("LosslessFastPng.profiledEncoder"));
            assertTrue(scenario.contains("NativeImage::getPixelsRGBA"));
            assertTrue(scenario.contains("\"encoderCpuNanos\""));
            assertTrue(scenario.contains("\"encoderStages\""));
            assertTrue(scenario.contains("archive.submit(image"));
            assertTrue(scenario.contains("archive.finish(()->0)"));
            assertTrue(scenario.contains("archiveDrain!=null"));
            assertTrue(scenario.contains("archive.terminated()"));
            assertTrue(scenario.contains("\"captureProfile\""));
            assertTrue(scenario.contains("\"sha256\",encoded.sha256()"));
            assertTrue(scenario.contains("96L*1024*1024"),
                    "pending images keep the declared 96 MiB byte bound");
            assertFalse(scenario.contains(",32,96L*1024*1024"),
                    "an unrelated image-count cap must not strand half the declared byte budget");
            assertFalse(scenario.contains("image.asByteArray()"));
            assertFalse(scenario.contains("new ZipOutputStream"));
        }
    }

    @Test
    void packaged1974MovingActionHasEffectsButNoObsSound() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/1974.mod")));
        var parsed = ZoaModParser.parse(bytes, "1974");
        var action = ObsDataStore.parse(bytes, parsed.getKudizOffset())
                .getAnimation("atk03_run_forward");
        assertNotNull(action);
        assertEquals(28, action.getTotalEventCount());
        assertEquals(0, action.getEvents().values().stream().flatMap(java.util.List::stream)
                .filter(event -> event.resolvedType() == AnimEventType.SOUND).count());
    }

    @Test void rangedFramesRetainBoundedReadOnlyActualSubmissionAttribution() throws Exception {
        String trace=source("ArenaStreakSubmissionTrace"),fixture=source("ArenaRangedInitClientTest");
        assertTrue(trace.contains("ArenaRangedInitClientTest.handles(scenario)"));
        assertTrue(trace.contains("MAX_RETAINED_DRAWS=48"));
        assertTrue(trace.contains("OBSERVED.clear()"));
        assertTrue(trace.contains("observedByKind"));
        assertTrue(trace.contains("pose.pose().transformPosition(wx,wy,-wz"));
        assertTrue(trace.contains("SourceMeshParticleRenderAdapter.transform(prepared"));
        assertTrue(fixture.contains("row.add(\"streakSubmissions\",ArenaStreakSubmissionTrace.frame())"));
        assertTrue(fixture.contains("row.add(\"streakRetention\",ArenaStreakSubmissionTrace.retention())"));
        assertTrue(fixture.contains("row.addProperty(\"sourceSwordLightPlaying\",owner.isSourceSwordLightPlaying())"));
        assertFalse(trace.contains("setRenderEnabled("));
        assertFalse(trace.contains("geometry.play()"));
        assertFalse(trace.contains("geometry.stop()"));
    }
}
