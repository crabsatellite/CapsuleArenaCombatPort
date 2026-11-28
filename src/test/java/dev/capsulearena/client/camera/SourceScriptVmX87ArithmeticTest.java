package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Scalar Lua arithmetic on the original game thread: x87 precision control at 24 bits (the
 * device is created without D3DCREATE_FPU_PRESERVE), so each FADD/FSUB/FMUL/FDIV result is the
 * exact result rounded once to a 24-bit significand and stored back into a double.
 */
class SourceScriptVmX87ArithmeticTest {
    @Test void basicOperationsRoundTheExactResultToTwentyFourBits() {
        // 0.1 + 0.2 and 0.1 * 3 are exactly 0.30000000000000001665...; the nearest 24-bit value is 0.3f.
        assertEquals((double) 0.3f, SourceSpecialCameraScriptVm.x87Single(0.1, 0.2, '+'));
        assertEquals((double) 0.3f, SourceSpecialCameraScriptVm.x87Single(0.1, 3.0, '*'));
        assertEquals((double) (1f / 3f), SourceSpecialCameraScriptVm.x87Single(1.0, 3.0, '/'));
        assertEquals((double) (2f / 3f), SourceSpecialCameraScriptVm.x87Single(2.0, 3.0, '/'));
        assertEquals(16777216.0, SourceSpecialCameraScriptVm.x87Single(16777215.0, 1.0, '+'));
        // 2^24 + 1 is a tie between 2^24 and 2^24 + 2; ties go to the even significand.
        assertEquals(16777216.0, SourceSpecialCameraScriptVm.x87Single(16777216.0, 1.0, '+'));
        assertEquals(16777220.0, SourceSpecialCameraScriptVm.x87Single(16777218.0, 1.0, '+'));
    }

    @Test void inputsAreNotRoundedBeforeTheOperation() {
        // Rounding 0.1 to a float first would give 0.1f * 10 = 1.0000000149...; the exact product rounds to 1.
        assertEquals(1.0, SourceSpecialCameraScriptVm.x87Single(0.1, 10.0, '*'));
    }

    @Test void theExponentKeepsTheDoubleRange() {
        double big = SourceSpecialCameraScriptVm.x87Single(1e300, 3.0, '*');
        assertTrue(Double.isFinite(big));
        assertEquals(3e300, big, 3e300 * 0x1p-23);
        double small = SourceSpecialCameraScriptVm.x87Single(1e-300, 3.0, '*');
        assertEquals(3e-300, small, 3e-300 * 0x1p-23);
    }

    @Test void zerosAndNonFiniteValuesFollowIeee() {
        assertEquals(Double.doubleToRawLongBits(-0.0),
                Double.doubleToRawLongBits(SourceSpecialCameraScriptVm.x87Single(-0.0, -0.0, '+')));
        assertEquals(Double.doubleToRawLongBits(0.0),
                Double.doubleToRawLongBits(SourceSpecialCameraScriptVm.x87Single(1.0, 1.0, '-')));
        assertEquals(Double.POSITIVE_INFINITY, SourceSpecialCameraScriptVm.x87Single(1.0, 0.0, '/'));
        assertTrue(Double.isNaN(SourceSpecialCameraScriptVm.x87Single(0.0, 0.0, '/')));
    }
}
