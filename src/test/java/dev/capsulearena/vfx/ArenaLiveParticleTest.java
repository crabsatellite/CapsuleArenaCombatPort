package dev.capsulearena.vfx;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ArenaLiveParticle} — reset, normalizedAge, and field defaults.
 */
class ArenaLiveParticleTest {

    private static final float EPSILON = 1e-6f;

    private ArenaLiveParticle particle;

    @BeforeEach
    void setUp() {
        particle = new ArenaLiveParticle();
    }

    // =========================================================================
    // reset
    // =========================================================================

    @Nested
    @DisplayName("reset")
    class ResetTests {

        @Test
        @DisplayName("reset zeroes position")
        void resetPosition() {
            particle.posX = 10f;
            particle.posY = 20f;
            particle.posZ = 30f;
            particle.reset();
            assertEquals(0f, particle.posX, EPSILON);
            assertEquals(0f, particle.posY, EPSILON);
            assertEquals(0f, particle.posZ, EPSILON);
        }

        @Test
        @DisplayName("reset zeroes velocity")
        void resetVelocity() {
            particle.velX = 5f;
            particle.velY = 6f;
            particle.velZ = 7f;
            particle.reset();
            assertEquals(0f, particle.velX, EPSILON);
            assertEquals(0f, particle.velY, EPSILON);
            assertEquals(0f, particle.velZ, EPSILON);
        }

        @Test
        @DisplayName("reset sets color to white (1,1,1,1)")
        void resetColor() {
            particle.colorR = 0.5f;
            particle.colorG = 0.3f;
            particle.colorB = 0.1f;
            particle.colorA = 0.0f;
            particle.reset();
            assertEquals(1f, particle.colorR, EPSILON);
            assertEquals(1f, particle.colorG, EPSILON);
            assertEquals(1f, particle.colorB, EPSILON);
            assertEquals(1f, particle.colorA, EPSILON);
        }

        @Test
        @DisplayName("reset sets size to 1")
        void resetSize() {
            particle.sizeX = 5f;
            particle.sizeY = 5f;
            particle.sizeZ = 5f;
            particle.reset();
            assertEquals(1f, particle.sizeX, EPSILON);
            assertEquals(1f, particle.sizeY, EPSILON);
            assertEquals(1f, particle.sizeZ, EPSILON);
        }

        @Test
        @DisplayName("reset zeroes spin and spinRate")
        void resetSpin() {
            particle.spin = 3.14f;
            particle.spinRate = 1.0f;
            particle.reset();
            assertEquals(0f, particle.spin, EPSILON);
            assertEquals(0f, particle.spinRate, EPSILON);
        }

        @Test
        @DisplayName("reset sets age=0, lifetime=1, alive=false")
        void resetLifetime() {
            particle.age = 5f;
            particle.lifetime = 10f;
            particle.alive = true;
            particle.reset();
            assertEquals(0f, particle.age, EPSILON);
            assertEquals(1f, particle.lifetime, EPSILON);
            assertFalse(particle.alive);
        }
    }

    // =========================================================================
    // normalizedAge
    // =========================================================================

    @Nested
    @DisplayName("normalizedAge")
    class NormalizedAgeTests {

        @Test
        @DisplayName("Just spawned (age=0, lifetime=1) -> 0")
        void justSpawned() {
            particle.age = 0f;
            particle.lifetime = 1f;
            assertEquals(0f, particle.normalizedAge(), EPSILON);
        }

        @Test
        @DisplayName("Half lifetime -> 0.5")
        void halfLifetime() {
            particle.age = 1.5f;
            particle.lifetime = 3.0f;
            assertEquals(0.5f, particle.normalizedAge(), EPSILON);
        }

        @Test
        @DisplayName("At end of lifetime -> 1.0")
        void endOfLifetime() {
            particle.age = 2.0f;
            particle.lifetime = 2.0f;
            assertEquals(1.0f, particle.normalizedAge(), EPSILON);
        }

        @Test
        @DisplayName("Beyond lifetime clamped to 1.0")
        void beyondLifetime() {
            particle.age = 10.0f;
            particle.lifetime = 2.0f;
            assertEquals(1.0f, particle.normalizedAge(), EPSILON);
        }

        @Test
        @DisplayName("Zero lifetime -> 1.0")
        void zeroLifetime() {
            particle.age = 0.5f;
            particle.lifetime = 0f;
            assertEquals(1.0f, particle.normalizedAge(), EPSILON);
        }

        @Test
        @DisplayName("Negative lifetime -> 1.0")
        void negativeLifetime() {
            particle.age = 0.5f;
            particle.lifetime = -1f;
            assertEquals(1.0f, particle.normalizedAge(), EPSILON);
        }
    }
}
