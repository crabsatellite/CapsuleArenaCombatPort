package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceAttackRandomTest {
    @Test
    void reproducesVisualCRuntimeLcgAndFloatScalar() {
        SourceAttackRandom random = new SourceAttackRandom(1);
        SourceAttackRandom.Roll first = random.nextAttackScalar();
        assertEquals(0x0029E2C0, first.seedAfter());
        assertEquals(41, first.rawValue());
        assertEquals(0x3F667AE6, Float.floatToRawIntBits(first.scalar()));

        SourceAttackRandom.Roll second = random.nextAttackScalar();
        assertEquals(0xC823F683, second.seedAfter());
        assertEquals(18_467, second.rawValue());
        assertEquals(0x3F853C17, Float.floatToRawIntBits(second.scalar()));
    }

    @Test
    void x87StyleTruncationKeepsFeatureEight1100PacketAt1264() {
        float maximumScalar = Float.intBitsToFloat(0x3F933333);
        assertEquals(1.149999976158142f, maximumScalar);
        assertEquals(1_264,
                SourceAttackRandom.truncatePacketDamage(1_100, maximumScalar));
    }
}
