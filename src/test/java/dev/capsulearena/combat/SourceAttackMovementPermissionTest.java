package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceAttackMovementPermissionTest {
    @Test void ordinaryRangedMovingShotKeepsMobilityButStaticShotDoesNot() {
        assertTrue(SourceAttackMovementPermission.locked(AttackState.RANGE_ATTACK,0));
        assertFalse(SourceAttackMovementPermission.locked(AttackState.RANGE_ATTACK,1));
        assertFalse(SourceAttackMovementPermission.locked(AttackState.RANGE_ATTACK,2));
    }
    @Test void scopeMeleeSpecialAndVictimLocksCannotBeBypassedWithMovingShot() {
        for(var state:new AttackState[]{AttackState.SNIPING,AttackState.SNIPER_ATTACK,AttackState.MELEE_ATTACK,
                AttackState.SPECIAL_RANGED_ATTACK,AttackState.SPECIAL_MELEE_COMBO,AttackState.KNOCKDOWN,
                AttackState.HURT_FLINCH,AttackState.SPECIAL_HURT,AttackState.STUNNED,AttackState.GUARDING})
            assertTrue(SourceAttackMovementPermission.locked(state,1),state.name());
    }
    @Test void idleAndNormalRecoveryReleaseTheActionLock() {
        for(var state:new AttackState[]{AttackState.IDLE,AttackState.RANGE_RECOVERY,AttackState.MELEE_RECOVERY})
            assertFalse(SourceAttackMovementPermission.locked(state,0));
    }
}
