package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceFunnelMotionTest {
    @Test
    void radiusRetainsFractionAndRoundsOnlyAtNativeFloat32Store() {
        assertEquals(0x435dee6b, Float.floatToRawIntBits(
                SourceFunnelMotion.orbitRadiusRaw(123.456f, .98765f)));
        float extent = 6.0f / 7.0f, scale = 50.0f / 13.0f;
        assertEquals(103.29669952392578f, SourceFunnelMotion.orbitRadiusRaw(extent, scale));
        assertNotEquals(extent * scale + 100.0f, SourceFunnelMotion.orbitRadiusRaw(extent, scale));
        assertEquals(50.0f, SourceFunnelMotion.orbitRadiusRaw(-50.0f, 1.0f),
                "the native arithmetic has no extra max(0, product) clamp");
    }

    @Test
    void nativeRadiusKeepsRawUnitsUntilTheGeometryConsumer() {
        assertEquals(143.5f, SourceFunnelMotion.orbitRadiusRaw(7.25f, 6.0f));
        assertEquals(196.0f, SourceFunnelMotion.orbitRadiusRaw(12.0f, 8.0f));
        assertEquals(142.0f, SourceFunnelMotion.orbitRadiusRaw(7.0f, 6.0f));
        assertEquals(100.0f, SourceFunnelMotion.orbitRadiusRaw(0.0f, 6.0f));
    }
}
