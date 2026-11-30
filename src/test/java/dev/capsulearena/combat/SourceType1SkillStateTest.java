package dev.capsulearena.combat;

import java.util.List;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceType1SkillStateTest {
    @Test void all720ObservedUnchangedNativePodRowsMatchTheJavaKernel() throws Exception {
        var stream = getClass().getClassLoader().getResourceAsStream("source/type1_server_skill_native.csv");
        assertNotNull(stream, "missing audited native POD witness, not a Minecraft/client receipt");
        var state = new SourceType1SkillState();
        int previousId=-1, previousSlot=-1, rows=0;
        try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.US_ASCII))) {
            for (String line; (line=reader.readLine()) != null;) {
                if (!line.startsWith("sample,")) continue;
                var r = line.split(",");
                int id=Integer.parseInt(r[1]), slot=Integer.parseInt(r[2]), step=Integer.parseInt(r[3]);
                var refs = new java.util.ArrayList<Integer>(List.of(0,0,0,0));refs.set(slot,id);
                if (id!=previousId || slot!=previousSlot) {state.clear();previousId=id;previousSlot=slot;}
                int sp=Integer.parseUnsignedInt(r[4]),hp=Integer.parseUnsignedInt(r[5]),maximum=Integer.parseUnsignedInt(r[6]);
                int before=Integer.parseInt(r[7]),after=Integer.parseInt(r[8]),action=Integer.parseInt(r[9]),predicate=Integer.parseInt(r[10]);
                assertEquals(before,(state.mask()>>slot)&1,line);
                assertEquals(predicate==1,SourceType1SkillState.profile(id).admitsHp(hp,maximum),line);
                var edges=state.onSpOperation(refs,sp,hp,maximum);
                assertEquals(after,(state.mask()>>slot)&1,line);
                assertEquals(action,edges.isEmpty()?0:edges.getFirst().actionRaw(),line);
                assertTrue(edges.size()<=1,line);
                assertEquals(step,rows%12,line);rows++;
            }
        }
        assertEquals(720,rows);
    }

    @Test void allThirteenProfilesAndFortyFourFormsRequireRealSpEdges() {
        assertEquals(44, SourceType1SkillState.forms().size());
        assertEquals(13, SourceType1SkillState.forms().stream().map(SourceType1SkillState.Form::skillId).distinct().count());
        for (var form : SourceType1SkillState.forms()) {
            var p = SourceType1SkillState.profile(form.skillId());
            var refs = form.slot() == 0 ? List.of(p.skillId()) : List.of(0, p.skillId());
            var state = new SourceType1SkillState();
            int maximum = 10_000;
            // Native integer percentage includes the entire floor bucket.
            int admittedHp = p.activationValueRaw() * 100 + 99;
            assertTrue(state.onSpOperation(refs, form.spThreshold() - 1, admittedHp, maximum).isEmpty());
            var enter = state.onSpOperation(refs, form.spThreshold(), admittedHp, maximum);
            assertEquals(List.of(new SourceType1SkillState.Transition(form.slot(), p.skillId(), 2)), enter, form.unitId());
            assertEquals(1 << form.slot(), state.mask());
            assertTrue(state.onSpOperation(refs, form.spThreshold(), admittedHp, maximum).isEmpty());
            // Merely changing the supplied HP variable does not invoke this
            // evaluator. On its next actual invocation the predicate is
            // reevaluated even if the supplied SP happens to be unchanged.
            // Whether every zero-delta SP producer invokes it is separate.
            assertEquals(1 << form.slot(), state.mask());
            assertEquals(List.of(new SourceType1SkillState.Transition(form.slot(), p.skillId(), 1)),
                    state.onSpOperation(refs, form.spThreshold(), maximum, maximum));
            assertTrue(state.onSpOperation(refs, form.spThreshold(), maximum, maximum).isEmpty());
            assertEquals(1, state.onSpOperation(refs, form.spThreshold(), admittedHp, maximum).size());
            assertEquals(1, state.onSpOperation(refs, form.spThreshold() - 1, admittedHp, maximum).size());
        }
    }

    @Test void positiveRoutesAreAbsoluteTargetsAndHaveNoManualKeyGates() {
        for (var form : SourceType1SkillState.forms()) {
            var enter = new SourceType1SkillState.Transition(form.slot(), form.skillId(), 2);
            var notification = SourceType1SkillState.route(enter, false, 0, 1, form.unitId(), form.targetUnitId());
            assertNotNull(notification, form.unitId());
            assertEquals(form.targetUnitId(), notification.targetUnitId());
            assertTrue(notification.alternateBank());
            assertTrue(notification.automatic());
            assertNull(SourceType1SkillState.route(enter, true, 0, 1, form.unitId(), form.targetUnitId()));
            var leave = new SourceType1SkillState.Transition(form.slot(), form.skillId(), 1);
            notification = SourceType1SkillState.route(leave, true, 0, 1, form.unitId(), form.targetUnitId());
            assertNotNull(notification);
            assertEquals(form.unitId(), notification.targetUnitId());
            assertFalse(notification.alternateBank());
            assertNull(SourceType1SkillState.route(leave, false, 0, 1, form.unitId(), form.targetUnitId()));
            assertNull(SourceType1SkillState.route(leave, true, 0, 0, form.unitId(), form.targetUnitId()));
        }
    }

    @Test void nativeExcludedIdsAndRoomSevenDoNotBecomeNameBasedAutomaticTransforms() {
        for (int id : List.of(70087, 70115)) {
            var p = SourceType1SkillState.profile(id);
            assertNotNull(p);
            assertEquals(0, p.battleModeRaw());
            var state = new SourceType1SkillState();
            var edges = state.onSpOperation(List.of(id), 10000, 1, 10000);
            assertEquals(1, edges.size());
            assertNull(SourceType1SkillState.route(edges.getFirst(), false, 0, 1, "base", "alternate"));
        }
        var state = new SourceType1SkillState();
        var refs = List.of(0, 70068);
        var edge = state.onSpOperation(refs, 20000, 1, 10000).getFirst();
        assertNull(SourceType1SkillState.route(edge, false, 7, 1, "17017", "17018"));
        assertTrue(state.onSpOperation(refs, 20000, 1, 10000).isEmpty(), "refusal does not rewind server latch");
        assertNull(SourceType1SkillState.route(edge, false, 0, 1, "17017", ""));
    }

    @Test void savedAndPairedBindingsDoNotReplayActivationOrForceDeployedAlternateBack() {
        var state = new SourceType1SkillState();
        var refs = List.of(0, 70068);
        state.restore(refs, 2);
        assertEquals(2, state.mask());
        assertTrue(state.onSpOperation(refs, 20000, 6000, 10000).isEmpty());
        state.restore(refs, 0);
        assertEquals(0, state.mask());
        assertTrue(state.onSpOperation(refs, 0, 10000, 10000).isEmpty(), "no inactive->inactive return notification");
        state.restore(refs, 0xff);
        assertEquals(2, state.mask());
        state.clear();
        assertEquals(0, state.mask());
    }

    @Test void hpPredicateUsesNativeIntegerArithmeticNotFloatingApproximationOrClientHealingLatch() {
        var p = SourceType1SkillState.profile(70068);
        assertEquals(70, p.activationValueRaw());
        assertTrue(p.admitsHp(7099, 10000));
        assertFalse(p.admitsHp(7100, 10000));
        assertFalse(p.admitsHp(1, 0));
        assertTrue(p.admitsHp(0, 10000), "server HP predicate has no client hp-positive gate");
        assertTrue(p.admitsHp(-1, 1), "low product -100 is unsigned DIV then signed comparison");
        assertFalse(p.admitsHp(-1, 100), "unsigned quotient42949671 is above threshold");
        var state = new SourceType1SkillState();
        state.restore(List.of(70068), 1);
        assertTrue(state.onSpOperation(List.of(70068), 0, 0, 10000).isEmpty());
        assertEquals(1, state.mask(), "outer evaluator skips dead Type2 and retains latch even below SP");
        assertEquals(List.of(new SourceType1SkillState.Transition(0,70068,1)),
                state.onSpOperation(List.of(70068),0,1,10000));
    }

    @Test void everySlotIsEvaluatedBeforeDispatchAndKeepsAscendingPhysicalOrder() {
        var state = new SourceType1SkillState();
        assertEquals(List.of(new SourceType1SkillState.Transition(0,70068,2),
                        new SourceType1SkillState.Transition(1,70077,2)),
                state.onSpOperation(List.of(70068,70077), 20000, 1, 10000));
        assertEquals(3, state.mask());
        assertEquals(List.of(new SourceType1SkillState.Transition(0,70068,1),
                        new SourceType1SkillState.Transition(1,70077,1)),
                state.onSpOperation(List.of(70068,70077), 0, 1, 10000));
        state.restore(List.of(0,0,0,70068),8);
        assertTrue(state.onSpOperation(List.of(0,0,0,70068),0,1,10000).isEmpty());
        assertEquals(8,state.mask(),"fourth PartSpLevel0 slot is skipped, not a fabricated40000 tier");
    }

    @Test void type0Type4AndType6VisualMode1ProfilesFollowServerEvaluatorPredicates() {
        var type0 = new SourceType1SkillState.Profile(900001, 0, 0, 0, 1, 0);
        assertTrue(type0.admits(10000, 10000, () -> false));
        assertTrue(type0.admits(1, 10000, () -> false));

        var type4 = new SourceType1SkillState.Profile(900002, 4, 0, 0, 1, 0);
        assertFalse(type4.admits(10000, 10000, () -> false));
        assertTrue(type4.admits(10000, 10000, () -> true));

        var type6 = new SourceType1SkillState.Profile(900003, 6, 0, 0, 1, 0);
        assertTrue(type6.admits(0, 10000, () -> false));

        assertNull(SourceType1SkillState.profile(71285));
        assertNull(SourceType1SkillState.profile(71296));
        if (SourceSkillVisualTypes.visualTypeRaw(71284) == 1) {
            var p71284 = SourceType1SkillState.profile(71284);
            assertNotNull(p71284);
            assertEquals(2, p71284.activationTypeRaw());
            assertEquals(70, p71284.activationValueRaw());
            assertEquals(1, p71284.battleModeRaw());
        }
        if (SourceSkillVisualTypes.visualTypeRaw(71224) == 1) {
            var p71224 = SourceType1SkillState.profile(71224);
            assertNotNull(p71224);
            assertEquals(4, p71224.activationTypeRaw());
            assertEquals(1, p71224.battleModeRaw());
            var state = new SourceType1SkillState();
            assertTrue(state.onSpOperation(List.of(0, 71224), 20000, 10000, 10000, () -> false).isEmpty());
            var enter = state.onSpOperation(List.of(0, 71224), 20000, 10000, 10000, () -> true);
            assertEquals(List.of(new SourceType1SkillState.Transition(1, 71224, 2)), enter);
            var leave = state.onSpOperation(List.of(0, 71224), 20000, 10000, 10000, () -> false);
            assertEquals(List.of(new SourceType1SkillState.Transition(1, 71224, 1)), leave);
        }
    }
}
