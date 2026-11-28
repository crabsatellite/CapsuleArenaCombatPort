package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SourceSpecialStrikePacketTest {
    @Test
    void samplesTheWeaponDamageWithTheDrawnScalarAndTruncates() {
        float scalar = SourceAttackRandom.scalarFromRaw(41); // the first draw of CRT seed 1
        assertEquals(4951, SourceSpecialStrikePacket.sampled(5500, scalar));
        assertEquals(4950, SourceSpecialStrikePacket.sampled(5500, SourceAttackRandom.scalarFromRaw(0)));
        // 5500 * 1.15f is 6324.99987 exactly, which single precision rounds to 6325 before truncation.
        assertEquals(6325, SourceSpecialStrikePacket.sampled(5500, SourceAttackRandom.scalarFromRaw(32767)));
    }

    @Test
    void featureThirteenMultipliesTheSampledPacketInSinglePrecision() {
        assertEquals(7426, SourceSpecialStrikePacket.awakened(4951, 1.5f));
        assertEquals(6683, SourceSpecialStrikePacket.awakened(4951, 1.35f));
    }

    @Test
    void missileBaseAttenuatesByAcceptedTargetsUpToFour() {
        assertEquals(5500.0f, SourceSpecialStrikePacket.missileBase(5500, 1, false));
        assertEquals(4675.0f, SourceSpecialStrikePacket.missileBase(5500, 2, false));
        assertEquals(3850.0f, SourceSpecialStrikePacket.missileBase(5500, 3, false));
        assertEquals(3025.0f, SourceSpecialStrikePacket.missileBase(5500, 4, false));
        assertEquals(3025.0f, SourceSpecialStrikePacket.missileBase(5500, 12, false));
        // Integer division truncates: 85 * 1001 / 100 = 850.85 -> 850.
        assertEquals(850.0f, SourceSpecialStrikePacket.missileBase(1001, 2, false));
    }

    @Test
    void customFeatureTwelveHoldsTheMissileBaseAtOneTarget() {
        assertEquals(5500.0f, SourceSpecialStrikePacket.missileBase(5500, 3, true));
    }

    @Test
    void missilePacketTruncatesItsOwnScalarTimesTheBase() {
        assertEquals(4951, SourceSpecialStrikePacket.missilePacket(5500.0f, SourceAttackRandom.scalarFromRaw(41)));
        assertEquals(4208, SourceSpecialStrikePacket.missilePacket(4675.0f, SourceAttackRandom.scalarFromRaw(41)));
    }

    @Test
    void rejectsValuesOutsideTheExactSinglePrecisionRange() {
        assertThrows(IllegalArgumentException.class, () -> SourceSpecialStrikePacket.sampled(-1, 1.0f));
        assertThrows(IllegalArgumentException.class, () -> SourceSpecialStrikePacket.sampled(1 << 24, 1.0f));
        assertThrows(IllegalArgumentException.class, () -> SourceSpecialStrikePacket.awakened(10, Float.NaN));
    }
}
