package dev.capsulearena.client.camera;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import dev.capsulearena.test.NativeCameraZoomOracle;
import dev.capsulearena.combat.AttackState;
import static org.junit.jupiter.api.Assertions.*;
class NativeCameraZoomDifferentialTest {
    @Test void originalVirtualSetterAndFullTransitionWindowsMatchBitForBit() throws Exception {
        assertEquals(1536,NativeCameraZoomOracle.verify(Path.of("")));
    }
    @Test void scopedShotReleaseAndReentrySurviveSameTickStateCoalescing() {
        var state=new SourceCameraInputState();
        state.transition(AttackState.IDLE,AttackState.SNIPING);
        assertTrue(state.scoped());assertEquals(1,state.scopeSequence());
        state.transition(AttackState.SNIPING,AttackState.SNIPER_ATTACK);
        state.transition(AttackState.SNIPER_ATTACK,AttackState.SNIPING);
        assertTrue(state.scoped());assertEquals(5,state.scopeSequence());
        state.transition(AttackState.SNIPING,AttackState.IDLE);
        assertFalse(state.scoped());assertEquals(6,state.scopeSequence());
    }
    @Test void mapSlowAimIsNotAProducerOfSniperZoom() {
        var state=new SourceCameraInputState();state.beginMapCombo();
        assertEquals(18,state.scale());assertFalse(state.scoped());assertEquals(0,state.scopeSequence());
        state.firstMapAttackPoint();assertFalse(state.scoped());
        state.endMapCombo();assertFalse(state.scoped());
    }
}
