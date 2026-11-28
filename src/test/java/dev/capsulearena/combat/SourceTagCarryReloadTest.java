package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** CUnitAttackFSM +0xAFC..+0xB10 (arm 0x6B9213, advance 0x6B6895, threshold 0x6B6939). */
class SourceTagCarryReloadTest {
    private static WeaponSourceProfile feature(int specialFeatureId) {
        var u = WeaponSourceProfile.UNRESOLVED;
        return new WeaponSourceProfile(1, 2, 0, 0, 0, specialFeatureId, "", "", 0f, 0f, 0, 0, 0, 0, 0, 0,
                0, 0, 0, 0f, 0f, 0f, "", "", "", "", "", "", "", 0, "", "", Map.of(), "", 1f, "", "", "",
                0f, 0, 0, 0, "", 0f, u.actorNodes(), u.actorNodeStatus(), u.projectileSubWeapon(), u.claimStatus());
    }
    /** A source slot: per-round (+0x7B 0) or empty-magazine (1) reload against {@code thresholdRaw}. */
    private static WeaponSlot slot(int weaponId, int featureId, int ammo, int mode, int thresholdRaw) {
        return new WeaponSlot(WeaponType.RANGE, WeaponRank.C, 1, 30, ammo, 30, 1, Map.of(), null, null, null,
                weaponId, feature(featureId), (thresholdRaw + 2) / 3)
                .withSourceReloadDefinition(new SourceWeaponReload.Definition(mode, thresholdRaw));
    }
    private static SourceWeaponBank bank(WeaponSlot a, WeaponSlot b, WeaponSlot c) {
        return new SourceWeaponBank("fixture", false, a, b, c, WeaponSlot.disabled());
    }
    private static void set(WeaponSlot slot, int ammo, float sourceAccumulator) {
        assertTrue(slot.restoreTagCarry(ammo, sourceAccumulator));
    }

    @Test void armNeedsOneOfTheFourIdsAndAmmo() {
        assertTrue(SourceTagCarryReload.armsCarry(59010));
        assertTrue(SourceTagCarryReload.armsCarry(59014));
        assertTrue(SourceTagCarryReload.armsCarry(59018));
        assertTrue(SourceTagCarryReload.armsCarry(59023));
        assertFalse(SourceTagCarryReload.armsCarry(59039));
        var carry = new SourceTagCarryReload();
        assertEquals(1, carry.count());
        carry.arm(59039, 1800f, 1);
        carry.arm(59010, 1800f, 0);
        assertFalse(carry.armed());
        carry.arm(59010, 1800f, 1);
        assertTrue(carry.armed());
        assertEquals(1800f, carry.threshold());
        assertEquals(0, carry.count());
    }

    @Test void everyThirdObservationAddsItsIncrementAndTheThresholdCompletesOneRound() {
        var carry = new SourceTagCarryReload();
        carry.observe(5f);                     // unarmed: nothing moves
        assertEquals(0, carry.counter());
        carry.arm(59018, 10f, 1);
        carry.observe(1f);
        carry.observe(2f);
        carry.observe(4f);                     // third: +4
        assertEquals(0, carry.counter());
        assertEquals(4f, carry.accumulator());
        carry.observe(1f);
        carry.observe(1f);
        carry.observe(6f);                     // +6 reaches 10
        assertFalse(carry.armed());
        assertEquals(1, carry.count());
        assertEquals(0f, carry.accumulator());
        assertEquals(0f, carry.threshold());
    }

    @Test void reArmingKeepsCounterAndAccumulator() {
        var carry = new SourceTagCarryReload();
        carry.arm(59023, 100f, 1);
        carry.observe(1f); carry.observe(1f); carry.observe(7f); carry.observe(1f);
        carry.arm(59023, 50f, 1);
        assertEquals(1, carry.counter());
        assertEquals(7f, carry.accumulator());
        assertEquals(50f, carry.threshold());
    }

    @Test void theCarrySeesSlotsInSourceUpdateOrder() {
        // Three present slots, increments 1/2/4: each update's third iteration is slot 2.
        var a = slot(1, 0, 3, 0, 900);
        var b = slot(2, 0, 3, 0, 900);
        var c = slot(3, 0, 3, 0, 900);
        var carry = new SourceTagCarryReload();
        carry.arm(59010, 1000f, 1);
        bank(a, b, c).tickStandardReloadWithTagCarry(new float[] {1f, 2f, 4f}, carry);
        assertEquals(12f, carry.accumulator());
        // Counter one ahead: every update's third iteration is slot 1.
        var shifted = new SourceTagCarryReload();
        shifted.arm(59010, 1000f, 1);
        shifted.observe(0f);
        bank(a, b, c).tickStandardReloadWithTagCarry(new float[] {1f, 2f, 4f}, shifted);
        assertEquals(6f, shifted.accumulator());
        assertEquals(1, shifted.counter());
        // An empty slot is no iteration: two per update, so the phase moves (slot 0, then slot 2).
        var gap = new SourceTagCarryReload();
        gap.arm(59010, 1000f, 1);
        bank(a, WeaponSlot.disabled(), c).tickStandardReloadWithTagCarry(new float[] {1f, 2f, 4f}, gap);
        assertEquals(4f + 1f, gap.accumulator());
        assertEquals(0, gap.counter());
    }

