package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SourceShieldDamageRouterTest {
    private static final float EPSILON = 0.0001f;

    @Test
    void unit10001RateFiftySplitsDamageBetweenShieldAndHealth() {
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.route(10.0f, 40.0f, 50);

        assertEquals(5.0f, result.requestedShieldDamage(), EPSILON);
        assertEquals(5.0f, result.absorbedShieldDamage(), EPSILON);
        assertEquals(5.0f, result.healthDamage(), EPSILON);
        assertEquals(35.0f, result.remainingShield(), EPSILON);
        assertFalse(result.shieldDepleted());
    }

    @Test
    void depletedShieldPassesUnabsorbedRemainderToHealth() {
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.route(100.0f, 35.0f, 50);

        assertEquals(50.0f, result.requestedShieldDamage(), EPSILON);
        assertEquals(35.0f, result.absorbedShieldDamage(), EPSILON);
        assertEquals(65.0f, result.healthDamage(), EPSILON);
        assertEquals(0.0f, result.remainingShield(), EPSILON);
        assertTrue(result.shieldDepleted());
    }

    @Test
    void sourceRatesZeroEightyAndOneHundredRemainLiteral() {
        assertEquals(20.0f,
                SourceShieldDamageRouter.route(20.0f, 100.0f, 0).healthDamage(), EPSILON);
        assertEquals(4.0f,
                SourceShieldDamageRouter.route(20.0f, 100.0f, 80).healthDamage(), EPSILON);
        assertEquals(0.0f,
                SourceShieldDamageRouter.route(20.0f, 100.0f, 100).healthDamage(), EPSILON);
    }

    @Test
    void unsupportedRateFailsClosedToHealthInsteadOfInventingAbsorption() {
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.route(20.0f, 100.0f, 150);

        assertEquals(0.0f, result.absorbedShieldDamage(), EPSILON);
        assertEquals(20.0f, result.healthDamage(), EPSILON);
        assertEquals(100.0f, result.remainingShield(), EPSILON);
    }

    @Test
    void currentServerDiscardsBothIndependentIntegerSplitRemainders() {
        SourceShieldDamageRouter.SourceResult result =
                SourceShieldDamageRouter.routeNormalSource(1, 100, 50, 0);

        assertEquals(0, result.requestedShieldDamage());
        assertEquals(0, result.healthDamage());
        assertEquals(100, result.remainingShield());
        assertEquals("current-server-normal-integer-split", result.sourceBranch());
    }

    @Test
    void currentServerClampsAttackerSkillPartRateModifierBeforeSplitting() {
        SourceShieldDamageRouter.SourceResult result =
                SourceShieldDamageRouter.routeNormalSource(101, 1000, 50, 25);

        assertEquals(75, result.effectiveShieldRateRaw());
        assertEquals(75, result.requestedShieldDamage());
        assertEquals(25, result.healthDamage());
        assertEquals(925, result.remainingShield());
    }

    @Test
    void currentServerType3BeamBranchKeepsItsDistinctShieldConsumption() {
        SourceShieldDamageRouter.SourceResult result =
                SourceShieldDamageRouter.routeSpecialType3BeamSource(
                        1000, 1000, 50, 0, 0, 20);

        assertEquals(800, result.requestedShieldDamage());
        assertEquals(700, result.healthDamage());
        assertEquals(200, result.remainingShield());
        assertEquals("current-server-type3-beam-pierce-split", result.sourceBranch());
    }

    @Test
    void negativeRangeBonusUsesSourceUnsignedResidualComparison() {
        SourceShieldDamageRouter.SourceResult result =
                SourceShieldDamageRouter.routeSpecialType3BeamSource(
                        1000, 1000, 80, 0, -100, 20);

        assertEquals(1800, result.requestedShieldDamage());
        assertEquals(1800, result.healthDamage());
        assertEquals(0, result.remainingShield());
    }

    @Test
    void selectedCustomRange3BonusReachesCurrentServerBranch() {
        SourceShieldDamageRouter.Context context = new SourceShieldDamageRouter.Context(
                3, WeaponHitType.BEAM_ENERGY, 1, 20,
                true, 0, 0, 60, false);
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.routeCurrentServer(
                        40.0f, 100.0f, 80, 3, context);

        assertEquals("current-server-type3-beam-pierce-split", result.sourceBranch());
        assertEquals(200, result.sourceRequestedShieldDamage());
        assertEquals(1000, result.sourceHealthDamage());
    }

    @Test
    void defaultEmptyCustomLoadoutSelectsCurrentType3PiercingBeamBranch() {
        SourceShieldDamageRouter.Context context = new SourceShieldDamageRouter.Context(
                3, WeaponHitType.BEAM_ENERGY, 1, 20,
                true, 0, 0, 0, false);
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.routeCurrentServer(
                        40.0f, 40.0f, 80, 3, context);

        assertEquals("current-server-type3-beam-pierce-split", result.sourceBranch());
        assertEquals(800, result.sourceRequestedShieldDamage());
        assertEquals(400, result.sourceHealthDamage());
        assertEquals(200, result.sourceRemainingShield());
    }

    @Test
    void unresolvedOptionalCustomLoadoutKeepsType3BranchFailClosed() {
        SourceShieldDamageRouter.Context context = new SourceShieldDamageRouter.Context(
                3, WeaponHitType.BEAM_ENERGY, 1, 20,
                false, 0, 0, 0, false);
        SourceShieldDamageRouter.Result result =
                SourceShieldDamageRouter.routeCurrentServer(
                        40.0f, 40.0f, 80, 3, context);

        assertEquals("current-server-normal-integer-split", result.sourceBranch());
        assertEquals(800, result.sourceRequestedShieldDamage());
        assertEquals(200, result.sourceHealthDamage());
    }
}
