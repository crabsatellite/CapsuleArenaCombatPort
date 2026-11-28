package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementTransformReleaseTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void everyTransformExitRunsTheCommitOnReleaseHook() throws IOException {
        String source = movementFsmSource();

        for(String method:new String[]{"private void transitionInternal(MovementState next)","private void forceTransitionTo(MovementState next)"}){
            int start=source.indexOf(method),release=source.indexOf("releaseTransformBeforeExit(next);",start),
                    install=source.indexOf("currentState = next;",start);
            assertTrue(start>=0&&release>start&&install>release,"transform release must precede replacement, even with harmless entry guards");
        }
        assertTrue(source.contains("if (!transformCommitted) {\n            runtimeBridge.commitTransformTarget();"));
        assertTrue(source.contains("runtimeBridge.finishTransformVisual();"));
        assertTrue(source.contains("transformReleaseHandled = true;"));
    }

    @Test
    void animationCompletionReturnsDirectlyToWaitWithoutFixedRecovery() throws IOException {
        String source = movementFsmSource();

        assertTrue(source.contains("transformAnimationClock.advanceSourceUpdate()"));
        assertTrue(source.contains("if (completed) {\n            waitInit();\n        }"));
        assertTrue(source.contains("public void transformRecoveryInit() {\n        waitInit();\n    }"));
        assertTrue(source.contains("public void transformRecoveryUpdate()"));
    }

    @Test
    void boostDashCanEnterTheAuthenticatedTransformConsumer() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/movement/MovementState.java")).replace("\r\n","\n");

        assertTrue(source.contains("case WAIT, BOOST_END, THRUST_START, THRUST_DASH,\n                     TRANSFORM, HURT"));
    }

    private static String movementFsmSource() throws IOException {
        return Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/movement/MovementFSM.java")).replace("\r\n","\n");
    }
}
