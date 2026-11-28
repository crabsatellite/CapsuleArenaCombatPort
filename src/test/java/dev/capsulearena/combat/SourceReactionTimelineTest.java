package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionTimeline.Stage.*;

class SourceReactionTimelineTest {
    @Test void interruptedHurtOrFallingOrHeldRetiresOnlyAniWithoutInventingNormalOrTail() {
        for (var interrupted : List.of(HURT, FALLING, HELD)) {
            var clock = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001",
                    interrupted == HURT ? "hurt_melee" : "knockdown"), interrupted != HURT);
            while (clock.sample().stage() != interrupted) clock.advance(false);
            var before = clock.sample();
            var exited = clock.exitMovementOwner();
            assertEquals(DETACHED, exited.stage()); assertFalse(exited.movementLocked());
            assertEquals(-1, exited.tailUpdates()); assertEquals(before.opacityCounter(), exited.opacityCounter());
            for (int i = 0; i < 360; i++) clock.advance(true);
            assertEquals(DETACHED, clock.sample().stage());
            assertEquals(before.frame(), clock.sample().frame());
            assertFalse(clock.statusClock().normalRequested());
            assertEquals(before.opacityCounter() + (interrupted == HURT ? 0 : 360), clock.sample().opacityCounter());
        }
    }
    @Test void interruptedGetupTransfersIndependentSixtyTailAndRepeatedExitDoesNotRestartIt() {
        var clock = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001", "knockdown"), true);
        while (clock.sample().stage() != GETUP) clock.advance(true);
        float interruptedFrame = clock.sample().frame();
        clock.exitMovementOwner(); assertEquals(TAIL, clock.sample().stage());
        for (int i = 0; i < 59; i++) { clock.exitMovementOwner(); clock.advance(true); }
        assertEquals(1, clock.sample().tailUpdates()); assertFalse(clock.sample().movementLocked());
        int counter = clock.sample().opacityCounter(); clock.advance(false);
        assertEquals(DONE, clock.sample().stage()); assertTrue(clock.statusClock().normalRequested());
        assertEquals(counter, clock.sample().opacityCounter()); assertEquals(interruptedFrame, clock.sample().frame());
    }
    @Test void independentTailOnlyConsumesKnockdownOrRespawnStatusUpdates() {
        var clock = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001", "knockdown"), true);
        while (clock.sample().stage() != GETUP) clock.advance(true);
        clock.exitMovementOwner(); int counter = clock.sample().opacityCounter();
        for (int i = 0; i < 100; i++) clock.advance(false, false);
        assertEquals(60, clock.sample().tailUpdates()); assertEquals(counter, clock.sample().opacityCounter());
        for (int i = 0; i < 60; i++) clock.advance(false, true);
        assertEquals(DONE, clock.sample().stage());
    }
    @Test void rendererUsesIndependentReplicatedCounterInsteadOfReplayingRetiredReactionAni() throws Exception {
        String r=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int begin=r.indexOf("int counter = entity.getSourceReactionOpacityCounter();");
        assertTrue(begin > 0);
        assertTrue(r.substring(begin, begin+350).contains("SourceModelRootOpacityRuntime.factorForCounter(counter)"));
    }
    @Test void unit10001HoldsActualMarkerThenResumesSameClipAndExpiresNativeTail() {
        var profile = SourceReactionTimeline.get("10001", "knockdown");
        var c = new SourceReactionTimeline.Clock(profile, true);
        while (c.sample().stage() != HELD) c.advance(false);
        assertEquals(10f, c.sample().frame()); assertEquals(0, c.sample().rate());
        assertEquals(1, c.sample().holdUpdates());
        for (int i = 0; i < 118; i++) c.advance(false);
        assertEquals(HELD, c.sample().stage()); assertEquals(119, c.sample().holdUpdates());
        int markerCounter = c.sample().opacityCounter();
        c.advance(false);
        assertEquals(HELD, c.sample().stage()); assertEquals(0, c.sample().rate(),
                "hold120 queues state13; enter/rate1 waits for the next dispatcher");
        c.advance(false);
        assertEquals(GETUP, c.sample().stage()); assertEquals(1, c.sample().rate());
        assertEquals(10f, c.sample().frame()); assertSame(profile, c.profile());
        while (c.sample().stage() != TAIL) c.advance(false);
        assertFalse(c.sample().movementLocked()); assertEquals(50f, c.sample().frame());
        assertEquals(60, c.sample().tailUpdates()); assertTrue(c.sample().opacityCounter() > markerCounter);
        for (int i = 0; i < 59; i++) c.advance(false);
        assertEquals(TAIL, c.sample().stage()); assertEquals(1, c.sample().tailUpdates());
        int lastWaveCounter = c.sample().opacityCounter(); c.advance(false);
        assertEquals(DONE, c.sample().stage()); assertEquals(lastWaveCounter, c.sample().opacityCounter());
        assertEquals(1f, c.sample().opacity368(false), "NORMAL sync, not action retirement, restores opacity");
    }
    @Test void recoveryInputDoesNotSkipFallingButReleasesThePauseWithoutReplayingAnimation() {
        var c = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001", "knockdown_back"), true);
        for (int i = 0; i < 19; i++) c.advance(true);
        assertEquals(FALLING, c.sample().stage()); assertTrue(c.sample().movementLocked());
        c.advance(true);
        assertEquals(HELD, c.sample().stage()); assertEquals(-1, c.sample().resumeUpdate());
        c.advance(false);
        assertEquals(GETUP, c.sample().stage()); assertEquals(21, c.sample().resumeUpdate());
        assertEquals(10f, c.sample().frame()); c.advance(false); assertEquals(10.5f, c.sample().frame());
        assertTrue(c.sample().movementLocked());
    }
    @Test void hurtUsesLiteralRateAndCompletionQueuesWaitForTheNextDispatcher() {
        var profile = SourceReactionTimeline.get("10001", "hurt_melee");
        var c = new SourceReactionTimeline.Clock(profile, false);
        c.advance(true); assertEquals(.5f, c.sample().frame()); assertEquals(1.5f, c.sample().rate());
        for (int i = 0; i < 25; i++) c.advance(false);
        assertEquals(HURT, c.sample().stage()); c.advance(false); assertEquals(HURT, c.sample().stage());
        assertEquals(profile.frames()-1,c.sample().frame());
        c.advance(false); assertEquals(DONE, c.sample().stage());
        var repeated = new SourceReactionTimeline.Clock(profile, false);
        assertEquals(0, repeated.sample().frame()); assertTrue(repeated.sample().movementLocked());
    }
    @Test void originalSameFramePlayratePrecedesCallbackPauseAndResumeIsOne() {
        var c = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001", "knockdown_splash"), true);
        while (c.sample().stage() != HELD) c.advance(false);
        assertEquals(0, c.sample().rate());
        float paused = c.sample().frame(); assertTrue(paused >= 22 && paused < 22.26f);
        c.advance(true); assertEquals(HELD, c.sample().stage()); assertEquals(0,c.sample().rate());
        c.advance(false); assertEquals(GETUP, c.sample().stage()); assertEquals(1, c.sample().rate());
        assertEquals(paused, c.sample().frame());
    }
    @Test void epochReplayMatchesEverySourceUpdateAndInterpolationNeverUnpausesAFrame() {
        var profile = SourceReactionTimeline.get("10001", "knockdown");
        var c = new SourceReactionTimeline.Clock(profile, true);
        for (int update = 1; update <= 200; update++) {
            c.advance(update == 45);
            assertEquals(c.sample(), SourceReactionTimeline.atTicks(profile, true, update / 3.0, 46), "update " + update);
        }
        assertEquals(10f, SourceReactionTimeline.frameAtTicks(profile, true, 10.25, 45));
    }
    @Test void allAdmittedOrdinaryProfilesHaveBoundedClocksAndNoInventedGetupCarrier() {
        long ordinary = SourceReactionTimeline.profiles().values().stream().filter(p ->
                Set.of("hurt_melee", "knockdown", "knockdown_back").contains(p.action())).count();
        assertTrue(ordinary > 3000);
        for (var profile : SourceReactionTimeline.profiles().values()) {
            if (!Set.of("hurt_melee", "knockdown", "knockdown_back").contains(profile.action())) continue;
            var c = new SourceReactionTimeline.Clock(profile, profile.action().startsWith("knockdown"));
            for (int i = 0; i < 20_000 && c.sample().stage() != DONE; i++) c.advance(false);
            assertEquals(DONE, c.sample().stage(), profile.model() + "/" + profile.action());
            assertEquals(profile.frames() - 1, c.sample().frame());
        }
        assertNull(SourceReactionTimeline.get("invalid", "knockdown"));
        // 29 unit references share 27 distinct bank-qualified splash carriers;
        // historical 3174 must not collapse into its current numeric namesake.
        assertEquals(27, SourceReactionTimeline.profiles().values().stream().filter(p -> !p.supportedClock()).count());
    }
    @Test void replicatedCountsReproducePauseResumeTailWithoutWorldEpochs() {
        for(String action:List.of("hurt_melee","knockdown","knockdown_back"))for(int resume:new int[]{-1,45}) {
            var p=SourceReactionTimeline.get("10001",action);boolean ko=action.startsWith("knockdown");
            var clock=new SourceReactionTimeline.Clock(p,ko);
            for(int update=0;update<300;update++) {
                assertEquals(clock.sample(),SourceReactionTimeline.atSourceUpdates(p,ko,clock.sample().updates(),resume));
                clock.advance(update+1==resume-1);
            }
        }
        var p=SourceReactionTimeline.get("10001","knockdown");
        assertEquals(10,SourceReactionTimeline.frameAtSourceUpdates(p,true,30.75,45));
        assertThrows(IllegalArgumentException.class,()->SourceReactionTimeline.atSourceUpdates(p,true,Double.NaN,-1));
    }
    @Test void rendererCannotAgeReactionOrBlinkFromAnotherWorldClock() throws Exception {
        String r=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertFalse(r.contains("entity.level().getGameTime() - entity.getSourceReactionStartTick()"));
        assertTrue(r.contains("entity.getSourceReactionUpdates(),partialTick"));
    }
    @Test void foreignTerminalAndPauseCannotBeConsumedByReplacementAction() {
        var a = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true);
        SourceReactionTimeline.ModelReceipt receipt;
        do { receipt=a.advanceModelPhase(); } while(receipt.crossedControls().stream().noneMatch(c->c.type()==12&&c.message()==4));
        var b = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true);
        assertEquals(SourceReactionTimeline.MoveRequest.NONE,b.advanceMovePhase(receipt,false));
        assertEquals(FALLING,b.sample().stage()); assertEquals(0,b.sample().updates()); assertEquals(1,b.sample().rate());
        while(!receipt.finished())receipt=a.advanceModelPhase();
        var hurt = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","hurt_melee"),false);
        assertEquals(SourceReactionTimeline.MoveRequest.NONE,hurt.advanceMovePhase(receipt,false));
        assertTrue(hurt.sample().movementLocked());
    }
    @Test void playrateIsModelOwnedButMessagePauseIsMoveOwned() {
        var c = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown_splash"),true);
        SourceReactionTimeline.ModelReceipt receipt;
        do { receipt=c.advanceModelPhase(); } while(receipt.crossedControls().stream().noneMatch(x->x.type()==12&&x.message()==4));
        assertEquals(FALLING,c.sample().stage()); assertTrue(c.sample().rate()>0);
        assertEquals(SourceReactionTimeline.MoveRequest.NONE,c.advanceMovePhase(receipt,false));
        assertEquals(HELD,c.sample().stage()); assertEquals(0,c.sample().rate()); assertEquals(1,c.sample().holdUpdates());
    }
    @Test void sharedStatusSurvivesHurtReplacementAndNormalDoesNotReleaseMovement() {
        var status = new SourceReactionTimeline.StatusClock();
        status.beginGetupTail();
        for(int i=0;i<7;i++){status.beforeMove(true);status.afterMove(true);}
        var a = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","hurt_melee"),false,status);
        var b = new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","hurt_melee"),false,status);
        assertSame(a.statusClock(),b.statusClock()); assertEquals(7,b.sample().opacityCounter()); assertEquals(53,b.sample().tailUpdates());
        b.acceptNormalStatus(); assertTrue(b.sample().movementLocked()); assertEquals(7,status.counter()); assertEquals(-1,status.tailUpdates());
        new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true,status);
        assertEquals(0,status.counter()); assertEquals(-1,status.tailUpdates());
    }
    @Test void expiryLatchesStatusButCannotCancelAnActiveMovementOwner() {
        var status=new SourceReactionTimeline.StatusClock();status.beginGetupTail();
        var clock=new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","hurt_melee"),false,status);
        for(int i=0;i<60;i++){status.beforeMove(true);status.afterMove(true);}
        assertTrue(status.normalRequested());assertEquals(-1,status.tailUpdates());assertEquals(59,status.counter());
        clock.finishStatusPhase();assertTrue(clock.sample().movementLocked());
        new SourceReactionTimeline.Clock(SourceReactionTimeline.get("10001","knockdown"),true,status);
        assertTrue(status.normalRequested(),"KO entry must not clear +21B");assertEquals(0,status.counter());
        clock.acceptNormalStatus();assertFalse(status.normalRequested());assertTrue(clock.sample().movementLocked());
    }
    @Test void everyPackagedReactionActionHasAnExactRendererSlotIncludingRawThree() throws Exception {
        for(var profile:SourceReactionTimeline.profiles().values()){
            var slot=dev.capsulearena.data.AnimationSlot.fromId(profile.action());
            assertNotNull(slot,profile.model()+"/"+profile.action());
            assertEquals(profile.action(),slot.getId());
        }
        assertEquals(dev.capsulearena.data.AnimationSlot.HURT_SPECIAL,
                dev.capsulearena.data.AnimationSlot.fromId("hurt_special"));
        assertNull(dev.capsulearena.data.AnimationSlot.fromId("unknown-reaction"));
        String renderer=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("targetSlot=AnimationSlot.fromId(reactionPoseOwner.action())"),
                "all-carrier slot wiring only; actual raw3 draw is gated by hidden client");
    }
}
