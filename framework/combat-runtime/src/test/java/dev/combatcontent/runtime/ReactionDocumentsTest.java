package dev.combatcontent.runtime;

import dev.combatcontent.bridge.ReactionDocuments;
import dev.combatcontent.kernel.ReactionTimeline;
import dev.combatcontent.protocol.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReactionDocumentsTest {
    @Test void authoredExternalDefinitionDrivesTheSamePauseAndRecoveryOwner()throws Exception{
        var pack=FolderPack.load(Path.of("../content-protocol/examples/reaction-clock"));var reaction=pack.reactions().get(new ContentId("example:recovery"));var action=pack.actions().get(reaction.action());
        var definition=ReactionDocuments.definition(reaction,action);var c=new ReactionTimeline.Clock<>(definition,true);
        int budget=100;while(c.sample().stage()!=ReactionTimeline.Stage.HELD&&--budget>0)c.advance(false,true);assertTrue(budget>0);assertEquals(2,c.sample().frame());assertEquals(0,c.sample().rate());
        c.advance(true,true);assertEquals(ReactionTimeline.Stage.HELD,c.sample().stage());c.advance(false,true);assertEquals(ReactionTimeline.Stage.GETUP,c.sample().stage());assertEquals(1.25f,c.sample().rate());assertEquals(2,c.sample().frame());
        while(c.sample().stage()!=ReactionTimeline.Stage.DONE&&--budget>0)c.advance(false,true);assertTrue(budget>0);assertEquals(action.terminalFrame(),c.sample().frame());assertTrue(c.statusClock().normalRequested());
        var wrong=new ReactionDocument(reaction.id(),new ContentId("example:absent"),reaction.pauseSignal(),6,4,1.25f);assertThrows(IllegalArgumentException.class,()->ReactionDocuments.definition(wrong,action));
    }
}