    @Test void aCarryWeaponReloadsAgainstTheCarryThreshold() {
        var javelin = slot(41092, 59010, 1, 0, 1800);
        set(javelin, 0, 0f);
        var carry = new SourceTagCarryReload();
        carry.arm(59010, 9f, 1);               // count 0, threshold 9
        bank(javelin, WeaponSlot.disabled(), WeaponSlot.disabled())
                .tickStandardReloadWithTagCarry(new float[] {4f, 0f, 0f}, carry);
        // Slot: 4, 8 < 9, then 12 >= 9 on the third update. Carry: only the third
        // observation adds (4 < 9), and it runs before the slot's own step.
        assertEquals(1, javelin.getAmmoCurrent());
        assertEquals(0f, javelin.getReloadProgress());
        assertTrue(carry.armed());
        assertEquals(0, carry.count());
        assertEquals(4f, carry.accumulator());
    }

    @Test void anUnarmedCarryLeavesACarryWeaponNoThreshold() {
        // +0xB04 is 0 until armed and after completion: the slot refills at the next update.
        var javelin = slot(41092, 59010, 1, 0, 1800);
        set(javelin, 0, 0f);
        bank(javelin, WeaponSlot.disabled(), WeaponSlot.disabled())
                .tickStandardReloadWithTagCarry(new float[] {1f, 0f, 0f}, new SourceTagCarryReload());
        assertEquals(1, javelin.getAmmoCurrent());
        assertEquals(0f, javelin.getReloadProgress());
    }

    @Test void withoutACarryWeaponTheOrderedTickEqualsTickReload() {
        float[][] increments = {{1f, 2.5f, 0.3f}, {7f, 7f, 7f}, {0f, 1.1f, 1.2f}};
        int[][] starts = {{0, 0}, {1, 5}, {2, 899}, {3, 0}};
        for (int mode = 0; mode <= 1; mode++)
            for (var inc : increments)
                for (var start : starts) {
                    var ordered = new WeaponSlot[] {slot(1, 59039, 3, mode, 900), slot(2, 0, 3, mode, 30), slot(3, 0, 3, mode, 2)};
                    var plain = new WeaponSlot[] {slot(1, 59039, 3, mode, 900), slot(2, 0, 3, mode, 30), slot(3, 0, 3, mode, 2)};
                    for (int i = 0; i < 3; i++) { set(ordered[i], start[0], start[1]); set(plain[i], start[0], start[1]); }
                    var carry = new SourceTagCarryReload();
                    carry.arm(59010, 50f, 1);   // armed, but no slot arms the carry
                    for (int tick = 0; tick < 40; tick++) {
                        bank(ordered[0], ordered[1], ordered[2]).tickStandardReloadWithTagCarry(inc, carry);
                        for (int i = 0; i < 3; i++) plain[i].tickReload(inc[i]);
                    }
                    for (int i = 0; i < 3; i++) {
                        assertEquals(plain[i].getAmmoCurrent(), ordered[i].getAmmoCurrent());
                        assertEquals(Float.floatToRawIntBits(plain[i].getReloadProgress()),
                                Float.floatToRawIntBits(ordered[i].getReloadProgress()));
                    }
                }
    }

    @Test void theStandardSlotTakesCountAndAccumulator() {
        var standard = bank(slot(1, 0, 3, 0, 900), slot(2, 0, 3, 0, 900), slot(41092, 59010, 1, 0, 1800));
        var carry = new SourceTagCarryReload();
        carry.arm(59010, 1800f, 1);
        carry.observe(1f); carry.observe(1f); carry.observe(33f);
        assertTrue(standard.restoreTagCarry(2, carry));
        assertEquals(0, standard.slot(2).getAmmoCurrent());
        assertEquals(33f / 3f, standard.slot(2).getReloadProgress());
        assertFalse(new SourceWeaponBank("b", true, WeaponSlot.disabled(), WeaponSlot.disabled(),
                WeaponSlot.disabled(), WeaponSlot.disabled()).restoreTagCarry(0, carry));
        assertFalse(standard.restoreTagCarry(-1, carry));
    }
}
