package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponCursorTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    private static SourceWeaponCursorState state(int type) {
        return new SourceWeaponCursorState(new SourceWeaponCursorRegistry.Profile(type, false));
    }

    @Test void completeSourceRegistryAndAbsentCursorStayDistinct() {
        assertEquals(4128, SourceWeaponCursorRegistry.size());
        assertNotNull(SourceWeaponCursorRegistry.find(28982)); // current Vulcan absent from legacy 0012
        assertEquals(1, SourceWeaponCursorRegistry.find(41001).type());
        assertEquals(2, SourceWeaponCursorRegistry.find(41002).type());
        assertNull(SourceWeaponCursorRegistry.find(-1));
        assertTrue(state(0).snapshot(false).sprites().isEmpty());
    }

    @Test void eachFamilyPreservesItsLiteralCropAndAsymmetricPivots() {
        int[][] expected = {{1,34,80,62,62}, {2,257,303,50,49}, {3,33,293,64,64},
                {4,785,260,97,97}, {5,257,303,50,49}, {6,33,293,64,64}, {8,102,180,36,35}};
        for (int[] row : expected) {
            var s = state(row[0]).snapshot(false).sprites().getFirst();
            assertArrayEquals(new int[]{row[1],row[2],row[3],row[4]},
                    new int[]{s.u(),s.v(),s.width(),s.height()});
        }
        var four = state(4);
        four.update(true); four.update(true);
        var acquired = four.snapshot(false).sprites().getFirst();
        assertEquals(903, acquired.u());
        assertEquals(15, acquired.pivotY());
        assertEquals(64, acquired.height());
        assertEquals(SourceWeaponCursorState.SCOPE_CURSOR_ATLAS, four.snapshot(true).sprites().getFirst().atlasRole());
        assertEquals("1983", ArenaBattleHudLayout.atlasId(SourceWeaponCursorState.SCOPE_CURSOR_ATLAS));
        assertEquals(512, ArenaBattleHudLayout.atlasSize(SourceWeaponCursorState.SCOPE_CURSOR_ATLAS).height());
    }

    @Test void nativeGrowthAndReleaseTimelinesAreNotOneSharedTween() {
        int[] types = {1,2,3,4,8}, acquisitionUpdates = {5,7,4,2,4};
        for (int i=0; i<types.length; i++) {
            var s=state(types[i]);
            for (int n=1; n<acquisitionUpdates[i]; n++) {
                s.update(true);
                assertNotEquals(3, s.snapshot(false).phase());
            }
            s.update(true);
            assertEquals(3, s.snapshot(false).phase(), "type " + types[i]);
            s.update(false);
            assertEquals(4, s.snapshot(false).phase());
            for (int n=0; n<12; n++) s.update(false);
            assertEquals(1, s.snapshot(false).phase());
            assertEquals(1, s.snapshot(false).scale());
        }
    }

    @Test void specialRingsUseNativeEnterAndLeaveNotRenderFrameCounter() {
        var s=state(1);
        s.special(true); s.update(false);
        assertEquals(2, s.snapshot(false).specialPhase());
        for (int n=0; n<51; n++) s.update(false);
        var ring=s.snapshot(false);
        assertEquals(3, ring.specialPhase());
        assertEquals(255, ring.sprites().get(1).alpha());
        s.special(false);
        for (int n=0; n<26; n++) s.update(false);
        assertEquals(0, s.snapshot(false).specialPhase());
    }

    @Test void fpsAndRepeatedTimestampsCannotAccelerateSourceUpdates() {
        for (int fps : new int[]{20,30,60,144,240}) {
            var c=new SourceWeaponCursorController();
            var p=new SourceWeaponCursorRegistry.Profile(2,false);
            var first=c.advance(1,"10001",1,41002,p,0,true,false);
            assertEquals(first,c.advance(1,"10001",1,41002,p,0,true,false));
            for (int i=1;i<=fps;i++) c.advance(1,"10001",1,41002,p,i*1000.0/fps,true,false);
            var result=c.advance(1,"10001",1,41002,p,1000,true,false);
            assertEquals(3,result.phase());
            assertEquals(1,result.glowScale());
        }
    }

    @Test void carrierHistorySurvivesSelectionButNeverLeaksToAnotherEntity() {
        var c=new SourceWeaponCursorController();
        var p=new SourceWeaponCursorRegistry.Profile(1,false);
        c.advance(1,"10001",0,41001,p,0,true,false);
        assertEquals(3,c.advance(1,"10001",0,41001,p,200,true,false).phase());
        c.advance(1,"10001",1,41002,p,200,false,false);
        assertEquals(3,c.advance(1,"10001",0,41001,p,200,true,false).phase());
        assertEquals(1,c.advance(2,"10001",0,41001,p,200,false,false).phase());
    }

    @Test void scopeUsesSeparateNativeCarrierAndDoesNotAnimateHiddenNormalCursor() {
        var c=new SourceWeaponCursorController();
        var p=new SourceWeaponCursorRegistry.Profile(2,true);
        c.advance(1,"10001",1,41002,p,0,false,false);
        assertEquals(9,c.advance(1,"10001",1,41002,p,1000,true,true).type());
        assertEquals(1,c.advance(1,"10001",1,41002,p,1000,false,false).phase());
    }

    @Test void restrictionTintAndNativeBlinkAreNotAmmoGuesses() {
        var s = state(2);
        s.primaryAllowed(false);
        s.update(false);
        var snap = s.snapshot(false);
        assertEquals(0xFF0000, snap.sprites().getFirst().rgb());
        var warning = snap.sprites().getLast();
        assertEquals(257, warning.u());
        assertEquals(397, warning.v());
        assertEquals(460, warning.centerY());
        assertEquals(247, warning.alpha());
        assertEquals(0xFFFFFF, warning.rgb());
        for (int i = 1; i < 32; i++) s.update(false);
        assertEquals(0, s.snapshot(false).warningAlpha());
        s.update(false);
        assertEquals(8, s.snapshot(false).warningAlpha());
        s.primaryAllowed(true);
        s.update(false);
        assertEquals(8, s.snapshot(false).warningAlpha()); // inactive warning freezes
        assertEquals(0xFFFFFF, s.snapshot(false).sprites().getFirst().rgb());
    }

    @Test void type8RearmsAfterSixtyOneIdleUpdatesOrAcquisition() {
        var s = state(8);
        s.funnelResult(false);
        for (int i = 0; i < 60; i++) s.update(false);
        assertFalse(s.snapshot(false).funnelAccepted());
        assertEquals(65, s.snapshot(false).sprites().getLast().u());
        s.update(false);
        assertTrue(s.snapshot(false).funnelAccepted());
        assertEquals(0, s.snapshot(false).warningAlpha());
        s.funnelResult(false);
        s.update(true); // phase1->2 has not reached the phase2 branch yet
        assertFalse(s.snapshot(false).funnelAccepted());
        s.update(true);
        assertTrue(s.snapshot(false).funnelAccepted());
        s.update(true); s.update(true); // reach phase3 before restriction/rejection event
        s.primaryAllowed(false);
        s.funnelResult(false);
        s.update(false);
        assertTrue(s.snapshot(false).primaryAllowed());
        assertEquals(0xFF0000, s.snapshot(false).sprites().getFirst().rgb());
    }

    @Test void repeatedLatchedFunnelResultCannotDefeatInternalRearm() {
        var c = new SourceWeaponCursorController();
        var p = new SourceWeaponCursorRegistry.Profile(8, false);
        c.advance(1, "14004", 2, 42072, p, 0, false, false, 1, false);
        var snap = c.advance(1, "14004", 2, 42072, p, 1050, false, false, 1, false);
        assertTrue(snap.funnelAccepted());
        assertTrue(c.advance(1, "14004", 2, 42072, p, 1100, false, false, 1, false).funnelAccepted());
        assertFalse(c.advance(1, "14004", 2, 42072, p, 1100, false, false, 2, false).funnelAccepted());
        c.advance(1, "14004", 0, 42070, p, 1100, false, false, 3, true);
        assertTrue(c.advance(1, "14004", 2, 42072, p, 1100, false, false, 3, true).funnelAccepted());
    }
}
