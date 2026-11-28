package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponContactStatusTest {
    @Test void slowUsesLiteralRecipientDurationAndVaccineByte() {
        var p = SourceWeaponContactStatus.profile(59001);
        assertTrue(p.supported()); assertEquals(3, p.target()); assertEquals(80, p.durationTicks());
        assertTrue(p.vaccineRemovable());
        var raw = SourceCombatItemRegistry.getStatusProfile(59001);
        assertEquals(-7, raw.moveLevelDelta()); assertEquals(-4, raw.motiveLevelDelta());
        assertEquals(.7f, raw.boostIncreaseRateRaw(), .00001f);
        assertEquals(59001, SourceWeaponContactStatus.admittedVictimStatus(40021, 59001));
    }
    @Test void itemNamespaceCannotAliasOrdinaryStatusProducer() {
        for (int id : new int[]{0, -1, 48000, 48019, 48999})
            assertEquals(0, SourceWeaponContactStatus.admittedVictimStatus(id, 59001));
        assertEquals(59001, SourceWeaponContactStatus.admittedVictimStatus(47999, 59001));
        assertEquals(59001, SourceWeaponContactStatus.admittedVictimStatus(49000, 59001));
    }
    @Test void boostZeroAndSelfProfilesRemainDistinct() {
        assertTrue(SourceWeaponContactStatus.boostZero(59002));
        assertEquals(34, SourceWeaponContactStatus.profile(59002).durationTicks());
        assertEquals(0, SourceWeaponContactStatus.admittedVictimStatus(28894, 59036));
        assertEquals(0, SourceWeaponContactStatus.admittedVictimStatus(45041, 59023));
        assertFalse(SourceWeaponContactStatus.vaccineRemovable(59036));
    }
    @Test void unimplementedFeaturesAndScalarEmptyProfilesAreNotSilentlyConsumed() {
        for (int id : new int[]{59004, 59009, 59038, 99999})
            assertEquals(0, SourceWeaponContactStatus.admittedVictimStatus(40021, id), "status " + id);
        assertTrue(SourceWeaponContactStatus.hurtOverride(59008));
        assertFalse(SourceWeaponContactStatus.hurtOverride(59001));
        assertEquals(59008, SourceWeaponContactStatus.admittedVictimStatus(45259, 59008));
        assertEquals(70, SourceWeaponContactStatus.profile(59008).durationTicks());
    }
    @Test void feature33PullIsAdmittedForItsVictimThoughTheRegistryPredatesIt() {
        // 0x6CD800 drags the struck unit for status 59020 on every weapon carrying it.
        assertEquals(59020, SourceWeaponContactStatus.admittedVictimStatus(45038, 59020));
        assertTrue(SourceWeaponContactStatus.pullsTowardAttacker(59020));
        assertEquals(40, SourceWeaponContactStatus.profile(59020).durationTicks());
        assertFalse(SourceWeaponContactStatus.pullsTowardAttacker(59005));
    }
    @Test void confusedInputAndReloadFaultHaveSeparateLiteralFeatures() {
        assertTrue(SourceWeaponContactStatus.feature(59003,2));
        assertTrue(SourceWeaponContactStatus.feature(59027,2));
        assertEquals(60,SourceWeaponContactStatus.profile(59003).durationTicks());
        assertTrue(SourceWeaponContactStatus.feature(59005,3));
        assertEquals(1,SourceWeaponContactStatus.profile(59005).durationTicks());
        assertFalse(SourceWeaponContactStatus.feature(59003,3));
    }
}
