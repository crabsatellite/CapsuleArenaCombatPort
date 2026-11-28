package dev.capsulearena.combat;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeleeActionIdentityTest {
    @Test void distinctNamesSharingAFileAreNotTheSameRawAction() {
        var catalog=SourceModelActionCatalog.loadPackagedUnitModel("1954");
        var second=catalog.action("atk03_stay02");var third=catalog.action("atk03_stay03");
        assertEquals("10993",second.animation());assertEquals(second.animation(),third.animation());
        assertEquals(19,second.rawIndex());assertEquals(20,third.rawIndex());
        assertFalse(AttackFSM.sameRawAction(second.profile(),third.profile()));
        assertTrue(AttackFSM.sameRawAction(second.profile(),second.profile()));
    }
    @Test void genuineSameActionControlOneKeepsItsIndexRegardlessOfSuppliedControlMetadata() {
        // Synthetic selector control; actual BF27B0 compares raw indices,not
        // the external Profile container or an ANI file object. This does not
        // authorize replacing an immutable live Common event program.
        var previous=new SourceActionTiming.Profile("model","same","ani",List.of());
        var requested=new SourceActionTiming.Profile("model","same","ani",List.of(new SourceActionTiming.Control(1,0,12,1)));
        assertTrue(AttackFSM.sameRawAction(previous,requested));
        assertFalse(AttackFSM.sameRawAction(previous,new SourceActionTiming.Profile("other","same","ani",List.of())));
        assertFalse(AttackFSM.sameRawAction(previous,new SourceActionTiming.Profile("model","other","ani",List.of())));
        assertFalse(AttackFSM.sameRawAction(previous,new SourceActionTiming.Profile("model","same","other",List.of())));
        assertFalse(AttackFSM.sameRawAction(previous,null));assertFalse(AttackFSM.sameRawAction(null,requested));
    }
}
