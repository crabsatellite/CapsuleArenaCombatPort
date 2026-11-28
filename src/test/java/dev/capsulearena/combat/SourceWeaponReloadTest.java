package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponReloadTest {
    @Test void nativeModesDistinguishPartlySpentVulcanFromRifle() {
        var vulcan = SourceWeaponReload.definition(41005);
        assertEquals(1, vulcan.modeRaw());
        assertEquals(300, vulcan.thresholdRaw());
        var partial = new SourceWeaponReload.State(74, 0);
        for (int tick = 0; tick < 150; tick++)
            partial = vulcan.advance(partial.ammo(), 75, partial.accumulator(), 1);
        assertEquals(new SourceWeaponReload.State(74, 0), partial);
        var empty = new SourceWeaponReload.State(0, 0);
        for (int tick = 0; tick < 99; tick++)
            empty = vulcan.advance(empty.ammo(), 75, empty.accumulator(), 1);
        assertEquals(new SourceWeaponReload.State(0, 297), empty);
        assertEquals(new SourceWeaponReload.State(75, 0),
                vulcan.advance(empty.ammo(), 75, empty.accumulator(), 1));
    }

    @Test void discardsOverflowOnEachOfThreeLiteralSourceUpdates() {
        var rifle = new SourceWeaponReload.Definition(0, 5);
        // 0->4; 4->8 restores one and discards 3; 0->4.
        assertEquals(new SourceWeaponReload.State(1, 4), rifle.advance(0, 10, 0, 4));
        // Even a huge multiplier gives at most one round per native update.
        assertEquals(new SourceWeaponReload.State(3, 0), rifle.advance(0, 10, 0, 100));
        var magazine = new SourceWeaponReload.Definition(1, 5);
        assertEquals(new SourceWeaponReload.State(10, 0), magazine.advance(0, 10, 0, 4));
    }

    @Test void fractionalRatesUseRawThresholdNotRoundedMinecraftTicks() {
        var rifle = SourceWeaponReload.definition(41002); // 205 / 60 seconds
        var state = new SourceWeaponReload.State(9, 0);
        for (int tick = 0; tick < 62; tick++)
            state = rifle.advance(state.ammo(), 10, state.accumulator(), 1.1f);
        assertEquals(9, state.ammo()); // 186 * 1.1 < 205
        assertEquals(10, rifle.advance(state.ammo(), 10, state.accumulator(), 1.1f).ammo());
        assertThrows(IllegalArgumentException.class, () -> rifle.advance(0, 10, 0, Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new SourceWeaponReload.Definition(2, 10));
    }

    @Test void slotAndBankSnapshotsRetainEquivalentTickContract() {
        var slot = new WeaponSlot(WeaponType.RANGE, WeaponRank.C, 1, 10, 10, 1, 1,
                Map.of(), null, null, null, 69)
                .withSourceReloadDefinition(SourceWeaponReload.definition(41002));
        var bank = new SourceWeaponBank("fixture", false, slot, WeaponSlot.disabled(),
                WeaponSlot.disabled(), WeaponSlot.disabled());
        slot.consumeAmmo();
        bank.tickInactiveNormalWeapons(index -> 1);
        assertEquals(1, slot.getReloadProgress());
        var snapshot = bank.snapshot();
        bank.tickInactiveNormalWeapons(index -> 1);
        assertTrue(bank.restore(snapshot));
        assertEquals(1, slot.getReloadProgress());
        for (int tick = 1; tick < 68; tick++) slot.tickReload();
        assertEquals(9, slot.getAmmoCurrent());
        slot.tickReload();
        assertEquals(10, slot.getAmmoCurrent());
    }
}
