package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceStunResolverTest {
    @Test
    void currentClientUnitGridClassesAreExact() {
        assertEquals(201, SourceStunResolver.resolve(201, 1, false, 1.0f));
        assertEquals(251, SourceStunResolver.resolve(201, 0, false, 1.0f));
        assertEquals(100, SourceStunResolver.resolve(201, 2, false, 1.0f));
        assertEquals(0, SourceStunResolver.resolve(201, 3, false, 1.0f));
    }

    @Test
    void guardIsAnEarlyHalfScaleReturn() {
        assertEquals(100, SourceStunResolver.resolve(201, 0, true, 0.2f));
    }

    @Test
    void dynamicMultiplierRunsAfterTheFirstTruncation() {
        assertEquals(1, SourceStunResolver.resolve(3, 0, false, 0.5f));
    }
}
