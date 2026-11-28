package dev.capsulearena.combat;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourcePersistentFeatureBankTest {
    @Test void freshZeroAndUnobservedStateAreDistinct(){
        var cold=SourcePersistentFeatureBank.freshOrdinaryMc();
        var absent=SourcePersistentFeatureBank.unobserved();
        for(int f=1;f<=64;f++){assertEquals(false,cold.query(f));assertNull(absent.query(f));}
        assertEquals(-1L,cold.snapshot().knownMask());assertEquals(0,absent.snapshot().knownMask());
    }
    @Test void knownOrAndUnknownWriterPreservePerBitKnowledge(){
        var bank=SourcePersistentFeatureBank.freshOrdinaryMc();bank.orKnown(12);
        assertEquals(true,bank.query(12));assertEquals(false,bank.query(6));
        bank.invalidate(SourceAmmoConsumption.featureBit(6));
        assertNull(bank.query(6));assertEquals(false,bank.query(5));assertEquals(true,bank.query(12));
        bank.orKnown(6);assertEquals(true,bank.query(6));
        bank.invalidate(-1L);assertEquals(0,bank.snapshot().knownMask());
        bank.orKnown(64);assertEquals(true,bank.query(64));assertNull(bank.query(6));
    }
    @Test void snapshotRestoresUnknownsInsteadOfResettingAnExistingLife(){
        var bank=SourcePersistentFeatureBank.freshOrdinaryMc();bank.orKnown(12);bank.invalidate(1L);
        var restored=SourcePersistentFeatureBank.unobserved();restored.restore(bank.snapshot());
        assertEquals(bank.snapshot(),restored.snapshot());assertNull(restored.query(1));assertEquals(true,restored.query(12));
        assertThrows(IllegalArgumentException.class,()->new SourcePersistentFeatureBank.Snapshot(1,0));
        assertThrows(IllegalArgumentException.class,()->restored.query(0));
        assertThrows(IllegalArgumentException.class,()->restored.orKnown(65));
    }
    @Test void selectedActiveFeaturesDoNotTurnAbsentSourcesIntoObservedZero(){
        assertEquals(false,SourceUnitFeatureRegistry.selectedFeature(List.of(),6));
        assertNull(SourceUnitFeatureRegistry.selectedFeature(List.of(69998),6));
        assertEquals(true,SourceUnitFeatureRegistry.selectedFeature(List.of(69998,70048),6));
        assertNull(SourceUnitFeatureRegistry.selectedFeature(List.of(69998,70048),5));
        assertThrows(IllegalArgumentException.class,()->SourceUnitFeatureRegistry.selectedFeature(List.of(),0));
    }
}
