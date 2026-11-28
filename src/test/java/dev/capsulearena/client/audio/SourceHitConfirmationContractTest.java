package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SourceHitConfirmationContractTest {
    private final Path root = Path.of("").toAbsolutePath();
    @Test void literalCurrentSourceIsLocalContactAndPanNotHalfSecondDelay() throws Exception {
        var audit = JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"hit-confirmation-sound.json")))).getAsJsonObject();
        assertEquals(6, audit.getAsJsonArray("verifiedSpans").size());
        assertEquals(2, audit.getAsJsonObject("producer").get("gain").getAsFloat());
        assertEquals(.5f, audit.getAsJsonObject("producer").get("pan").getAsFloat());
        assertEquals(0, audit.getAsJsonObject("producer").get("delaySeconds").getAsInt());
        assertEquals(4, audit.getAsJsonObject("pool").get("sampleCount").getAsInt());
        assertTrue(audit.getAsJsonObject("pool").get("separateFromSound3D").getAsBoolean());
    }
    @Test void firingHasNoWeaponTableSoundFallbackAndConfirmationUsesAdmittedLocalContact() throws Exception {
        String entity = Files.readString(root.resolve("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String release = entity.split("private void playSourceWeaponSound\\(@Nullable WeaponSlot slot, @Nullable String token\\)")[1]
                .split("private void recordSourceWeaponSound")[0];
        assertFalse(release.contains("playSound(")); assertTrue(release.contains("recordSourceWeaponSound(soundId)"));
        assertTrue(entity.contains("presentationOwner.publishSourceHitConfirmationSound(target, sourceSlot, itemWeapon,soundCaller,contactKey)"));
        assertTrue(entity.contains("PacketDistributor.sendToPlayer(pilot"));
        String client = Files.readString(root.resolve("src/main/java/dev/capsulearena/client/audio/SourceHitConfirmationSoundInstance.java"));
        assertTrue(client.contains("owner.getUUID().equals(contact.ownerUuid())"));
        assertTrue(client.contains("relative = true; attenuation = Attenuation.NONE"));
        assertFalse(client.contains("dueNanos")); assertFalse(client.contains("Thread.sleep"));
        assertFalse(client.contains("SourceSoundPool<"), "the four 2D voices cannot enter the unrelated Sound3D pool");
    }
}
