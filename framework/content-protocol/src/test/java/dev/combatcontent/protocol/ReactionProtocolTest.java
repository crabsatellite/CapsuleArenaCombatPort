package dev.combatcontent.protocol;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReactionProtocolTest {
    @Test void externalReactionPackBindsItsActionAndCanonicalTransportPreservesExactBytes()throws Exception{
        var pack=FolderPack.load(Path.of("examples/reaction-clock"));var reaction=pack.reactions().get(new ContentId("example:recovery"));
        assertEquals(reaction,ReactionDocument.decode(reaction.encode()));assertArrayEquals(Files.readAllBytes(Path.of("examples/reaction-clock/recovery.creaction.json")),reaction.encode());
        var canonical=PackInput.canonical(pack);assertEquals(pack,canonical.load());assertEquals(pack.manifest(),PackManifest.decode(pack.manifest().encode()));
        assertThrows(IllegalArgumentException.class,()->reaction.bind(Map.of()));assertThrows(IllegalArgumentException.class,()->new ReactionDocument(reaction.id(),reaction.action(),reaction.pauseSignal(),0,4,1));
        String text=new String(reaction.encode(),StandardCharsets.UTF_8);assertThrows(IllegalArgumentException.class,()->ReactionDocument.decode(text.replace("\"version\": 1","\"version\": 2").getBytes(StandardCharsets.UTF_8)));
    }
}
