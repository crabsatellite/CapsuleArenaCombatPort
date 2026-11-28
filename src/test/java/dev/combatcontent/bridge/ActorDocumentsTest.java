package dev.combatcontent.bridge;

import dev.combatcontent.protocol.*;
import dev.capsulearena.data.ContentActorBindings;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorDocumentsTest {
    private FolderPack pack()throws Exception{return FolderPack.load(Path.of("framework/content-protocol/examples/actor-training"));}
    @Test void independentFileInputResolvesCommonLoadoutBeforeExplicitPrivateBinding()throws Exception {
        var pack=pack();var id=new ContentId("example:training_actor");var definition=ActorDocuments.definition(pack,id);
        assertEquals(12,definition.weapons().get("primary").capacity());assertEquals(73,definition.actor().attack());
        var bound=ContentActorBindings.selected(pack,id,"10058",Map.of(0,"primary"));
        assertEquals(bound,ContentActorBindings.decode(bound.encode()));assertEquals(Map.of(0,"primary"),bound.forms().get("10058").slots());
        assertThrows(UnsupportedOperationException.class,()->bound.forms().clear());
    }
    @Test void malformedHostEnvelopeAndMissingBindingsCannotInventSourceSemantics()throws Exception {
        var pack=pack();var id=new ContentId("example:training_actor");var bound=ContentActorBindings.selected(pack,id,"10058",Map.of(0,"primary"));String text=bound.encode();
        for(var bad:List.of(" "+text,text.replace("\"version\":1","\"version\":1,\"version\":1"),text.replace("\"version\":1","\"version\":2"),text.replace("\"hostForm\":\"10058\"","\"hostForm\":\"10058\",\"ignored\":true")))
            assertThrows(IllegalArgumentException.class,()->ContentActorBindings.decode(bad));
        assertThrows(IllegalArgumentException.class,()->ContentActorBindings.selected(pack,id,"10058",Map.of()));
        assertThrows(IllegalArgumentException.class,()->ContentActorBindings.selected(pack,id,"10058",Map.of(4,"primary")));
        assertThrows(IllegalArgumentException.class,()->ActorDocuments.definition(pack,new ContentId("example:absent")));
        assertEquals(ContentActorBindings.EMPTY,ContentActorBindings.decode(""));
    }
}
