package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceEmitterControlStateTest {
    @Test void softEndShrinksTheLiveRangeButNotTheDescriptorAndRestoreClearsIt() {
        var state = new SourceEmitterControlState(false, true, true, .2f, 2);
        state.setForcedEnd(); state.advance(.1f);
        assertEquals(0, state.minimum()); assertEquals(1.8f, state.maximum());
        assertTrue(state.respawn()); assertTrue(state.autoReset());
        state.reset(); assertTrue(state.timeDecay()); assertEquals(2, state.maximum());
        state.forcedRestore(); assertFalse(state.timeDecay()); assertEquals(.2f, state.minimum());
    }
    @Test void hardEndChangesFlagsWithoutResettingTheParticleLifetimeRange() {
        var state = new SourceEmitterControlState(false, true, true, .2f, 2);
        state.forcedEnd(); state.advance(10);
        assertTrue(state.autoDestroy()); assertFalse(state.autoReset()); assertFalse(state.respawn());
        assertEquals(.2f, state.minimum()); assertEquals(2, state.maximum());
        state.forcedRestore(); assertFalse(state.autoDestroy()); assertTrue(state.autoReset()); assertTrue(state.respawn());
    }
    @Test void nativeExitOptionsAndIncomingMaskAreIndependent() {
        var exits = new SourceObsEffectExitPolicy.Exit[]{SourceObsEffectExitPolicy.Exit.DETACH,
                SourceObsEffectExitPolicy.Exit.FORCED_END, SourceObsEffectExitPolicy.Exit.SET_FORCED_END,
                SourceObsEffectExitPolicy.Exit.FORCED_END};
        for (int option = 0; option < 4; option++) {
            assertEquals(exits[option], SourceObsEffectExitPolicy.select(false, false, true, true, option));
            assertEquals(SourceObsEffectExitPolicy.Exit.RETAIN, SourceObsEffectExitPolicy.select(false, true, true, true, option));
            assertEquals(SourceObsEffectExitPolicy.Exit.RETAIN, SourceObsEffectExitPolicy.select(true, false, true, true, option));
            assertEquals(SourceObsEffectExitPolicy.Exit.RETAIN, SourceObsEffectExitPolicy.select(false, false, false, true, option));
            assertEquals(SourceObsEffectExitPolicy.Exit.RETAIN, SourceObsEffectExitPolicy.select(false, false, true, false, option));
        }
    }
}
