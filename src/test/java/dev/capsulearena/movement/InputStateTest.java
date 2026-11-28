package dev.capsulearena.movement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link InputState} — dash direction computation, movement detection,
 * and factory constants.
 */
class InputStateTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final float DEADZONE = 0.1f;

    @Test void sourceDirectionOwnsAllAxesWithoutMinecraftKeyCancellation() {
        float[][] axes = {{0, 0}, {1, 0}, {-1, 0}, {0, -1}, {0, 1},
                          {1, -1}, {-1, -1}, {1, 1}, {-1, 1}};
        for (int direction = 0; direction <= 8; direction++) {
            InputState input = InputState.fromSourceDirection(direction, false, false, false, false, false);
            assertEquals(axes[direction][0], input.forward);
            assertEquals(axes[direction][1], input.strafe);
            assertEquals(direction != 0, input.isMoving());
            assertEquals(direction, input.dashDirection);
        }
    }

    @Test void sourceAxesDoNotDiscardButtonsOrRenormalizeDiagonalInput() {
        InputState input = InputState.fromSourceDirection(8, true, true, true, true, true);
        assertTrue(input.jump && input.boost && input.dash && input.guard && input.jumpEdge);
        assertEquals(-1f, input.forward);
        assertEquals(1f, input.strafe);
        assertThrows(IllegalArgumentException.class,
                () -> InputState.fromSourceDirection(9, false, false, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> InputState.fromSourceDirection(-1, false, false, false, false, false));
    }

    // =========================================================================
    // computeDashDirection
    // =========================================================================

    @Nested
    @DisplayName("computeDashDirection")
    class DashDirectionTests {

        @Test
        @DisplayName("No input -> 0 (none)")
        void noInput() {
            assertEquals(0, InputState.computeDashDirection(0f, 0f, DEADZONE));
        }

        @Test
        @DisplayName("Forward only -> 1")
        void forward() {
            assertEquals(1, InputState.computeDashDirection(1.0f, 0f, DEADZONE));
        }

        @Test
        @DisplayName("Backward only -> 2")
        void backward() {
            assertEquals(2, InputState.computeDashDirection(-1.0f, 0f, DEADZONE));
        }

        @Test
        @DisplayName("Right only -> 3")
        void right() {
            assertEquals(3, InputState.computeDashDirection(0f, 1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Left only -> 4")
        void left() {
            assertEquals(4, InputState.computeDashDirection(0f, -1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Forward+Right -> 5")
        void forwardRight() {
            assertEquals(5, InputState.computeDashDirection(1.0f, 1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Forward+Left -> 7 (native direction table)")
        void forwardLeft() {
            assertEquals(7, InputState.computeDashDirection(1.0f, -1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Backward+Right -> 6 (native direction table)")
        void backwardRight() {
            assertEquals(6, InputState.computeDashDirection(-1.0f, 1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Backward+Left -> 8")
        void backwardLeft() {
            assertEquals(8, InputState.computeDashDirection(-1.0f, -1.0f, DEADZONE));
        }

        @Test
        @DisplayName("Within deadzone returns 0")
        void withinDeadzone() {
            assertEquals(0, InputState.computeDashDirection(0.05f, 0.05f, DEADZONE));
        }
    }

    // =========================================================================
    // isMoving
    // =========================================================================

    @Nested
    @DisplayName("isMoving")
    class IsMovingTests {

        @Test
        @DisplayName("NEUTRAL is not moving")
        void neutralNotMoving() {
            assertFalse(InputState.NEUTRAL.isMoving());
        }

        @Test
        @DisplayName("Forward input is moving")
        void forwardMoving() {
            InputState input = new InputState(1.0f, 0f, false, false, false, false, 0, false);
            assertTrue(input.isMoving());
        }

        @Test
        @DisplayName("Strafe input is moving")
        void strafeMoving() {
            InputState input = new InputState(0f, 1.0f, false, false, false, false, 0, false);
            assertTrue(input.isMoving());
        }

        @Test
        @DisplayName("Values within default deadzone (0.05) are not moving")
        void withinDeadzone() {
            InputState input = new InputState(0.04f, 0.03f, false, false, false, false, 0, false);
            assertFalse(input.isMoving());
        }

        @Test
        @DisplayName("isMoving with custom deadzone")
        void customDeadzone() {
            InputState input = new InputState(0.15f, 0f, false, false, false, false, 0, false);
            assertTrue(input.isMoving(0.1f));
            assertFalse(input.isMoving(0.2f));
        }
    }

    // =========================================================================
    // NEUTRAL factory constant
    // =========================================================================

    @Nested
    @DisplayName("NEUTRAL constant")
    class NeutralTests {

        @Test
        @DisplayName("NEUTRAL has zero axes")
        void zeroAxes() {
            assertEquals(0f, InputState.NEUTRAL.forward);
            assertEquals(0f, InputState.NEUTRAL.strafe);
        }

        @Test
        @DisplayName("NEUTRAL has no buttons pressed")
        void noButtons() {
            assertFalse(InputState.NEUTRAL.jump);
            assertFalse(InputState.NEUTRAL.boost);
            assertFalse(InputState.NEUTRAL.dash);
            assertFalse(InputState.NEUTRAL.guard);
            assertFalse(InputState.NEUTRAL.jumpEdge);
        }

        @Test
        @DisplayName("NEUTRAL dashDirection is 0")
        void noDashDirection() {
            assertEquals(0, InputState.NEUTRAL.dashDirection);
        }

        @Test
        @DisplayName("NEUTRAL is documented as a stable neutral snapshot")
        void neutralSourceUsesStableSnapshotWording() throws IOException {
            String source = Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/InputState.java"));

            assertTrue(source.contains("Neutral input snapshot: no keys pressed, no movement."));
            assertTrue(source.contains("stable InputState"));
            assertFalse(source.contains("default/fallback"));
        }
    }
}
