package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraScriptVmTest {
    private static final Object ACTOR = new Object();
    private static final Object CAMERA = new Object();
    private static final Object GAME = new Object();

    private static SourceSpecialCameraStateMachine camera() {
        return new SourceSpecialCameraStateMachine(
                new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1));
    }

    @Test void ballLocalAndTargetLocalBranchesExecuteDifferentExactCameraBlocks() {
        var program = SourceSpecialCameraRegistry.profile(43028).roles().get("ranged");

        var localCamera = camera();
        var local = new BallRuntime(true, false);
        var localResult = new SourceSpecialCameraScriptVm().execute(
                program, local, localCamera, (id, size) -> size - 1,
                0.0f, 2000);
        assertTrue(localResult.returned());
        assertEquals(List.of(43, 50, 58), localResult.cameraCallPcs());
        assertEquals(1, local.customState);
        assertEquals(500, local.timer);
        assertEquals(0.0f, localCamera.snapshot().position().x());
        assertEquals(200.0f, localCamera.snapshot().position().y());
        assertEquals(-250.0f, localCamera.snapshot().position().z());
        assertEquals(Math.toRadians(315), localCamera.snapshot().rotationRadians(), 2e-7);

        var targetCamera = camera();
        var target = new BallRuntime(false, true);
        var targetResult = new SourceSpecialCameraScriptVm().execute(
                program, target, targetCamera, (id, size) -> size - 1,
                0.0f, 2000);
        assertTrue(targetResult.returned());
        assertEquals(List.of(83, 90, 96), targetResult.cameraCallPcs());
        assertEquals(Math.toRadians(135), targetCamera.snapshot().rotationRadians(), 2e-7);
    }

    @Test void instructionBudgetFailsClosedInsteadOfHangingOnAProgramLoop() {
        var program = SourceSpecialCameraRegistry.profile(43028).roles().get("ranged");
        assertThrows(IllegalStateException.class, () ->
                new SourceSpecialCameraScriptVm().execute(program,
                        new BallRuntime(true, false), camera(), (id, size) -> 0,
                        0.0f, 10));
    }

    private static final class BallRuntime implements SourceSpecialCameraScriptVm.Runtime {
        private final boolean local, targetLocal;
        private int customState, timer;
        private BallRuntime(boolean local, boolean targetLocal) {
            this.local = local; this.targetLocal = targetLocal;
        }
        @Override public Object actor() { return ACTOR; }
        @Override public Object callGlobal(String name, List<Object> arguments) {
            return switch (name) {
                case "GetCamera" -> CAMERA;
                case "GetGameInterface" -> GAME;
                default -> null;
            };
        }
        @Override public Object callMethod(Object receiver, String name,
                                           List<Object> arguments) {
            return switch (name) {
                case "GetCurCombo" -> 0.0;
                case "IsLocalPlayer" -> local;
                case "IsTargetLocalPlayer" -> targetLocal;
                case "GetCustomState" -> (double) customState;
                case "SetCustomState" -> {
                    customState = ((Number) arguments.get(0)).intValue(); yield null;
                }
                case "SetCheckTimer" -> {
                    timer = ((Number) arguments.get(0)).intValue(); yield null;
                }
                case "GetCheckTimer" -> false;
                case "SetRenderAimPoint" -> null;
                default -> null;
            };
        }
    }
}
