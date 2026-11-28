package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceCombatItemAudioContractTest {
    @Test void sourceClassIsCItemAndNativeByFilenameAllocatesFreshId() throws Exception {
        var audit = com.google.gson.JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"combat-item-audio.json")))).getAsJsonObject();
        assertEquals("CItem", audit.get("actualClassOwner").getAsString());
        assertEquals(43, audit.getAsJsonArray("soundProfiles").size());
        assertEquals(1000, audit.getAsJsonObject("producer").get("nearRaw").getAsInt());
        assertEquals(2000, audit.getAsJsonObject("producer").get("farRaw").getAsInt());
        assertTrue(audit.getAsJsonObject("producer").get("byFilenameFreshIdEverySuccessfulLoad").getAsBoolean());
    }
    @Test void activationIsAfterReleaseAndUsesSharedSourcePoolNotVanillaBlockCenter() throws Exception {
        String entity = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String enter = entity.split("public boolean tryUseSourceCombatItem\\(SourceCombatItemMode mode\\)")[1].split("private LivingEntity sourceCombatItemTarget")[0];
        assertFalse(enter.contains("playSourceCombatItemSound(profile)"));
        String release = entity.split("private void applySourceCombatItemAtRelease\\(\\)")[1].split("private void applySourceLeaderRoleSwap")[0];
        assertTrue(release.indexOf("playSourceCombatItemSound(profile)") > release.indexOf("applySourceCombatItemWarp(target)"));
        String sound = entity.split("private void playSourceCombatItemSound")[1].split("private void tickSourceCombatItemStatus")[0];
        assertFalse(sound.contains("level().playSound(")); assertTrue(sound.contains("level().getGameTime(), position()"));
        String client = Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceCombatItemAudio.java"));
        assertTrue(client.contains("payload.sequence()")); assertTrue(client.contains("SourceObsSoundInstance.playOwnedResource"));
        assertFalse(client.contains("Thread.sleep")); assertFalse(client.contains("dueNanos"));
    }
    @Test void twoSameFilenameActivationsAndModelResourcesUseOneIndependentIdSpace() {
        var resources = new SourceSoundResources();
        var first = resources.loadOwned(1, "activation:1", 0x187, "sdrs\\0198.zsd");
        var next = resources.loadOwned(1, "activation:2", 0x187, "sdrs\\0198.zsd");
        assertNotEquals(first.identity().allocationId(), next.identity().allocationId());
        resources.releaseModels(1, identity -> fail("by-filename resources are not model children"));
        assertEquals(2, resources.size());
    }
}
