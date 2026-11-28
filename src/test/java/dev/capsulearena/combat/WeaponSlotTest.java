package dev.capsulearena.combat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link WeaponSlot} — ammo system, animation lookup, and construction.
 */
class WeaponSlotTest {
    @Test
    void literalBlankActionIsDistinctFromMissingAniBinding() {
        var slot = new WeaponSlot(
                WeaponType.MELEE, WeaponRank.B, 100.0f, 5.0f,
                0, 10, 4, Map.of(
                        "stay1", "1000", "stay2", "1001", "stay3", "1002"));
        slot.withSourceAttackActionNames(List.of(
                "atk01_stay01", "atk01_stay02", "atk01_stay03", ""));
        assertFalse(slot.isLiteralBlankMeleeAction("stay3"));
        assertTrue(slot.isLiteralBlankMeleeAction("stay4"));
        assertNull(slot.getAnimationId("stay4"),
                "literal blank and unresolved ANI both have no binding, so source names must decide");

        var missingBinding = new WeaponSlot(
                WeaponType.MELEE, WeaponRank.B, 100.0f, 5.0f,
                0, 10, 4, Map.of());
        missingBinding.withSourceAttackActionNames(List.of(
                "atk01_stay01", "atk01_stay02", "atk01_stay03", "atk01_stay04"));
        assertFalse(missingBinding.isLiteralBlankMeleeAction("stay4"),
                "source-name data must distinguish an unresolved ANI from a literal blank; "
                        + "runtime branching is separately keyed by the first +0x265 field");
    }


    // =========================================================================
    // Ammo system — finite ammo weapon
    // =========================================================================

    @Nested
    @DisplayName("Finite ammo weapon")
    class FiniteAmmoTests {

        private WeaponSlot rangeSlot;

        @BeforeEach
        void setUp() {
            rangeSlot = new WeaponSlot(
                    WeaponType.RANGE, WeaponRank.B,
                    100f, 20f,
                    5,    // ammoMax = 5
                    10, 1,
                    Map.of("stay1", "0200")
            );
        }

        @Test
        @DisplayName("Initial ammo equals ammoMax")
        void initialAmmo() {
            assertEquals(5, rangeSlot.getAmmoCurrent());
        }

        @Test
        @DisplayName("hasAmmo returns true when ammo > 0")
        void hasAmmoTrue() {
            assertTrue(rangeSlot.hasAmmo());
        }

        @Test
        @DisplayName("consumeAmmo decrements by 1")
        void consumeDecrement() {
            rangeSlot.consumeAmmo();
            assertEquals(4, rangeSlot.getAmmoCurrent());
        }

        @Test
        @DisplayName("Consuming all ammo leaves 0")
        void consumeAll() {
            for (int i = 0; i < 5; i++) {
                rangeSlot.consumeAmmo();
            }
            assertEquals(0, rangeSlot.getAmmoCurrent());
            assertFalse(rangeSlot.hasAmmo());
        }

        @Test
        @DisplayName("consumeAmmo throws when empty")
        void consumeWhenEmpty() {
            for (int i = 0; i < 5; i++) {
                rangeSlot.consumeAmmo();
            }
            assertThrows(IllegalStateException.class, rangeSlot::consumeAmmo);
        }

        @Test
        @DisplayName("reloadAmmo restores to full")
        void reloadFull() {
            rangeSlot.consumeAmmo();
            rangeSlot.consumeAmmo();
            rangeSlot.reloadAmmo();
            assertEquals(5, rangeSlot.getAmmoCurrent());
        }

        @Test
        @DisplayName("reloadAmmo(amount) adds partial, clamped to max")
        void reloadPartial() {
            rangeSlot.consumeAmmo();
            rangeSlot.consumeAmmo();
            rangeSlot.consumeAmmo(); // 2 remaining
            rangeSlot.reloadAmmo(2);
            assertEquals(4, rangeSlot.getAmmoCurrent());

            // Reload more than capacity
            rangeSlot.reloadAmmo(100);
            assertEquals(5, rangeSlot.getAmmoCurrent());
        }

