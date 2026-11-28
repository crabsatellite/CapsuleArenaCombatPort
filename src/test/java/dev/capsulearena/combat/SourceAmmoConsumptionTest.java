package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceAmmoConsumptionTest {
    @Test void messagesOneEightDecrementAtContactAndSevenDoesNot() {
        assertEquals(4, SourceAmmoConsumption.afterMessage(5, 5, 1, false));
        assertEquals(4, SourceAmmoConsumption.afterMessage(5, 5, 8, false));
        assertEquals(5, SourceAmmoConsumption.afterMessage(5, 5, 7, false));
        assertEquals(5, SourceAmmoConsumption.afterMessage(5, 5, 1, true));
        assertEquals(0, SourceAmmoConsumption.afterMessage(0, 5, 1, false));
        assertEquals(5, SourceAmmoConsumption.afterMessage(9, 5, 1, false));
    }
    @Test void featureMasksAreOneBasedAndRespectTheExactSelectedSlot() {
        assertEquals(2, SourceAmmoConsumption.featureBit(2));
        for (int slot = 0; slot < 3; slot++) {
            assertTrue(SourceAmmoConsumption.inhibited(SourceAmmoConsumption.featureBit(9 + slot), 0, slot));
            assertFalse(SourceAmmoConsumption.inhibited(SourceAmmoConsumption.featureBit(9 + slot), 0, (slot + 1) % 3));
            assertTrue(SourceAmmoConsumption.inhibited(0, SourceAmmoConsumption.featureBit(4), slot));
        }
        assertFalse(SourceAmmoConsumption.inhibited(0, 0, 1));
    }
    @Test void selectedCurrentSkillProducersAreNotMereReferencesOrUnknownIds() {
        assertEquals(10, SourceUnitFeatureRegistry.feature(70012));
        assertEquals(11, SourceUnitFeatureRegistry.feature(70024));
        assertEquals(0, SourceUnitFeatureRegistry.selectedMask(List.of()));
        assertTrue(SourceAmmoConsumption.inhibited(SourceUnitFeatureRegistry.selectedMask(List.of(70012)), 0, 1));
        assertFalse(SourceAmmoConsumption.inhibited(SourceUnitFeatureRegistry.selectedMask(List.of(70012)), 0, 2));
        assertEquals(0, SourceUnitFeatureRegistry.selectedMask(List.of(69998)));
    }
}
