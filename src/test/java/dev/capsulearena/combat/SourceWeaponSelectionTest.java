package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponSelectionTest {
    @Test void absentAndEmptyFunnelDestinationCannotReleaseMeleeButEmptyRifleCanBeSelected() {
        assertFalse(SourceWeaponSelection.admitsDestination(null));
        assertFalse(SourceWeaponSelection.admitsDestination(WeaponSlot.disabled()));
        var funnel=new WeaponSlot(WeaponType.FUNNEL,WeaponRank.C,1,10,1,1,1,
                java.util.Map.of(),WeaponHitType.UNKNOWN,WeaponDeliveryKind.FUNNEL);
        assertTrue(SourceWeaponSelection.admitsDestination(funnel));funnel.consumeAmmo();
        assertFalse(SourceWeaponSelection.admitsDestination(funnel));
        var rifle=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,10,1,1,1,
                java.util.Map.of(),WeaponHitType.UNKNOWN,WeaponDeliveryKind.BEAM);
        rifle.consumeAmmo();assertTrue(SourceWeaponSelection.admitsDestination(rifle));
    }
    @Test void sheathIsAContactWindowNotAnAlwaysAllowedAnimationCancel() {
        assertTrue(SourceWeaponSelection.canSheathMelee(AttackState.MELEE_ATTACK,7));
        assertFalse(SourceWeaponSelection.canSheathMelee(AttackState.MELEE_ATTACK,0));
        for(var state:AttackState.values())if(state!=AttackState.MELEE_ATTACK)
            assertFalse(SourceWeaponSelection.canSheathMelee(state,7));
    }
    @Test void onlyChangingToOneUsesSwapAndNeverUsesAUniversalFixedTimer() {
        assertTrue(SourceWeaponSelection.playSwap(2, 0, 1));
        assertFalse(SourceWeaponSelection.playSwap(0, 0, 1));
        assertFalse(SourceWeaponSelection.playSwap(0, 1, 1));
        for (int state : new int[]{11, 12, 13})
            assertFalse(SourceWeaponSelection.playSwap(2, 0, state));
        var unit14004 = SourceWeaponSelection.swap("14004");
        assertEquals("13916", unit14004.animation());
        assertTrue(unit14004.present());
        assertEquals(ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(unit14004.frames(), 3), unit14004.ticks());
    }
    @Test void shootingOutIsASelectionAnimationNotAnAmmoRequestOrActorLifetime() {
        assertTrue(SourceWeaponSelection.playFunnelOut(true, false, 1, 1));
        assertFalse(SourceWeaponSelection.playFunnelOut(false, false, 1, 1));
        assertFalse(SourceWeaponSelection.playFunnelOut(true, false, 12, 1));
        assertFalse(SourceWeaponSelection.playFunnelOut(true, false, 13, 1));
        assertFalse(SourceWeaponSelection.playFunnelOut(true, false, 11, 2));
        assertTrue(SourceWeaponSelection.playFunnelOut(true, true, 1, 2));
        assertTrue(SourceWeaponSelection.immediatelyNeutral("20022"));
        assertTrue(SourceWeaponSelection.immediatelyNeutral("20023"));
        assertFalse(SourceWeaponSelection.immediatelyNeutral("14004"));
    }
    @Test void shootingOutDoesNotTakeTheNativeState14MovementBranch() {
        assertFalse(SourceWeaponSelection.takesMovementControl(14));
        for (int state : new int[]{1, 2, 3, 9, 11})
            assertTrue(SourceWeaponSelection.takesMovementControl(state));
    }
}
