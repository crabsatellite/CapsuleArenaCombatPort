package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ObsSoundMappingContractTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void crossedObsEventsAreNotRescheduledByWallClock() throws IOException {
        for (String path : new String[]{"animation/obs/ObsEventProcessor.java",
                "client/renderer/ArenaProjectileRenderer.java"}) {
            String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/" + path));
            assertFalse(source.contains("dueNanos"), "native OBS Update dispatches crossed events now");
            assertFalse(source.contains("PendingSound"));
            assertFalse(source.contains("PendingActorSound"));
            assertTrue(source.contains("SourceObsSoundInstance.SourceEvent"),
                    "actual channel must retain its source event identity before audio-thread start");
        }
        var schedule = com.google.gson.JsonParser.parseString(Files.readString(
                ROOT.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"obs-sound-slot.json")))).getAsJsonObject()
                .getAsJsonObject("namedObsSchedules");
        assertEquals(20, schedule.getAsJsonObject("45038").getAsJsonArray("events")
                .get(0).getAsJsonObject().get("sourceFrame").getAsInt());
        assertEquals(20, schedule.getAsJsonObject("28783").getAsJsonArray("events")
                .get(0).getAsJsonObject().get("sourceFrame").getAsInt());
    }

    @Test
    void destroyableBlockSoundProfileCannotLeakIntoMechOrActorObs() throws IOException {
        var audit = com.google.gson.JsonParser.parseString(Files.readString(
                ROOT.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"obs-sound-slot.json")))).getAsJsonObject()
                .getAsJsonObject("rejectedBlockProfileJoin");
        assertEquals("CDestroyableBlock", audit.get("consumerOwner").getAsString());
        assertEquals("Ravage Building03", audit.getAsJsonObject("rejectedCounterexample")
                .get("actualRecordName").getAsString());
        assertEquals(0, audit.get("unitDefinitionLeakCount").getAsInt());
        for (String path : new String[]{"animation/obs/ObsEventProcessor.java",
                "client/renderer/ArenaProjectileRenderer.java"}) {
            assertFalse(Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/" + path))
                    .contains("getSourceSoundNearRaw"), "OBS cannot inherit unrelated block bounds");
        }
        try (var paths = Files.list(ROOT.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".json")).toList()) {
                assertFalse(com.google.gson.JsonParser.parseString(Files.readString(path))
                        .getAsJsonObject().has("audio"), "unattributed audio profile in " + path);
            }
        }
    }

    @Test
    void obsSoundHandlerUsesGeneratedSoundTable() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));

        assertTrue(source.contains("soundEventIdFromPath"));
        assertTrue(source.contains("(ContentIdentity.root()+\".sfx.\""));
        assertTrue(source.contains("ModSounds.SOURCE_SOUNDS"));
        assertTrue(source.contains("SourceObsSoundInstance.play"));
        String audio = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/audio/SourceObsSoundInstance.java"));
        assertTrue(audio.contains("SoundSource.NEUTRAL"));
        assertTrue(audio.contains("MIN_RAW = 1000.0f, MAX_RAW = 3000.0f"),
                "OBS default bounds must retain the native registered Sound3D slot values");
        assertTrue(source.contains("event.resourceSlotIndex()"),
                "native ThisEvent case 0xB indexes the per-action sound resource through paramX");
    }
}
