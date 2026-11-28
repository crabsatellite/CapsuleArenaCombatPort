package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ActorProtocolTest {
    @TempDir Path temporary;
    private Path example(){return Path.of("examples/actor-training");}
    @Test void authoredActorWeaponPackLinksAndRoundTripsImmutableInputs()throws Exception {
        var pack=FolderPack.load(example());var actor=pack.actors().get(new ContentId("example:training_actor"));
        assertNotNull(actor);assertEquals(actor,ActorDocument.decode(actor.encode()));assertEquals(420,actor.maximumHealth());
        assertEquals(1.1f,actor.motion().runBlocksPerStep());assertEquals(new ContentId("example:training_blaster"),actor.weapons().get("primary"));
        assertTrue(pack.models().isEmpty());assertTrue(pack.animations().isEmpty());
        assertThrows(UnsupportedOperationException.class,()->actor.weapons().clear());assertThrows(UnsupportedOperationException.class,()->pack.actors().clear());
    }
    @Test void missingWeaponAndHashDriftRefuseTheWholeFolder()throws Exception {
        var actor=ActorDocument.decode(Files.readAllBytes(example().resolve("training.cactor.json")));
        var bytes=actor.encode();Files.write(temporary.resolve("actor.json"),bytes);
        Files.write(temporary.resolve("pack.json"),new PackManifest(new ContentId("example:test"),"LicenseRef-Private-Original-Example",List.of(new PackManifest.Entry(actor.id(),"actor","actor.json",FolderPack.sha256(bytes)))).encode());
        assertThrows(IllegalArgumentException.class,()->FolderPack.load(temporary));
        Files.writeString(temporary.resolve("actor.json"),"{}",StandardCharsets.UTF_8);assertThrows(java.io.IOException.class,()->FolderPack.load(temporary));
    }
    @Test void unknownFieldsTypesDomainsAndDuplicateNamesAreNotDefaulted()throws Exception {
        var text=Files.readString(example().resolve("training.cactor.json"));
        for(var pair:new String[][]{{"\"version\": 1","\"version\": 2"},{"\"attack\": 73","\"attack\": -1"},
                {"\"maximumHealth\": 420","\"maximumHealth\": 0"},{"\"secondsPerStep\": 0.05","\"secondsPerStep\": 0"},
                {"\"runBlocksPerStep\": 1.1","\"runBlocksPerStep\": \"1.1\""},{"\"animationRate\": 1","\"animationRate\": 0"},
                {"\"attack\": 73","\"attack\": 73, \"attack\": 1"},{"\"defense\": 41","\"defense\": 41, \"native_model\": \"ignored\""}}){
            assertTrue(text.contains(pair[0]));assertThrows(IllegalArgumentException.class,()->ActorDocument.decode(text.replace(pair[0],pair[1]).getBytes(StandardCharsets.UTF_8)));
        }
        var doc=ActorDocument.decode(text.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class,()->new ActorDocument(doc.id(),Float.NaN,1,1,doc.motion(),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new ActorDocument.Motion(.05,1,1,1,1,1,Float.POSITIVE_INFINITY,1));
    }
}
