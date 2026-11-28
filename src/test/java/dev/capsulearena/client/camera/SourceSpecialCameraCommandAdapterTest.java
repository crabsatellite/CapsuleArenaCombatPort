package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraCommandAdapterTest {
    private static SourceSpecialCameraStateMachine camera() {
        return new SourceSpecialCameraStateMachine(
                new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1));
    }

    @Test void everyAttributedCallPassesTheTypedLuaTinkerConsumer() {
        AtomicInteger count = new AtomicInteger();
        for (var weapon : SourceSpecialCameraRegistry.root().weapons().values()) {
            for (var role : weapon.roles().values()) {
                var state = camera();
                for (var call : role.calls()) {
                    SourceSpecialCameraCommandAdapter.apply(call, state,
                            (sourceId, size) -> 0, 0.25f);
                    count.incrementAndGet();
                }
            }
        }
        assertEquals(19534, count.get());
    }

    @Test void ballBranchDomainsRemainExplicitAndSelectable() {
        var role = SourceSpecialCameraRegistry.profile(43028).roles().get("ranged");
        assertEquals("BallSpecialAttack", role.function());
        var first = role.calls().stream().filter(call -> call.pc() == 58).findFirst().orElseThrow();
        var second = role.calls().stream().filter(call -> call.pc() == 329).findFirst().orElseThrow();
        var state = camera();
        SourceSpecialCameraCommandAdapter.apply(first, state, (id, size) -> 0, 0);
        assertEquals(Math.toRadians(45), state.snapshot().rotationRadians(), 1e-7);
        SourceSpecialCameraCommandAdapter.apply(second, state, (id, size) -> size - 1, 0);
        assertEquals(Math.toRadians(240), state.snapshot().rotationRadians(), 2e-7);
    }

    @Test void anInvalidChoiceCannotSilentlySelectAnotherSourceBranch() {
        var call = SourceSpecialCameraRegistry.profile(43028).roles().get("ranged")
                .calls().stream().filter(value -> value.pc() == 58).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () ->
                SourceSpecialCameraCommandAdapter.apply(call, camera(), (id, size) -> size, 0));
    }

    @Test void luaTinkerMissingFloatBecomesZeroAndExtraArgumentsAreIgnored() {
        var posEx = SourceSpecialCameraRegistry.profile(43004).roles().get("ranged")
                .calls().stream().filter(value -> value.api().equals("SetCameraPosEx")
                        && value.arguments().size() == 1).findFirst().orElseThrow();
        var state = camera();
        SourceSpecialCameraCommandAdapter.apply(posEx, state, (id, size) -> 0, 0);
        assertEquals(0.0f, state.snapshot().targetRate());
        assertTrue(state.snapshot().targetActive());
        state.advanceSourceUpdate();
        assertEquals(state.snapshot().target().z(), state.snapshot().position().z(), 4e-5f);
        assertTrue(state.snapshot().targetActive());
        for (int step = 0; step < 3 && state.snapshot().targetActive(); step++) {
            state.advanceSourceUpdate();
        }
        assertFalse(state.snapshot().targetActive());

        var extra = SourceSpecialCameraRegistry.root().weapons().values().stream()
                .flatMap(weapon -> weapon.roles().values().stream())
                .flatMap(role -> role.calls().stream())
                .filter(value -> value.api().equals("SetCameraPos")
                        && value.arguments().size() == 2).findFirst().orElseThrow();
        SourceSpecialCameraCommandAdapter.apply(extra, state, (id, size) -> 0, 0);
        assertEquals(extra.arguments().get(0).getAsJsonObject().get("x").getAsFloat(),
                state.snapshot().position().x());
    }
}