        @Test
        @DisplayName("Source reload threshold restores one round at a time")
        void sourceReloadThresholdRestoresOneRound() {
            WeaponSlot sourceSlot = new WeaponSlot(
                    WeaponType.RANGE, WeaponRank.B, 100f, 20f,
                    5, 10, 1, Map.of("range_fire", "0200"),
                    WeaponHitType.BEAM_ENERGY, WeaponDeliveryKind.BEAM,
                    SpecialAttackFamily.NONE, 41002,
                    WeaponSourceProfile.UNRESOLVED, 3);
            sourceSlot.consumeAmmo();
            sourceSlot.consumeAmmo();
            for (int tick = 0; tick < 2; tick++) sourceSlot.tickReload();
            assertEquals(3, sourceSlot.getAmmoCurrent());
            sourceSlot.tickReload();
            assertEquals(4, sourceSlot.getAmmoCurrent());
            for (int tick = 0; tick < 3; tick++) sourceSlot.tickReload();
            assertEquals(5, sourceSlot.getAmmoCurrent());
        }

        @Test
        @DisplayName("Scoped sniper fractional reload distinguishes source 1.1 and Feature-1 1.2")
        void scopedSniperFractionalReloadRatesRemainObservable() {
            WeaponSlot ordinary = new WeaponSlot(
                    WeaponType.SNIPER, WeaponRank.B, 100f, 20f,
                    1, 10, 1, Map.of("snipe_fire", "0200"),
                    WeaponHitType.BEAM_ENERGY, WeaponDeliveryKind.SNIPER_BEAM,
                    SpecialAttackFamily.NONE, 40009,
                    WeaponSourceProfile.UNRESOLVED, 10);
            WeaponSlot feature = new WeaponSlot(
                    WeaponType.SNIPER, WeaponRank.B, 100f, 20f,
                    1, 10, 1, Map.of("snipe_fire", "0200"),
                    WeaponHitType.BEAM_ENERGY, WeaponDeliveryKind.SNIPER_BEAM,
                    SpecialAttackFamily.NONE, 40009,
                    WeaponSourceProfile.UNRESOLVED, 10);
            ordinary.consumeAmmo();
            feature.consumeAmmo();
            for (int tick = 0; tick < 8; tick++) {
                ordinary.tickReload(1.1f);
                feature.tickReload(1.2f);
            }
            assertEquals(0, ordinary.getAmmoCurrent());
            assertEquals(0, feature.getAmmoCurrent());
            ordinary.tickReload(1.1f);
            feature.tickReload(1.2f);
            assertEquals(0, ordinary.getAmmoCurrent());
            assertEquals(1, feature.getAmmoCurrent());
            ordinary.tickReload(1.1f);
            assertEquals(1, ordinary.getAmmoCurrent());
        }
    }

    // =========================================================================
    // Ammo system — infinite ammo (melee, ammoMax = 0)
    // =========================================================================

    @Nested
    @DisplayName("Infinite ammo weapon (ammoMax=0)")
    class InfiniteAmmoTests {

        private WeaponSlot meleeSlot;

        @BeforeEach
        void setUp() {
            meleeSlot = new WeaponSlot(
                    WeaponType.MELEE, WeaponRank.C,
                    50f, 3f,
                    0,    // ammoMax = 0 (infinite)
                    5, 3,
                    Map.of("stay1", "0100", "stay2", "0101", "stay3", "0102")
            );
        }

        @Test
        @DisplayName("hasAmmo always true for infinite ammo")
        void alwaysHasAmmo() {
            assertTrue(meleeSlot.hasAmmo());
        }

        @Test
        @DisplayName("consumeAmmo is no-op for infinite ammo")
        void consumeNoOp() {
            // Should not throw
            meleeSlot.consumeAmmo();
            meleeSlot.consumeAmmo();
            meleeSlot.consumeAmmo();
            assertTrue(meleeSlot.hasAmmo());
        }
    }

    // =========================================================================
    // Animation lookup
    // =========================================================================

    @Nested
    @DisplayName("Animation lookup")
    class AnimationTests {

        private WeaponSlot slot;

        @BeforeEach
        void setUp() {
            slot = new WeaponSlot(
                    WeaponType.MELEE, WeaponRank.C,
                    50f, 3f, 0, 5, 3,
                    Map.of("stay1", "0100", "stay2", "0101", "dash01", "0110")
            );
        }

        @Test
        @DisplayName("getAnimationId returns correct ID for known token")
        void knownToken() {
            assertEquals("0100", slot.getAnimationId("stay1"));
            assertEquals("0101", slot.getAnimationId("stay2"));
            assertEquals("0110", slot.getAnimationId("dash01"));
        }

