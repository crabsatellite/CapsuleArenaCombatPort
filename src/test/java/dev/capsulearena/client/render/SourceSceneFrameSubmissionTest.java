package dev.capsulearena.client.render;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSceneFrameSubmissionTest {
    @Test void factoryAfterEntityCollectionCanSubmitWithoutASecondWorldTick(){
        var frame=new SourceSceneFrameSubmission();frame.beginFrame();
        frame.recordRendererInvocation(10); // Earlier entity-pass object.
        assertFalse(frame.needsSubmission(10));
        assertTrue(frame.needsSubmission(-1_000_000)); // Later OBS factory.
        frame.recordRendererInvocation(-1_000_000);
        assertFalse(frame.needsSubmission(-1_000_000));
    }
    @Test void newFrameAndOwnedResetRetireOnlySubmissionMemory(){
        var frame=new SourceSceneFrameSubmission();frame.recordRendererInvocation(7);
        frame.beginFrame();assertTrue(frame.needsSubmission(7));
        frame.recordRendererInvocation(7);frame.clear();assertTrue(frame.needsSubmission(7));
    }
    @Test void actualStageHooksFollowFactoriesAndRetainCullingAndBirthInterpolation()throws Exception{
        String stage=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/ArenaCinematicStageRenderer.java"));
        assertTrue(stage.indexOf("SourceCinematicTargetEffects.flushBeforeEffects()")
                <stage.indexOf("SourceCinematicMissiles.renderUnsubmitted("));
        String normal=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        assertTrue(normal.contains("camera,partialTick,sceneBuffers,event.getFrustum(),null"));
        String missile=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/SourceCinematicMissiles.java"));
        assertTrue(missile.contains("object.setOldPosAndRot();mc.level.addEntity(object)"));
        assertTrue(missile.contains("dispatcher.shouldRender(object,frustum,eye.x,eye.y,eye.z)"));
        assertFalse(missile.contains("setRemaining"),"draw scheduling cannot extend the native countdown");
    }
}
