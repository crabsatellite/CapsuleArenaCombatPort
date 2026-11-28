package dev.capsulearena.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link BoostCostCalculator} — melee, range, and special cost formulas,
 * plus the convenience computeCost dispatcher.
 */
class BoostCostCalculatorTest {

    private static final float EPSILON = 1e-4f;

    // =========================================================================
    // meleeCost
    // =========================================================================

    @Nested
    @DisplayName("meleeCost")
    class MeleeCostTests {

        @Test
        @DisplayName("Zero drain, baseCost=10, rank C -> (1.0-0.0)*10*1.25 = 12.5")
        void zeroDrainRankC() {
            float cost = BoostCostCalculator.meleeCost(0f, 10f, WeaponRank.C);
            assertEquals(12.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("Zero drain, baseCost=10, rank A -> (1.0-0.0)*10*1.75 = 17.5")
        void zeroDrainRankA() {
            float cost = BoostCostCalculator.meleeCost(0f, 10f, WeaponRank.A);
            assertEquals(17.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("0.5 drain, baseCost=10, rank B -> (0.5)*10*1.5 = 7.5")
        void halfDrainRankB() {
            float cost = BoostCostCalculator.meleeCost(0.5f, 10f, WeaponRank.B);
            assertEquals(7.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("Full drain (1.0) makes cost 0")
        void fullDrainFree() {
            float cost = BoostCostCalculator.meleeCost(1.0f, 10f, WeaponRank.A);
            assertEquals(0f, cost, EPSILON);
        }

        @Test
        @DisplayName("Result is never negative")
        void neverNegative() {
            float cost = BoostCostCalculator.meleeCost(1.5f, 10f, WeaponRank.C);
            assertTrue(cost >= 0f);
        }
    }

    // =========================================================================
    // rangeCost
    // =========================================================================

    @Nested
    @DisplayName("rangeCost")
    class RangeCostTests {

        @Test
        @DisplayName("Zero drain -> (1.0-0.0)*15.0 = 15.0")
        void zeroDrain() {
            float cost = BoostCostCalculator.rangeCost(0f);
            assertEquals(15.0f, cost, EPSILON);
        }

        @Test
        @DisplayName("0.5 drain -> (0.5)*15.0 = 7.5")
        void halfDrain() {
            float cost = BoostCostCalculator.rangeCost(0.5f);
            assertEquals(7.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("Full drain -> 0")
        void fullDrain() {
            float cost = BoostCostCalculator.rangeCost(1.0f);
            assertEquals(0f, cost, EPSILON);
        }

        @Test
        @DisplayName("RANGE_BASE_COST is 15.0")
        void baseConstant() {
            assertEquals(15.0f, BoostCostCalculator.RANGE_BASE_COST, EPSILON);
        }
    }

    // =========================================================================
    // specialCost
    // =========================================================================

    @Nested
    @DisplayName("specialCost")
    class SpecialCostTests {

        @Test
        @DisplayName("Zero drain, baseCost=10, rank C -> (1.0)*10*1.75 = 17.5")
        void zeroDrainRankC() {
            float cost = BoostCostCalculator.specialCost(0f, 10f, WeaponRank.C);
            assertEquals(17.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("Zero drain, baseCost=10, rank A -> (1.0)*10*1.25 = 12.5")
        void zeroDrainRankA() {
            float cost = BoostCostCalculator.specialCost(0f, 10f, WeaponRank.A);
            assertEquals(12.5f, cost, EPSILON);
        }

        @Test
        @DisplayName("Special C rank is more expensive than A rank (inverse of melee)")
        void inverseMelee() {
            float costC = BoostCostCalculator.specialCost(0f, 10f, WeaponRank.C);
            float costA = BoostCostCalculator.specialCost(0f, 10f, WeaponRank.A);
            assertTrue(costC > costA, "C rank special should be more expensive than A rank");
        }
    }

    // =========================================================================
    // computeCost dispatcher
    // =========================================================================

    @Nested
    @DisplayName("computeCost dispatcher")
    class ComputeCostTests {

        @Test
        @DisplayName("MELEE slot uses meleeCost")
        void meleeSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.MELEE, WeaponRank.B,
                    50f, 3f, 0, 5, 3, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0f, 0f, 0f, 10f, AttackState.Category.MELEE);
            float expected = BoostCostCalculator.meleeCost(0f, 10f, WeaponRank.B);
            assertEquals(expected, cost, EPSILON);
        }

        @Test
        @DisplayName("RUSH slot uses meleeCost (melee drain)")
        void rushSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.RUSH, WeaponRank.A,
                    80f, 5f, 0, 10, 1, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0.2f, 0f, 0f, 10f, AttackState.Category.MELEE);
            float expected = BoostCostCalculator.meleeCost(0.2f, 10f, WeaponRank.A);
            assertEquals(expected, cost, EPSILON);
        }

        @Test
        @DisplayName("RANGE slot uses rangeCost")
        void rangeSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.RANGE, WeaponRank.C,
                    30f, 20f, 5, 10, 1, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0f, 0.3f, 0f, 10f, AttackState.Category.RANGED);
            float expected = BoostCostCalculator.rangeCost(0.3f);
            assertEquals(expected, cost, EPSILON);
        }

        @Test
        @DisplayName("SNIPER slot uses rangeCost")
        void sniperSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.SNIPER, WeaponRank.A,
                    200f, 50f, 3, 40, 1, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0f, 0.1f, 0f, 10f, AttackState.Category.SNIPER);
            float expected = BoostCostCalculator.rangeCost(0.1f);
            assertEquals(expected, cost, EPSILON);
        }

        @Test
        @DisplayName("FUNNEL slot uses specialCost")
        void funnelSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.FUNNEL, WeaponRank.B,
                    40f, 15f, 0, 20, 1, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0f, 0f, 0.4f, 10f, AttackState.Category.FUNNEL);
            float expected = BoostCostCalculator.specialCost(0.4f, 10f, WeaponRank.B);
            assertEquals(expected, cost, EPSILON);
        }

        @Test
        @DisplayName("FUNNEL_ALT uses specialCost")
        void funnelAltSlot() {
            WeaponSlot slot = new WeaponSlot(WeaponType.FUNNEL_ALT, WeaponRank.C,
                    40f, 15f, 0, 20, 1, Map.of());
            float cost = BoostCostCalculator.computeCost(slot, 0f, 0f, 0f, 10f, AttackState.Category.FUNNEL);
            float expected = BoostCostCalculator.specialCost(0f, 10f, WeaponRank.C);
            assertEquals(expected, cost, EPSILON);
        }
    }
}
