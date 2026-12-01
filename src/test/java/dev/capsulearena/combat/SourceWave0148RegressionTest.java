package dev.capsulearena.combat;

import dev.capsulearena.movement.SourceDirectionalInput;
import dev.capsulearena.movement.SourceMovementAnimationRate;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SourceWave0148RegressionTest {
    @Test
    void shaderPackModelUsesTrianglesWithoutQuadSortAndDispatchesTriangleEmitter() throws Exception {
        String renderTypes = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/render/ArenaRenderTypes.java"));
        assertTrue(renderTypes.contains("VertexFormat.Mode.TRIANGLES, 1536, false, false"),
                "shader-pack RenderTypes must use Mode.TRIANGLES with sortOnUpload=false");

        String emitter = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/render/ArenaVertexEmitter.java"));
        assertTrue(emitter.contains("public static void emitTriangleGroup("));
        assertTrue(emitter.contains("if (quad) {"));

        String renderer = Files.readString(Path.of(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("ArenaVertexEmitter.emitTriangleGroup("));
    }

    @Test
    void subTickDirectionalTransitionsPreserveFastFlicksAndDoubleTaps() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        input.minecraftPollSubsteps(1,
                SourceDirectionalInput.FORWARD, SourceDirectionalInput.FORWARD,
                0, 0,
                0, 0);
        assertFalse(input.snapshot().boosting());
        var s1 = input.minecraftPollSubsteps(2,
                SourceDirectionalInput.FORWARD, SourceDirectionalInput.FORWARD,
                0, SourceDirectionalInput.FORWARD,
                0, SourceDirectionalInput.FORWARD);
        assertTrue(s1.boosting(), "sub-50ms first tap must still arm double-tap boost");

        SourceDirectionalInput flick = new SourceDirectionalInput();
        flick.minecraftPoll(1, true, false, false, false);
        assertEquals(SourceDirectionalInput.RUN, flick.snapshot().command());
        var afterFlick = flick.minecraftPollSubsteps(2,
                0, SourceDirectionalInput.FORWARD,
                0, 0,
                SourceDirectionalInput.FORWARD, SourceDirectionalInput.FORWARD);
        assertTrue(afterFlick.boosting(), "intra-tick W release + repress must enter BOOST");
    }

    @Test
    void sniperAttackExitDoesNotReleaseJumpHoldAndRunRateScalesWithSpeed() {
        assertEquals(SourceAttackJumpHold.Kind.NONE,
                SourceAttackJumpHold.onTransition(AttackState.SNIPER_ATTACK, AttackState.IDLE, 0, false).kind());
        assertEquals(1.0f, SourceMovementAnimationRate.runRateFromMinecraftSpeed(0.0), 1.0E-6f);
        assertTrue(SourceMovementAnimationRate.runRateFromMinecraftSpeed(0.36) > 1.0f);
    }
}
