package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponBankTest {
    private static SourceWeaponBank bank() {
        var normal = new WeaponSlot(WeaponType.RANGE, WeaponRank.C, 1, 30, 8, 30,
                1, Map.of(), null, null, null, 100);
        return new SourceWeaponBank("fixture", false, normal, WeaponSlot.disabled(),
                WeaponSlot.disabled(), WeaponSlot.disabled());
    }
    @Test void inactiveTripletRetainsCapacityAndAdvancesBothClocks() {
        var bank = bank();
        var state = new java.util.ArrayList<>(bank.snapshot());
        state.set(0, new SourceWeaponBank.SlotState(-1, 3, 12.5f, 17));
        assertTrue(bank.restore(state));
        bank.tickInactiveNormalWeapons(slot -> 1.25);
        assertEquals(3, bank.slot(0).getAmmoCurrent());
        assertEquals(13.75f, bank.slot(0).getReloadProgress());
        // The cooldown counts source updates: one inactive tick advances three.
        assertEquals(14, bank.cooldown(0));
        var restored = bank();
        assertTrue(restored.restore(bank.snapshot()));
        assertEquals(bank.snapshot(), restored.snapshot());
        assertNotSame(bank.slot(0), restored.slot(0));
    }
    @Test void invalidSnapshotsAreRejectedAtomically() {
        for (var bad : List.of(new SourceWeaponBank.SlotState(999, 1, 0, 0),
                new SourceWeaponBank.SlotState(-1, 9, 0, 0),
                new SourceWeaponBank.SlotState(-1, 1, Float.NaN, 0),
                new SourceWeaponBank.SlotState(-1, 1, 0, -1))) {
            var bank = bank();
            var original = bank.snapshot();
            var state = new java.util.ArrayList<>(original);
            state.set(0, bad);
            assertFalse(bank.restore(state));
            assertEquals(original, bank.snapshot());
        }
    }
    @Test void parkedOrdinaryWeaponRemainsResolvableAfterRAndAmmoDepletion(){
        var missile=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,10,40,1,30,1,Map.of(),
                WeaponHitType.PROJECTILE_PHYSICAL,WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,SpecialAttackFamily.NONE,42452,WeaponSourceProfile.UNRESOLVED);
        var base=new SourceWeaponBank("22011",false,WeaponSlot.disabled(),WeaponSlot.disabled(),missile,WeaponSlot.disabled());
        var alternate=new SourceWeaponBank("22012",true,WeaponSlot.disabled(),WeaponSlot.disabled(),WeaponSlot.disabled(),WeaponSlot.disabled());
        var depleted=new java.util.ArrayList<>(base.snapshot());depleted.set(2,new SourceWeaponBank.SlotState(42452,0,0,0));assertTrue(base.restore(depleted));
        assertSame(missile,SourceWeaponBank.findOwnedWeaponById(List.of(alternate,base),42452));
        assertNull(SourceWeaponBank.findOwnedWeaponById(List.of(alternate),42452));
        assertNull(SourceWeaponBank.findOwnedWeaponById(List.of(base,alternate),48019));
        assertNull(SourceWeaponBank.findOwnedWeaponById(List.of(base),0));
    }
    @Test void replacingFsmNeverRefillsFormShieldOrSharesAlternatePool() {
        var standard=bank();var alternate=bank();var p=SourceGuardProfile.provisional(80);
        var guard=standard.guardState(p);assertTrue(guard.restoreCapacity(20));
        guard.activateGuard();assertSame(guard,standard.guardState(p));assertEquals(20,guard.getGuardHp());
        assertEquals(80,alternate.guardState(p).getGuardHp());
        assertFalse(guard.restoreCapacity(Float.NaN));assertFalse(guard.restoreCapacity(81));assertFalse(guard.restoreCapacity(-1));
        assertEquals(20,guard.getGuardHp());assertTrue(guard.restoreCapacity(24));assertFalse(guard.isGuarding());
    }
    @Test void sourceDefaultsAndReciprocalPairAreLiteral() {
        assertEquals("10083", SourceWeaponBank.definition("10082").alternateFormId());
        assertEquals("10082", SourceWeaponBank.definition("10083").alternateFormId());
        assertEquals(0, SourceWeaponBank.definition("10083").defaultSlot());
    }
    @Test void autonomousOriginUsesExactBankSlotAndIdAcrossActiveFormChanges() {
        var actor = new WeaponSlot(WeaponType.RANGE, WeaponRank.C, 1, 30, 6, 4, 1,
                Map.of(), WeaponHitType.BEAM_ENERGY, WeaponDeliveryKind.FUNNEL,
                SpecialAttackFamily.NONE, 45068, WeaponSourceProfile.UNRESOLVED);
        var normal = new SourceWeaponBank("20006", false, WeaponSlot.disabled(),
                WeaponSlot.disabled(), actor, WeaponSlot.disabled());
        var alternate = new SourceWeaponBank("20007", true, WeaponSlot.disabled(),
                WeaponSlot.disabled(), WeaponSlot.disabled(), WeaponSlot.disabled());
        var origin = normal.actorOrigin(actor);
        assertEquals(new SourceWeaponBank.ActorOrigin(0, 2, 45068), origin);
        assertSame(normal, SourceWeaponBank.resolveActorBank(List.of(alternate, normal), origin));
        assertEquals(origin, SourceWeaponBank.recoverLegacyActorOrigin(List.of(normal, alternate), 45068));
        for (var bad : List.of(new SourceWeaponBank.ActorOrigin(1, 2, 45068),
                new SourceWeaponBank.ActorOrigin(0, 1, 45068),
                new SourceWeaponBank.ActorOrigin(0, 2, 45069),
                new SourceWeaponBank.ActorOrigin(-1, 2, 45068)))
            assertNull(SourceWeaponBank.resolveActorBank(List.of(normal, alternate), bad));
        var collision = new SourceWeaponBank("other", true, WeaponSlot.disabled(),
                WeaponSlot.disabled(), actor, WeaponSlot.disabled());
        assertNull(SourceWeaponBank.recoverLegacyActorOrigin(List.of(normal, collision), 45068));
        assertNull(alternate.actorOrigin(actor));
        assertNull(SourceWeaponBank.resolveActorBank(List.of(normal, normal), origin));
    }

    // CUnit::Add (0x67A520) and its refill (0x693110). Weapon ids ending in 2 carry a feature
    // link of kind 7/0x13/0x15, ids ending in 3 any other feature, the rest none.
    private static WeaponSlot weapon(int id) {
        return new WeaponSlot(WeaponType.RANGE, WeaponRank.C, 1, 30, 8, 30, 1, Map.of(),
                null, null, null, id, WeaponSourceProfile.UNRESOLVED, 100);
    }
    private static SourceWeaponBank.RespawnLink link(WeaponSlot weapon) {
        return switch (weapon.getSourceWeaponId() % 10) {
            case 2 -> SourceWeaponBank.RespawnLink.KEPT;
            case 3 -> SourceWeaponBank.RespawnLink.OTHER;
            default -> SourceWeaponBank.RespawnLink.NONE;
        };
    }
    private static SourceWeaponBank.SlotState state(int id, int ammo, float reload, int cooldown) {
        return new SourceWeaponBank.SlotState(id, ammo, reload, cooldown);
    }
    @Test void respawnLeavesEachSlotAsTheOriginalDoes() {
        var standard = new SourceWeaponBank("a", false, weapon(101), weapon(102), weapon(103), weapon(104));
        var alternate = new SourceWeaponBank("b", true, weapon(201), weapon(202), weapon(203), weapon(204));
        assertTrue(SourceWeaponBank.restoreForRespawn(standard,
                List.of(state(101, 2, 10f, 5), state(102, 3, 20f, 6), state(103, 4, 30f, 7), state(104, 1, 40f, 8)),
                alternate,
                List.of(state(201, 2, 11f, 9), state(202, 3, 21f, 10), state(203, 4, 31f, 11), state(204, 1, 41f, 12)),
                SourceWeaponBankTest::link));
        assertEquals(List.of(
                state(101, 8, 0f, 0),    // refilled; reload and cooldown zeroed
                state(102, 3, 20f, 6),   // kind 7/0x13/0x15: neither refilled nor zeroed
                state(103, 8, 0f, 0),
                state(104, 1, 40f, 8)),  // slot 3 untouched
                standard.snapshot());
        assertEquals(List.of(
                state(201, 8, 0f, 0),    // unlinked: refilled and zeroed
                state(202, 3, 21f, 10),  // kind 7/0x13/0x15: untouched
                state(203, 8, 31f, 11),  // other feature: refilled, keeps reload and cooldown
                state(204, 1, 41f, 12)),
                alternate.snapshot());
    }
    @Test void anOtherAlternateLinkZeroesTheStandardSlotItsOwnLinkKept() {
        var standard = new SourceWeaponBank("a", false, weapon(101), weapon(102), weapon(103), weapon(104));
        var alternate = new SourceWeaponBank("b", true, weapon(201), weapon(213), weapon(203), weapon(204));
        assertTrue(SourceWeaponBank.restoreForRespawn(standard,
                List.of(state(101, 2, 10f, 5), state(102, 3, 20f, 6), state(103, 4, 30f, 7), state(104, 1, 40f, 8)),
                alternate,
                List.of(state(201, 2, 11f, 9), state(213, 3, 21f, 10), state(203, 4, 31f, 11), state(204, 1, 41f, 12)),
                SourceWeaponBankTest::link));
        assertEquals(state(102, 3, 0f, 0), standard.snapshot().get(1));
        assertEquals(state(213, 8, 21f, 10), alternate.snapshot().get(1));
    }
    @Test void aUnitWithoutAnAlternateBankRestoresItsStandardBankOnly() {
        var standard = new SourceWeaponBank("a", false, weapon(101), weapon(102), WeaponSlot.disabled(), weapon(104));
        var before = new java.util.ArrayList<>(standard.snapshot());
        before.set(0, state(101, 1, 5f, 3));
        before.set(1, state(102, 2, 6f, 4));
        before.set(3, state(104, 0, 7f, 2));
        assertTrue(SourceWeaponBank.restoreForRespawn(standard, before, null, null, SourceWeaponBankTest::link));
        assertEquals(List.of(state(101, 8, 0f, 0), state(102, 2, 6f, 4), before.get(2), state(104, 0, 7f, 2)),
                standard.snapshot());
    }
    @Test void featureKindsSevenNineteenAndTwentyOneKeepTheirSlot() {
        assertEquals(SourceWeaponBank.RespawnLink.KEPT, SourceWeaponBank.respawnLink(7, 59038));
        assertEquals(SourceWeaponBank.RespawnLink.KEPT, SourceWeaponBank.respawnLink(0x13, 59010));
        assertEquals(SourceWeaponBank.RespawnLink.KEPT, SourceWeaponBank.respawnLink(0x15, 51005));
        assertEquals(SourceWeaponBank.RespawnLink.OTHER, SourceWeaponBank.respawnLink(3, 59036));
        assertEquals(SourceWeaponBank.RespawnLink.OTHER, SourceWeaponBank.respawnLink(0, 59001));
        assertEquals(SourceWeaponBank.RespawnLink.NONE, SourceWeaponBank.respawnLink(-1, 59999));
        assertEquals(SourceWeaponBank.RespawnLink.NONE, SourceWeaponBank.respawnLink(7, 0));
    }
}
