package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedImpactPlanTest {
    @Test void contactUsesFiveSourceUnitsNotFiveBlocksAndNotRayLengthScale() {
        var plan=SourceRangedImpactPlan.compile("Fxrs\\0027.zfx",new Vec3(2,3,4),new Vec3(2,3,16),1.25f);
        assertTrue(plan.active());assertEquals(new Vec3(2,3,15.875),plan.position());
        assertEquals(new Vec3(1.25,1.25,1.25),plan.scale());
        assertEquals(new Vec3(0,0,1),plan.forward());assertEquals(new Vec3(1,0,0),plan.right());
    }
    @Test void obliqueImpactFollowsShotNotGlobalZOrVictimCenter() {
        var plan=SourceRangedImpactPlan.compile("Fxrs\\0027.zfx",Vec3.ZERO,new Vec3(3,4,0),.5f);
        assertEquals(new Vec3(2.925,3.9,0),plan.position());
        assertEquals(0,plan.up().dot(plan.forward()),1e-12);
        assertEquals(.6,plan.right().length(),1e-12);
        assertEquals(.6,plan.up().length(),1e-12);
    }
    @Test void verticalKeepsNativeDegenerateCrossAxesWithoutInventingAnAlternateAxis(){
        var p=SourceRangedImpactPlan.compile("a.zfx",Vec3.ZERO,new Vec3(0,2,0),1);
        assertTrue(p.active());assertEquals(Vec3.ZERO,p.right());assertEquals(Vec3.ZERO,p.up());
    }
    @Test void blankAndCoincidentContactDoNotInventAnEffect() {
        assertFalse(SourceRangedImpactPlan.compile("",Vec3.ZERO,new Vec3(0,0,1),1).active());
        assertFalse(SourceRangedImpactPlan.compile("a.zfx",Vec3.ZERO,Vec3.ZERO,1).active());
        assertFalse(SourceRangedImpactPlan.compile("a.zfx",Vec3.ZERO,new Vec3(0,0,1),Float.NaN).active());
    }
}
