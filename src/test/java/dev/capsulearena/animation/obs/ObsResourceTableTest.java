package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ObsResourceTableTest {
    @Test void ordinaryActionsShareOccurrencesButNotGlobalReservations() {
        var b = new ObsResourceTable.Builder();
        String p = "sdrs\\0039.zsd";
        b.addAction("Global_Script", List.of(p), List.of(ObsDataStore.RES_TYPE_SOUND));
        b.addAction("attack", List.of(p), List.of(ObsDataStore.RES_TYPE_SOUND));
        b.addAction("hurt", List.of(p), List.of(ObsDataStore.RES_TYPE_SOUND));
        var t = b.build();
        assertEquals(2, t.resources().size());
        assertNotEquals(t.resolve("Global_Script", 0), t.resolve("attack", 0));
        assertEquals(t.resolve("attack", 0), t.resolve("hurt", 0));
    }

    @Test void duplicateDescriptorsAreDistinctAndLocalIndicesCanReferToDifferentSounds() {
        var b = new ObsResourceTable.Builder();
        String a = "sdrs\\0003.zsd", c = "sdrs\\0020.zsd";
        b.addAction("first", List.of(a, a), List.of(ObsDataStore.RES_TYPE_SOUND, ObsDataStore.RES_TYPE_SOUND));
        b.addAction("second", List.of(c, a, a), List.of(ObsDataStore.RES_TYPE_SOUND,
                ObsDataStore.RES_TYPE_SOUND, ObsDataStore.RES_TYPE_SOUND));
        var t = b.build();
        assertNotEquals(t.resolve("first", 0), t.resolve("first", 1));
        assertNotEquals(t.resolve("first", 0), t.resolve("second", 0));
        assertEquals(t.resolve("first", 0), t.resolve("second", 1));
        assertEquals(t.resolve("first", 1), t.resolve("second", 2));
        assertNull(t.resolve("second", -1));
        assertNull(t.resolve("unknown", 0));
    }

    @Test void literalPathsAndTypesAreRetained() {
        var b = new ObsResourceTable.Builder();
        b.addAction("first", List.of("sdrs\\0003.zsd", "Sdrs\\0003.zsd", "Fxrs\\0003.zfx"),
                List.of(ObsDataStore.RES_TYPE_SOUND, ObsDataStore.RES_TYPE_SOUND, ObsDataStore.RES_TYPE_EFFECT));
        var t = b.build();
        assertEquals(3, t.resources().size());
        assertFalse(t.resolve("first", 2).isSound());
        assertNotEquals(t.resolve("first", 0), t.resolve("first", 1));
    }

    @Test void unit15017SameResourceIsSharedAcrossOrdinaryAttackActions() throws Exception {
        var store = ObsDataStore.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2215.mod"))));
        var attack = store.getAnimation("atk02_stay");
        var sound = attack.getEventsAtFrame(10).stream().filter(e -> e.resolvedType() == AnimEventType.SOUND)
                .findFirst().orElseThrow();
        var resource = store.getSourceResource(attack, sound.resourceSlotIndex());
        assertNotNull(resource);
        assertTrue(resource.isSound());
        assertEquals("sdrs\\0153.zsd", resource.path());
        for (var group : attack.getEvents().values()) for (var event : group) {
            if (event.resolvedType() == AnimEventType.SOUND)
                assertEquals(resource, store.getSourceResource(attack, event.resourceSlotIndex()));
        }
        assertTrue(store.getAnimations().values().stream().filter(a -> !a.isGlobalScript() && a != attack)
                .anyMatch(a -> java.util.stream.IntStream.range(0, a.getResourceTable().size())
                        .anyMatch(i -> resource.equals(store.getSourceResource(a, i)))));
    }
}
