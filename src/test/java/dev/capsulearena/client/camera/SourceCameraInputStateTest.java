package dev.capsulearena.client.camera;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.test.NativeInputLatchOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceCameraInputStateTest {
    @Test void nativeComboVisibilityIsNotAnAliasForCameraInput() {
        var s = new SourceCameraInputState();
        s.transition(AttackState.IDLE, AttackState.SPECIAL_MAP_WEAPON_COMBO);
        s.beginMapCombo();
        assertFalse(s.cursorVisible());
        s.firstMapAttackPoint();
        assertTrue(s.enabled());
        assertFalse(s.cursorVisible());
        s.transition(AttackState.SPECIAL_MAP_WEAPON_COMBO, AttackState.IDLE);
        assertTrue(s.cursorVisible());
        s.transition(AttackState.IDLE, AttackState.SPECIAL_RUSH_COMBO);
        assertTrue(s.enabled());
        assertFalse(s.cursorVisible());
        s.transition(AttackState.SPECIAL_RUSH_COMBO, AttackState.HURT_FLINCH);
        assertTrue(s.cursorVisible());
        s.transition(AttackState.HURT_FLINCH, AttackState.SPECIAL_MELEE_ATTACK);
        assertTrue(s.cursorVisible());
    }
    @Test void nativeSettersMatchIncludingRepeatedDisableAndEnableWithoutScaleReset() throws Exception {
        assertEquals(96,NativeInputLatchOracle.verify(Path.of(".")));
    }
    @Test void hurtGuardAndIdleAreNotInventedEnableProducers() {
        var s=new SourceCameraInputState();s.disable();s.setScale(18);
        s.transition(AttackState.IDLE,AttackState.GUARD_START);assertFalse(s.enabled());assertEquals(18,s.scale());
        s.transition(AttackState.GUARD_START,AttackState.HURT_FLINCH);assertFalse(s.enabled());
        s.transition(AttackState.HURT_FLINCH,AttackState.IDLE);assertFalse(s.enabled());
        s.transition(AttackState.RANGE_ATTACK,AttackState.IDLE);assertEquals(18,s.scale());
        s.transition(AttackState.MELEE_TRACKING,AttackState.MELEE_ATTACK);assertEquals(18,s.scale());
        s.transition(AttackState.MELEE_ATTACK,AttackState.IDLE);assertEquals(18,s.scale());
    }
    @Test void scopeReleaseInitAndMapFirstPointRetainTheNativeOrder() {
        var s=new SourceCameraInputState();s.transition(AttackState.IDLE,AttackState.SNIPING);assertEquals(18,s.scale());
        s.transition(AttackState.SNIPING,AttackState.SNIPER_ATTACK);assertEquals(18,s.scale());
        s.transition(AttackState.SNIPER_ATTACK,AttackState.IDLE);assertEquals(1,s.scale());
        s.beginMapCombo();assertFalse(s.enabled());assertEquals(18,s.scale());int cleared=s.disableSequence();
        s.firstMapAttackPoint();assertTrue(s.enabled());assertEquals(18,s.scale());assertEquals(cleared,s.disableSequence());
        s.endMapCombo();assertTrue(s.enabled());assertEquals(1,s.scale());
    }
    @Test void rushPrepareComboAndReleaseDoNotInventCameraInputOrZoomSetters() {
        var enabled=new SourceCameraInputState();
        enabled.transition(AttackState.IDLE,AttackState.SPECIAL_RUSH_ATTACK);
        enabled.transition(AttackState.SPECIAL_RUSH_ATTACK,AttackState.SPECIAL_RUSH_COMBO);
        enabled.transition(AttackState.SPECIAL_RUSH_COMBO,AttackState.IDLE);
        assertTrue(enabled.enabled());assertEquals(1,enabled.scale());
        var retained=new SourceCameraInputState();retained.disable();retained.setScale(18);
        int sequence=retained.disableSequence();
        retained.transition(AttackState.IDLE,AttackState.SPECIAL_RUSH_ATTACK);
        retained.transition(AttackState.SPECIAL_RUSH_ATTACK,AttackState.SPECIAL_RUSH_COMBO);
        retained.transition(AttackState.SPECIAL_RUSH_COMBO,AttackState.IDLE);
        assertFalse(retained.enabled());assertEquals(18,retained.scale());
        assertEquals(sequence,retained.disableSequence());
    }
}
