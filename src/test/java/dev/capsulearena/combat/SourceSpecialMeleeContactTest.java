package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialMeleeContactTest {
    @Test void contactIsSourceSphereNotTwentyBlockWeaponAcquisitionRange() {
        var dimensions = SourceSpecialMeleeContact.dimensions(6);
        assertEquals(1.5,dimensions.forwardBlocks());
        assertEquals(1.5,dimensions.heightBlocks());
        assertEquals(1.25,dimensions.radiusBlocks());
        assertThrows(IllegalArgumentException.class,() -> SourceSpecialMeleeContact.dimensions(0));
    }
}
