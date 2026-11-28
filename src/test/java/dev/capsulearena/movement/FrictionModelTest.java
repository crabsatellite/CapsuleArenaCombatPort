package dev.capsulearena.movement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link FrictionModel} — friction conversion and terrain enum values.
 * Only tests static methods that do not require Minecraft's Vec3 or Level.
 */
class FrictionModelTest {

    private static final float EPSILON = 1e-4f;

    // =========================================================================
    // toMcFriction conversion (sourceFriction^3)
    // =========================================================================

    @Nested
    @DisplayName("toMcFriction conversion")
    class ToMcFrictionTests {

        @Test
        @DisplayName("Normal terrain: 0.9^3 = 0.729")
        void normalFriction() {
            assertEquals(0.729f, FrictionModel.toMcFriction(0.9f), EPSILON);
        }

        @Test
        @DisplayName("Ice terrain: 0.97^3 ~ 0.912673")
        void iceFriction() {
            assertEquals(0.912673f, FrictionModel.toMcFriction(0.97f), EPSILON);
        }

        @Test
        @DisplayName("Space terrain: 0.99^3 ~ 0.970299")
        void spaceFriction() {
            assertEquals(0.970299f, FrictionModel.toMcFriction(0.99f), EPSILON);
        }

        @Test
        @DisplayName("Zero friction yields zero")
        void zeroFriction() {
            assertEquals(0.0f, FrictionModel.toMcFriction(0.0f), EPSILON);
        }

        @Test
        @DisplayName("Full friction (1.0) yields 1.0")
        void fullFriction() {
            assertEquals(1.0f, FrictionModel.toMcFriction(1.0f), EPSILON);
        }

        @Test
        @DisplayName("0.5 cubed = 0.125")
        void halfFriction() {
            assertEquals(0.125f, FrictionModel.toMcFriction(0.5f), EPSILON);
        }
    }

    // =========================================================================
    // TerrainType enum pre-computed values
    // =========================================================================

    @Nested
    @DisplayName("TerrainType enum values")
    class TerrainTypeTests {

        @Test
        @DisplayName("NORMAL sourceFriction = 0.9")
        void normalSource() {
            assertEquals(0.9f, FrictionModel.TerrainType.NORMAL.getSourceFriction(), EPSILON);
        }

        @Test
        @DisplayName("NORMAL mcFriction = 0.729")
        void normalMc() {
            assertEquals(0.729f, FrictionModel.TerrainType.NORMAL.getMcFriction(), EPSILON);
        }

        @Test
        @DisplayName("ICE sourceFriction = 0.97")
        void iceSource() {
            assertEquals(0.97f, FrictionModel.TerrainType.ICE.getSourceFriction(), EPSILON);
        }

        @Test
        @DisplayName("ICE mcFriction ~ 0.912673")
        void iceMc() {
            assertEquals(0.912673f, FrictionModel.TerrainType.ICE.getMcFriction(), EPSILON);
        }

        @Test
        @DisplayName("source low-byte 0x80 friction = 0.99")
        void sourceLowByte80Original() {
            assertEquals(0.99f, FrictionModel.TerrainType.SOURCE_LOW_BYTE_80.getSourceFriction(), EPSILON);
        }

        @Test
        @DisplayName("source low-byte 0x80 MC friction ~ 0.970299")
        void sourceLowByte80Mc() {
            assertEquals(0.970299f, FrictionModel.TerrainType.SOURCE_LOW_BYTE_80.getMcFriction(), EPSILON);
        }

        @Test
        @DisplayName("All three terrain types exist")
        void allTerrainTypes() {
            assertEquals(3, FrictionModel.TerrainType.values().length);
        }

        @Test
        @DisplayName("ICE preserves more velocity than NORMAL")
        void icePreservesMore() {
            assertTrue(FrictionModel.TerrainType.ICE.getMcFriction()
                    > FrictionModel.TerrainType.NORMAL.getMcFriction());
        }

        @Test
        @DisplayName("source low-byte 0x80 preserves more velocity than ICE")
        void sourceLowByte80PreservesMost() {
            assertTrue(FrictionModel.TerrainType.SOURCE_LOW_BYTE_80.getMcFriction()
                    > FrictionModel.TerrainType.ICE.getMcFriction());
        }

        @Test
        @DisplayName("mcFriction equals toMcFriction(sourceFriction) for each type")
        void mcFrictionConsistency() {
            for (FrictionModel.TerrainType t : FrictionModel.TerrainType.values()) {
                float expected = FrictionModel.toMcFriction(t.getSourceFriction());
                assertEquals(expected, t.getMcFriction(), EPSILON,
                        t + " mcFriction should equal toMcFriction(sourceFriction)");
            }
        }
    }
}
