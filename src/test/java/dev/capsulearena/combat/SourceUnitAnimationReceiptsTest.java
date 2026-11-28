package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitAnimationReceiptsTest {
    private SourceUnitAnimationReceipts<Integer> empty() {
        return new SourceUnitAnimationReceipts<>(List.of(),List.of(),value->value);
    }
    @Test void normalReceiptsPrecedePreviousReplacementsWithoutHandleDeduplication() {
        var q=new SourceUnitAnimationReceipts<>(List.of(90),List.of(7,7),value->value);
        assertEquals(List.of(1,7,7,7),q.begin(List.of(1,7)));
        assertTrue(q.deferred().isEmpty());assertEquals(1,q.updates());
        q.afterControllers(List.of(8,9));
        assertEquals(List.of(1,7,7,7),q.current());
        assertEquals(List.of(2,8,9),q.begin(List.of(2)));
    }
    @Test void currentControllerReplacementsAreInvisibleUntilTheNextUpdate() {
        var q=empty();assertEquals(List.of(1),q.begin(List.of(1)));
        q.afterControllers(List.of(2));assertEquals(List.of(1),q.current());
        assertEquals(List.of(2),q.begin(List.of()));q.afterControllers(List.of());
        assertTrue(q.begin(List.of()).isEmpty());
    }
    @Test void modelQueuesAreCopiedNotDrainedAndRetainedStaleQueuesAreNotSilentlyEmptied() {
        var q=empty();var normal=new ArrayList<>(List.of(1));var ended=new ArrayList<>(List.of(2));
        assertEquals(List.of(1),q.begin(normal));q.afterControllers(ended);
        assertEquals(List.of(1),normal);assertEquals(List.of(2),ended);
        // BF28F0 can leave the same +304/+310 lists intact while inactive.
        assertEquals(List.of(1,2),q.begin(normal));q.afterControllers(ended);
        assertEquals(List.of(1,2),q.begin(normal));
    }
    @Test void independentReceiptPayloadsUseTheExplicitDeepCopierAtBothBoundaries() {
        var q=new SourceUnitAnimationReceipts<List<Integer>>(List.of(),List.of(),ArrayList::new);
        var messages=new ArrayList<>(List.of(1));var raw=new ArrayList<>(List.<Integer>of(2));
        q.begin(List.of(messages));messages.add(9);assertEquals(List.of(1),q.current().getFirst());
        q.afterControllers(List.of(raw));raw.add(9);
        var saved=q.deferred().getFirst();q.begin(List.of());saved.add(8);
        assertEquals(List.of(2),q.current().getFirst(),"current and saved carriers must not alias their message payload");
    }
    @Test void controllerPhaseMustCloseBeforeAnotherAssemblyAndItsListsAreImmutable() {
        var q=empty();assertThrows(IllegalStateException.class,()->q.afterControllers(List.of()));
        var receipts=q.begin(List.of(1));assertThrows(UnsupportedOperationException.class,()->receipts.add(2));
        assertThrows(IllegalStateException.class,()->q.begin(List.of()));
        q.afterControllers(List.of());assertFalse(q.open());
        assertThrows(IllegalStateException.class,()->q.afterControllers(List.of()));
    }
    @Test void failedPayloadCopyCannotPartiallyConsumeTheDeferredQueueOrOpenAnUpdate() {
        boolean[] fail={false};
        var q=new SourceUnitAnimationReceipts<>(List.<Integer>of(),List.of(3),value->{
            if(fail[0])throw new IllegalArgumentException("copy");return value;
        });
        fail[0]=true;assertThrows(IllegalArgumentException.class,()->q.begin(List.of(1)));
        assertFalse(q.open());assertEquals(0,q.updates());assertEquals(List.of(3),q.deferred());
        fail[0]=false;assertEquals(List.of(1,3),q.begin(List.of(1)));
        fail[0]=true;assertThrows(IllegalArgumentException.class,()->q.afterControllers(List.of(2)));
        assertTrue(q.open());assertEquals(List.of(1,3),q.current());
    }
}
