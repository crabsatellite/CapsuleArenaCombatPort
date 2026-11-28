package dev.capsulearena.animation.obs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObsRuntimeBridgeContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void obsProcessorHasRuntimeBridgeAndNoTodos() throws IOException {
        String source = source();

        assertTrue(source.contains("public interface RuntimeBridge"));
        assertTrue(source.contains("setRuntimeBridge(RuntimeBridge bridge)"));
        assertFalse(source.contains("TODO:"));
    }

    @Test
    void obsProcessorRoutesRendererAndMixerOwnedEventsToBridge() throws IOException {
        String source = source();

        assertTrue(source.contains("runtimeBridge.setNodeVisible(entity, event.boneName, false)"));
        assertTrue(source.contains("runtimeBridge.setNodeVisible(entity, event.boneName, true)"));
        assertTrue(source.contains("runtimeBridge.applyMaterial(entity, (int)event.paramY,(int)event.paramZ"));
        assertTrue(source.contains("runtimeBridge.applyTexture(entity, event.resourceIndex, texPath)"));
        assertTrue(source.contains("runtimeBridge.applyScale(entity, event.resourceIndex"));
        assertTrue(source.contains("runtimeBridge.applyRotation(entity, event.resourceIndex"));
        assertTrue(source.contains("runtimeBridge.applyPosition(entity, event.resourceIndex"));
        assertTrue(source.contains("runtimeBridge.applyDirectionalMove(entity, type, event.resourceIndex, event.paramX)"));
        assertTrue(source.contains("runtimeBridge.applyFade(entity, event.paramX, event.paramY, event.paramZ)"));
        assertTrue(source.contains("runtimeBridge.setPlayRate(entity, event.paramX)"));
        assertTrue(source.contains("runtimeBridge.scheduleStop(entity, (int) event.paramX)"));
        assertTrue(source.contains("runtimeBridge.addEventDelay(entity, event.paramX)"));
    }

    @Test
    void obsProcessorKeepsGeneratedEffectAndSoundPathsAsConcreteRuntime() throws IOException {
        String source = source();

        assertTrue(source.contains("MechVfx.attachObsEffect"));
        assertTrue(source.contains("MechVfx.detachObsEffect"));
        assertTrue(source.contains("MechVfx.loadObsEffectDefinition("));
        assertTrue(source.contains("ModSounds.SOURCE_SOUNDS"));
        assertTrue(source.contains("SourceObsSoundInstance.playResource("));
        String audio=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/audio/SourceObsSoundInstance.java"));
        assertTrue(audio.contains("SourceObsSoundInstance instance = new SourceObsSoundInstance(event,x,y,z)"));
        assertTrue(source.contains("sourceEvent, store, obsData, slot"));
        // 0x00C56720: the distance event selects its sound by the truncated first float.
        assertTrue(source.contains("runtimeBridge.setSoundDistance(entity, event.resourceSlotIndex()"));
        assertTrue(Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/ClientSetup.java"))
                .contains("SourceObsSoundInstance.setSoundDistance"));
        String projectile = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertTrue(projectile.contains("AnimEventType.VOLUME"),
                "actor OBS volume events must be consumed by the production renderer");
        assertTrue(projectile.contains("AnimEventType.VOLUME_DIST"),
                "actor OBS distance events must be consumed by the production renderer");
        assertTrue(projectile.contains("\"actor\", currentObsStore, action, event.resourceSlotIndex()"),
                "actor parameter events must resolve their own local index in the owning model table");
        assertTrue(projectile.contains("SourceObsSoundInstance.clearEntity(entityId)"),
                "actor parameter aliases must be removed at the entity removal fence");
        assertTrue(audio.contains("attenuation=Attenuation.NONE"),
                "OBS source-world gain adapter must not also use vanilla16-block attenuation");
    }

    private static String source() throws IOException {
        return Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
    }
    /** Source wiring only, not a real-client dispatch or sound-timing pass. */
    @Test void optionalSelectionObserverSeesTheActualQueryBeforeRowsAndCannotReplaceThem() throws IOException {
        String source=source();int start=source.indexOf("private List<ObsAnimationData.FrameEvent> processFrameObserved");
        String ingress=source.substring(start,source.indexOf("/** Immutable result",start));
        assertTrue(ingress.contains("dispatchSelected(entity, selectFrame(entity,obsData,store,frame,prevFrame,terminal),beforeRowDispatch)"));
        assertTrue(source.contains("action.queryFrameEvents(previous,frame,terminal)"));
        start=source.indexOf("private List<ObsAnimationData.FrameEvent> dispatchSelected");
        String method=source.substring(start,source.indexOf("/** The bank owns",start));
        int query=method.indexOf("var rows = selection.rows()");
        int observed=method.indexOf("beforeRowDispatch.accept(");int dispatched=method.indexOf("for (var row : rows)");
        assertTrue(query>=0&&observed>query&&dispatched>observed);
        assertTrue(method.contains("catch(RuntimeException rejected)"));
        assertTrue(method.contains("SourceReactionRenderCapture.freezeSelectedRows(obsData,rows)"));
        assertTrue(method.contains("dispatchEvent(entity, event, obsData, store, false)"));
        assertTrue(method.contains("return rows"));
    }
}
