package dev.capsulearena.battle;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceGridSelectionRuntimeTest {
    @Test void orderedNativeRejectsAndUnsignedReductionAreLiteral(){
        var c=new SourceGridSelectionRuntime.Carrier(3,0);
        assertEquals(0x8af,SourceGridSelectionRuntime.reject(c,true,1001,3,0,1,100,102));
        assertEquals(0x8ae,SourceGridSelectionRuntime.reject(c,false,1001,3,0,1,100,102));
        assertEquals(0x8aa,SourceGridSelectionRuntime.reject(new SourceGridSelectionRuntime.Carrier(0,0),false,0,3,0,1,100,102));
        assertEquals(0x8a9,SourceGridSelectionRuntime.reject(c,false,0,2,0,2,100,102));
        assertEquals(0x8b0,SourceGridSelectionRuntime.reject(c,false,0,3,0,1,100,101));
        assertEquals(0,SourceGridSelectionRuntime.reject(c,false,0,3,0,1,100,102));
        assertEquals(1,SourceGridSelectionRuntime.requiredElapsedSeconds(new SourceGridSelectionRuntime.Carrier(3,1)));
        assertEquals(0,SourceGridSelectionRuntime.requiredElapsedSeconds(new SourceGridSelectionRuntime.Carrier(3,2)));
        assertEquals(4294967295L,SourceGridSelectionRuntime.requiredElapsedSeconds(new SourceGridSelectionRuntime.Carrier(3,3)));
        assertEquals(0x8b0,SourceGridSelectionRuntime.reject(new SourceGridSelectionRuntime.Carrier(3,3),false,0,3,0,1,100,103));
        assertThrows(IllegalArgumentException.class,()->new SourceGridSelectionRuntime.Carrier(11,0));
    }
}
