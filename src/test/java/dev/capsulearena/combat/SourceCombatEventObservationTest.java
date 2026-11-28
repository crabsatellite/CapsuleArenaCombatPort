package dev.capsulearena.combat;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCombatEventObservationTest {
    @Test void defaultAndClosedObserverAreInert(){
        var id=UUID.randomUUID();var rows=new ArrayList<SourceCombatEventObservation.Event>();
        assertFalse(SourceCombatEventObservation.watches(id));
        var observation=SourceCombatEventObservation.observe(rows::add);observation.watch(id);
        SourceCombatEventObservation.entity("server","contact",id,null,null,1,1,1,Map.of("hp",10));
        assertEquals(1,rows.size());observation.close();
        SourceCombatEventObservation.entity("server","contact",id,null,null,2,2,2,Map.of());
        assertEquals(1,rows.size());assertFalse(SourceCombatEventObservation.watches(id));
    }
    @Test void observerFailureCannotChangeOrBlockAnotherObserver(){
        var id=UUID.randomUUID();var rows=new ArrayList<SourceCombatEventObservation.Event>();
        try(var broken=SourceCombatEventObservation.observe(row->{throw new IllegalStateException("diagnostic failure");});
            var good=SourceCombatEventObservation.observe(rows::add)){
            broken.watch(id);good.watch(id);
            assertDoesNotThrow(()->SourceCombatEventObservation.entity("client","apply",id,null,null,1,2,0,Map.of()));
            assertEquals(1,broken.failures());assertEquals(1,rows.size());assertEquals(0,good.failures());
        }
    }
    @Test void selectedResourceUsesObjectIdentityNotReusedNumericId(){
        var first=new Object();var reused=new Object();var rows=new ArrayList<SourceCombatEventObservation.Event>();
        try(var observation=SourceCombatEventObservation.observe(rows::add)){
            observation.watchEffect(7,first);
            assertTrue(SourceCombatEventObservation.watchesEffect(7,first));
            assertFalse(SourceCombatEventObservation.watchesEffect(7,reused));
            SourceCombatEventObservation.effect("draw",7,reused,1,Map.of());assertTrue(rows.isEmpty());
            SourceCombatEventObservation.effect("draw",7,first,1,Map.of());assertEquals(1,rows.size());
        }
        assertFalse(SourceCombatEventObservation.watchesEffect(7,first));
    }
    @Test void observerAssertionCannotEscapeIntoGameplay(){
        var id=UUID.randomUUID();
        try(var observer=SourceCombatEventObservation.observe(row->{throw new AssertionError("diagnostic assertion");})){
            observer.watch(id);
            assertDoesNotThrow(()->SourceCombatEventObservation.entity("server","move",id,null,null,1,2,3,Map.of()));
            assertEquals(1,observer.failures());
        }
    }
    @Test void valuesAreSnapshottedAndUnknownRemainsNull(){
        var id=UUID.randomUUID();var rows=new ArrayList<SourceCombatEventObservation.Event>();
        var values=new LinkedHashMap<String,Object>();values.put("unknown",null);values.put("frame",0);
        try(var observation=SourceCombatEventObservation.observe(rows::add)){
            observation.watch(id);SourceCombatEventObservation.entity("client","query",id,null,null,1,2,0,values);
            values.put("frame",99);assertEquals(0,rows.getFirst().values().get("frame"));
            assertTrue(rows.getFirst().values().containsKey("unknown"));assertNull(rows.getFirst().values().get("unknown"));
            assertThrows(UnsupportedOperationException.class,()->rows.getFirst().values().put("frame",1));
        }
    }
}