        @Test
        @DisplayName("getAnimationId returns null for unknown token")
        void unknownToken() {
            assertNull(slot.getAnimationId("nonexistent"));
        }

        @Test
        @DisplayName("getAnimations returns unmodifiable map")
        void unmodifiableMap() {
            Map<String, String> anims = slot.getAnimations();
            assertThrows(UnsupportedOperationException.class, () -> anims.put("x", "y"));
        }

        @Test
        @DisplayName("SCP ChangeAnim continuation tokens preserve literal order")
        void sourceScriptAnimationTokens() {
            WeaponSlot scripted = new WeaponSlot(
                    WeaponType.MELEE, WeaponRank.A,
                    100f, 5f, 1, 100, 1,
                    Map.of(
                            "sp_melee", "33151",
                            "sp_melee_script2", "33152",
                            "sp_melee_script3", "33153"));
            assertEquals(
                    List.of("sp_melee", "sp_melee_script2", "sp_melee_script3"),
                    scripted.getSourceScriptAnimationTokens("sp_melee"));
            assertEquals(List.of(),
                    scripted.getSourceScriptAnimationTokens("range_fire"));

            WeaponSlot explicitOverride = new WeaponSlot(
                    WeaponType.MELEE, WeaponRank.A,
                    100f, 5f, 1, 100, 1,
                    Map.of(
                            "sp_melee", "11973",
                            "sp_melee_script1", "12530",
                            "sp_melee_script2", "12531"));
            assertEquals(
                    List.of("sp_melee_script1", "sp_melee_script2"),
                    explicitOverride.getSourceScriptAnimationTokens("sp_melee"),
                    "literal script1 must override a different GDT base action");

            WeaponSlot unscripted = new WeaponSlot(
                    WeaponType.MELEE, WeaponRank.A,
                    100f, 5f, 1, 100, 1,
                    Map.of("sp_melee", "11973"));
            assertEquals(List.of(),
                    unscripted.getSourceScriptAnimationTokens("sp_melee"),
                    "an ordinary base token alone is not a script sequence");
            scripted.withSourceScriptPostSequenceHoldTicks20(5);
            assertEquals(5,
                    scripted.getSourceScriptPostSequenceHoldTicks20());
        }

        @Test
        @DisplayName("Source attack playback rates are token-specific and fail closed to one")
        void sourceAttackPlaybackRates() {
            slot.withSourceAnimationPlaybackRates(Map.of(
                    "stay1", 1.3f,
                    "stay2", 1.5f,
                    "bad", Float.NaN));
            assertEquals(1.3f, slot.getSourceAnimationPlaybackRate("stay1"));
            assertEquals(1.5f, slot.getSourceAnimationPlaybackRate("stay2"));
            assertEquals(1.0f, slot.getSourceAnimationPlaybackRate("bad"));
            assertEquals(1.0f, slot.getSourceAnimationPlaybackRate("missing"));
            assertThrows(UnsupportedOperationException.class,
                    () -> slot.getSourceAnimationPlaybackRates().put("x", 2.0f));
        }
    }

    // =========================================================================
    // Construction
    // =========================================================================

    @Test
    @DisplayName("comboMax is clamped to minimum 1")
    void comboMaxMinimum() {
        WeaponSlot slot = new WeaponSlot(
                WeaponType.RANGE, WeaponRank.A,
                10f, 15f, 3, 10, 0, // comboMax = 0
                Map.of()
        );
        assertEquals(1, slot.comboMax);
    }

    @Test
    @DisplayName("comboMax preserves the five-entry source action ceiling")
    void comboMaxSourceCeiling() {
        WeaponSlot slot = new WeaponSlot(
                WeaponType.MELEE, WeaponRank.A,
                10f, 5f, 0, 10, 5,
                Map.of("stay5", "0105")
        );
        assertEquals(5, slot.comboMax);
        assertEquals("0105", slot.getAnimationId("stay5"));
    }

    @Test
    @DisplayName("Explicit source-empty slot is disabled even though ammoMax is zero")
    void sourceEmptySlotIsFailClosed() {
        WeaponSlot slot = WeaponSlot.disabled();

        assertFalse(slot.isEnabled());
        assertFalse(slot.hasAmmo());
    }
}
