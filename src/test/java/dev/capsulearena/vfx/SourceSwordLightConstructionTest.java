package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class SourceSwordLightConstructionTest {
    @Test void nativeTokensPreserveSpacesCaseAndOccurrences() {
        var nodes = SourceSwordLightConstruction.parseNodes(70, "\tA;; B;A\t");
        assertEquals(List.of("A", " B", "A"), nodes);
        var plan = SourceSwordLightConstruction.resolve(70, nodes, Set.of("A", "B")::contains);
        assertTrue(plan.get(0).attachedToModel());
        assertFalse(plan.get(1).attachedToModel());
        assertTrue(plan.get(2).attachedToModel());
        assertNotEquals(plan.get(0).identity(), plan.get(2).identity());
    }
    @Test void signedWidthAndTenSourceControllerSlotsAreExplicit() {
        assertFalse(SourceSwordLightConstruction.enabled(0));
        assertFalse(SourceSwordLightConstruction.enabled(0x8000));
        assertFalse(SourceSwordLightConstruction.enabled(0xffff));
        assertTrue(SourceSwordLightConstruction.enabled(32767));
        assertThrows(IllegalArgumentException.class, () -> SourceSwordLightConstruction.resolve(
                70, java.util.Collections.nCopies(11, "A"), name -> true));
    }
}
