package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecialAttackSessionTest {
    @Test void capturedPacketPointIsDistinctFromVictimAndClearedForNextEpoch(){
        var session=new SpecialAttackSession();session.begin(SpecialAttackFamily.SPECIAL_RANGED,43005,0,SpecialAttackPhase.PROJECTILE_RELEASE);
        var point=new SpecialAttackSession.Anchor(1.25,2.5,3.75);session.setRangedCapturePoint(point);session.setPrimaryTargetId(99);
        assertEquals(point,session.getRangedCapturePoint());session.end(1);assertEquals(point,session.getRangedCapturePoint());
        session.clear();assertEquals(null,session.getRangedCapturePoint());
        session.begin(SpecialAttackFamily.SPECIAL_RANGED,43005,2,SpecialAttackPhase.CINEMATIC);assertEquals(null,session.getRangedCapturePoint());
    }
    @Test void cinematicCaptureRetainsAmountsWithoutSubmittingAndFinalIsExactlyOnce(){
        var s=new SpecialAttackSession();
        s.begin(SpecialAttackFamily.SPECIAL_MELEE,43000,10,SpecialAttackPhase.APPROACH);
        s.addAffectedTarget(8);s.retainCinematicDamage(8,24f);
        assertEquals(24f,s.getPendingCinematicDamage().get(8));
        assertFalse(s.submitCinematicFinal(5),"not a cinematic yet");
        s.transitionTo(SpecialAttackPhase.CINEMATIC,12);
        assertFalse(s.isCinematicFinalSubmitted());
        assertTrue(s.submitCinematicFinal(123));
        assertFalse(s.submitCinematicFinal(124),"second marker cannot resubmit");
        assertEquals(123,s.getCinematicFinalSourceUpdate());
        s.end(60);assertTrue(s.getPendingCinematicDamage().isEmpty());
        s.begin(SpecialAttackFamily.SPECIAL_RANGED,43005,80,SpecialAttackPhase.CINEMATIC);
        assertFalse(s.isCinematicFinalSubmitted());assertEquals(-1,s.getCinematicFinalSourceUpdate());
        s.addAffectedTarget(9);s.retainCinematicDamage(9,30f);
        s.end(90);assertFalse(s.isCinematicFinalSubmitted(),"abort/end cannot manufacture a final packet");
    }
    @Test
    void recordsSourceIdentityPhaseAndLiteralTwelveTargetCeiling() {
        SpecialAttackSession session = new SpecialAttackSession();
        session.begin(SpecialAttackFamily.SPECIAL_RANGED, 43005, 100,
                SpecialAttackPhase.PROJECTILE_RELEASE);
        session.setPrimaryTargetId(77);

        for (int i = 0; i < SpecialAttackSession.MAX_RANGED_TARGETS; i++) {
            assertTrue(session.addControlledTarget(i, new SpecialAttackSession.Anchor(i, 2, 3)));
            assertTrue(session.addAffectedTarget(i));
        }
        assertFalse(session.addControlledTarget(99, new SpecialAttackSession.Anchor(0, 0, 0)));
        assertEquals(SpecialAttackFamily.SPECIAL_RANGED, session.getFamily());
        assertEquals(43005, session.getSourceWeaponId());
        assertEquals(77, session.getPrimaryTargetId());
        assertEquals(12, session.getControlledTargetCount());
        assertEquals(12, session.getAffectedTargetCount());

        session.transitionTo(SpecialAttackPhase.CINEMATIC, 104);
        assertEquals(SpecialAttackPhase.CINEMATIC, session.getPhase());
        assertEquals(104, session.getPhaseStartedTick());
    }
}
