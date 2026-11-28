package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceTagInputStateTest {
    @Test void countStopsPresentationClockButZeroInitialCountDoesNotInventCooldown(){
        var initial=SourceTagSwitchRuntime.initial(new SourceTagSwitchRuntime.Carrier(1,5,0,0));
        assertTrue(SourceTagView.deckComplete(initial,100));
        var consumed=SourceTagSwitchRuntime.consume(initial,100);assertFalse(SourceTagView.deckComplete(consumed,1000));
        var available=SourceTagSwitchRuntime.consume(SourceTagSwitchRuntime.initial(new SourceTagSwitchRuntime.Carrier(2,5,0,0)),100);
        assertFalse(SourceTagView.deckComplete(available,103));assertTrue(SourceTagView.deckComplete(available,104));
        assertFalse(SourceTagView.deckComplete(null,100));
    }
    @Test void tabReleaseNotPressOrRepeatOwnsModalAndLowestFourSlotWins(){
        var input=new SourceTagInputState();input.toggleKey(true,false,true);assertFalse(input.modal());
        input.toggleKey(false,false,true);assertFalse(input.modal());input.toggleKey(false,true,true);assertTrue(input.modal());
        assertFalse(input.slot(5));assertTrue(input.slot(4));assertTrue(input.slot(3));assertTrue(input.slot(1));
        assertEquals(1,input.consumeSelection());assertFalse(input.modal());assertEquals(-1,input.consumeSelection());
        input.toggleKey(false,true,true);assertFalse(input.modal()); // unmatched/duplicate release
        input.toggleKey(true,false,true);input.toggleKey(false,true,true);input.slot(4);
        assertEquals(4,input.consumeSelection());assertFalse(input.modal()); // item path, never fifth sortie
    }
    @Test void toggleCancelEligibilityAndOwnershipResetNeverFabricateAnEdge(){
        var input=new SourceTagInputState();input.toggleKey(true,false,true);input.toggleKey(false,true,true);
        input.toggleKey(true,false,true);input.toggleKey(false,true,true);assertFalse(input.modal());
        input.toggleKey(true,false,true);input.clear();input.toggleKey(false,true,true);assertFalse(input.modal());
        input.toggleKey(true,false,true);input.toggleKey(false,true,false);assertFalse(input.modal());
        assertFalse(input.slot(0));
    }
    @Test void boundedViewPreservesDuplicatesAndRefusesDeadCurrentCoolOrResults(){
        var id=UUID.randomUUID();var banks=List.of(new SourceTagView.Bank(10001,100,500),new SourceTagView.Bank(10001,222,500),new SourceTagView.Bank(10005,0,500));
        var v=new SourceTagView(id,id,id,0,1,0,3,true,0,true,270001,true,banks);
        assertTrue(v.selectable(1));assertFalse(v.selectable(0));assertFalse(v.selectable(2));assertFalse(v.selectable(4));
        assertFalse(new SourceTagView(id,id,id,0,1,0,3,false,34,true,270001,false,banks).selectable(1));
        assertFalse(new SourceTagView(id,id,id,0,2,0,3,true,0,true,270001,true,banks).selectable(1));
        assertThrows(IllegalArgumentException.class,()->new SourceTagView(id,id,id,0,1,0,3,true,0,true,0,true,List.of()));
    }
}
