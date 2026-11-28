package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** original client 0x00A70000 math.random: r = (rand()%32767)/32767.0, then r, floor(r*u)+1, floor(r*(u-l+1))+l. */
class SourceScriptVmMathRandomTest {
    @Test void noArgumentsReturnsTheFraction() {
        assertEquals(0.0, SourceSpecialCameraScriptVm.luaMathRandom(0, List.of()));
        assertEquals(0.0, SourceSpecialCameraScriptVm.luaMathRandom(32767, List.of())); // 32767 % 32767
        assertEquals((double) (16383 / 32767f), SourceSpecialCameraScriptVm.luaMathRandom(16383, List.of()));
    }

    @Test void theDivisionAndMultiplicationRoundToTwentyFourBits() {
        // Residue 17969 over 93: 53-bit arithmetic floors to 50, 24-bit to 51.
        assertEquals(52.0, SourceSpecialCameraScriptVm.luaMathRandom(17969, List.of(93.0)));
    }

    @Test void oneAndTwoArgumentsScaleTheSameFractionWithTruncatedBounds() {
        assertEquals(1.0, SourceSpecialCameraScriptVm.luaMathRandom(0, List.of(6.0)));
        assertEquals(6.0, SourceSpecialCameraScriptVm.luaMathRandom(32766, List.of(6.9)));
        assertEquals(3.0, SourceSpecialCameraScriptVm.luaMathRandom(0, List.of(3.0, 5.0)));
        assertEquals(5.0, SourceSpecialCameraScriptVm.luaMathRandom(32766, List.of(3.0, 5.0)));
        assertThrows(IllegalStateException.class, () -> SourceSpecialCameraScriptVm.luaMathRandom(1, List.of(0.0)));
        assertThrows(IllegalStateException.class, () -> SourceSpecialCameraScriptVm.luaMathRandom(1, List.of(5.0, 3.0)));
        assertThrows(IllegalStateException.class, () -> SourceSpecialCameraScriptVm.luaMathRandom(1, List.of(1.0, 2.0, 3.0)));
    }
}
