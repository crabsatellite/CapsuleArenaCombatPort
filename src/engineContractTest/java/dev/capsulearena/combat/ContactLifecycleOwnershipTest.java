package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import dev.capsulearena.test.ArenaContactAudioClientTest;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactLifecycleOwnershipTest {
    boolean owned(String json){return ArenaContactAudioClientTest.isScenarioSoundLifecyclePlay(JsonParser.parseString(json).getAsJsonObject(),3,4);}
    @Test void actualFixtureSourceProducersAreOwnedRegardlessOfSoundName(){
        assertTrue(owned("{\"event\":\"play\",\"sound\":\"arbitrary\",\"sourceEvent\":{\"entityId\":3}}"));
        assertTrue(owned("{\"event\":\"play\",\"sourceEvent\":{\"entityId\":4}}"));
        assertTrue(owned("{\"event\":\"play\",\"sourceEvent\":{\"contact\":{\"ownerId\":3}}}"));
    }
    @Test void hostMusicAndOtherEntitiesRemainUnownedNotSilentlyConvertedToCombat(){
        assertFalse(owned("{\"event\":\"play\",\"sound\":\"minecraft:music.game\",\"producer\":\"host-sound-instance\"}"));
        assertFalse(owned("{\"event\":\"play\",\"sourceEvent\":{\"entityId\":8}}"));
        assertFalse(owned("{\"event\":\"play\",\"sourceEvent\":{\"contact\":{\"ownerId\":8}}}"));
        assertFalse(owned("{\"event\":\"stop\",\"sourceEvent\":{\"entityId\":3}}"));
    }
}
