package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.AnimEventType;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceActorAnimationControlTest {
    @Test void defaultLoopsButAllFunnelWaitAndAttackAndSplitControlsDoNot() {
        assertTrue(SourceActorAnimationControl.looping("default",false));
        assertFalse(SourceActorAnimationControl.looping("funnel_wait",false));
        assertFalse(SourceActorAnimationControl.looping("funnel_atk",false));
        assertFalse(SourceActorAnimationControl.looping("default",true));
    }
    @Test void real1875ModelProgramsHalfRateAfterFrameZero() throws Exception {
        var bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/1875.mod")));
        var model=dev.capsulearena.format.ZoaModParser.parse(bytes,"1875.mod");
        var data=ObsDataStore.parse(bytes,model.getKudizOffset()).getAnimation("default");
        assertNotNull(data,"use the actual model loader's explicit Kudiz offset, not a heuristic scan");
        var rows=data.queryFrameEvents(0,1.5f,20);
        var rate=rows.stream().filter(r->r.event().resourceIndex==-1&&r.event().resolvedType()==AnimEventType.PLAYRATE).toList();
        assertEquals(1,rate.size());assertEquals(0,rate.getFirst().sourceFrame());assertEquals(.5f,rate.getFirst().event().paramX);
        assertEquals(2.25f,SourceModelSlotPlayback.advanceFrame(1.5f,.05f,.5f,20,true),1e-6f);
    }
    @Test void actorRuntimeUsesFloatQueryAndOrderedEventsWithoutLoopExit() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertTrue(source.contains("currentAction.queryFrameEvents(previousFrame,currentFrame,terminal)"));
        assertFalse(source.contains("if (currentFrame < lastObsFrame)"));
        assertFalse(source.contains("for (int frame = lastObsFrame + 1"));
        assertTrue(source.contains("List.of(row.event()), binding, row.sourceFrame(), row.ordinal()"));
        assertTrue(source.contains("mixer.getPrimary().setSpeed(event.paramX)"));
        assertTrue(source.contains("network-exit-catchup-adapter"),"do not hide the still-separate network adapter as original execution");
    }
    @Test void actorSubmissionDoesNotPretendCompositePoseHasOneClockFrame() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertTrue(source.contains("float activeClockFrame"));assertTrue(source.contains("float poseFrameLabel"));
        assertTrue(source.contains("animation.mixer.isTransitioning()"));
        assertTrue(source.contains("outgoing.getCurrentFrame(),outgoing.getWeight()"));
        String driver=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaActorObsClockClientTest.java"));
        assertTrue(driver.contains("owner.getCombatActionSequence()>requestSequence"));
        assertTrue(driver.contains("acceptedAttackBursts"));
        assertFalse(driver.contains("if(!ACTORS.isEmpty())ArenaRuntimeTests.releasePrimaryAttack()"));
    }
}
