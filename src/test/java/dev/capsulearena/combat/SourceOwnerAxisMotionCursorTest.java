package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceOwnerAxisMotionCursorTest {
    @Test void rateAndMotionInOneCrossingPreserveTheWholeAdvanceThenNextRate() {
        var profile = new SourceActionTiming.Profile("model", "action", "ani", List.of(
                new SourceActionTiming.Control(0,0,17,.2f),
                new SourceActionTiming.Control(1,1,15,10),
                new SourceActionTiming.Control(1,2,16,-3),
                new SourceActionTiming.Control(2,3,27,5)));
        var plan = SourceActionTiming.resolve(profile,4,2);
        assertEquals(List.of(1,1),plan.motions().subList(0,2).stream()
                .map(SourceActionTiming.Motion::sourceUpdate).toList());
        assertTrue(plan.motions().get(2).sourceUpdate()>3);
        var cursor = new SourceOwnerAxisMotionCursor(plan);
        assertEquals(plan.motions().subList(0,2),cursor.advanceMinecraftTick());
        cursor.cancel();assertTrue(cursor.advanceMinecraftTick().isEmpty());
    }
    @Test void realRx78ContinuationUsesLiteralForwardDistancesOncePerAction() {
        var profile = SourceActionControlRegistry.get("0209","atk01_stay1","7357");
        assertNotNull(profile);
        var plan = SourceActionTiming.resolve(profile,26,1.3f);
        assertEquals(List.of(3f,5f,10f,10f,7f,5f,3f),plan.motions().stream()
                .map(SourceActionTiming.Motion::distanceRaw).toList());
        assertTrue(plan.motions().stream().allMatch(m->m.type()==15));
        var cursor=new SourceOwnerAxisMotionCursor(plan);
        int count=0;float raw=0;
        for(int tick=0;tick<plan.durationTicks20()+4;tick++) for(var motion:cursor.advanceMinecraftTick()) {
            count++;raw+=motion.distanceRaw();
        }
        assertEquals(7,count);assertEquals(43,raw);
        assertTrue(cursor.advanceMinecraftTick().isEmpty());
    }
    @Test void eventsBeyondTheAniAndChildControlsNeverBecomeOwnerWrites() {
        var profile=new SourceActionTiming.Profile("m","a","i",List.of(new SourceActionTiming.Control(10,0,15,100)));
        assertTrue(SourceActionTiming.resolve(profile,3,1).motions().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new SourceActionTiming.Control(0,0,2,3));
        assertThrows(IllegalArgumentException.class,()->new SourceOwnerAxisMotionCursor(null));
    }

    @Test void allOrdinaryNonMeleeMotionBindingsKeepTheirLiteralSignedStreams() {
        String[][] identities={{"2218","atk01_stay03","11709"},{"4494","atk03_stay","11709"},
                {"5551","atk03_stay","35786"},{"3245","atk05_stay","33150"},
                {"15877","atk04_stay01","7375"},{"16617","atk05_stay01","5956"}};
        int[] frames={43,43,51,36,21,61},counts={10,10,12,11,7,5};
        float[] rates={2.4f,2f,2.5f,1.5f,1.8f,2f},totals={128,128,115,113,-320,-75};
        for(int i=0;i<identities.length;i++) {
            var id=identities[i];var profile=SourceActionControlRegistry.get(id[0],id[1],id[2]);
            assertNotNull(profile);var plan=SourceActionTiming.resolve(profile,frames[i],rates[i],true);
            assertNotNull(plan);assertEquals(counts[i],plan.motions().size());
            assertEquals(totals[i],plan.motions().stream().mapToDouble(SourceActionTiming.Motion::distanceRaw).sum());
            var cursor=new SourceOwnerAxisMotionCursor(plan);int consumed=0;double raw=0;
            for(int tick=0;tick<plan.durationTicks20()+3;tick++)for(var motion:cursor.advanceMinecraftTick()) {
                consumed++;raw+=motion.distanceRaw();
            }
            assertEquals(counts[i],consumed);assertEquals(totals[i],raw);
            assertTrue(cursor.advanceMinecraftTick().isEmpty());
        }
        var cannon=SourceActionTiming.resolve(SourceActionControlRegistry.get("16617","atk05_stay01","5956"),61,2f);
        assertEquals(1,cannon.motions().getFirst().sourceUpdate(),"frame-zero recoil is not deferred to a guessed release point");
        assertTrue(cannon.firstFactoryTick20()>2,"recoil and later beam birth are independent source events");
    }

    @Test void stopDelayPausesTenFollowingAdvancesAndRestoresTheChangeAniEntryRate() {
        var id=SourceActionControlRegistry.get("2218","atk01_stay03","11709");
        var plan=SourceActionTiming.resolve(id,43,2.4f,true);assertNotNull(plan);
        int stop=plan.tickAtFrame(27);assertTrue(stop>0);
        // Locate the actual source update, not its rounded Minecraft tick.
        int start=plan.frameSourceUpdates().get(27);
        float held=plan.delayedFrameAtSourceUpdates(start);
        for(int u=start+1;u<=start+10;u++)assertEquals(held,plan.delayedFrameAtSourceUpdates(u));
        assertEquals(0,plan.delayedRateAtSourceUpdates(start+9));
        assertEquals(2.4f,plan.delayedRateAtSourceUpdates(start+10));
        assertTrue(plan.delayedFrameAtSourceUpdates(start+11)>held);
        var hypothetical=new SourceActionTiming.Profile("m","a","i",List.of(
                new SourceActionTiming.Control(0,0,17,2),new SourceActionTiming.Control(2,1,18,1)));
        var p=SourceActionTiming.resolve(hypothetical,6,1,true);
        assertTrue(p.delayedRates().contains(0f));
        assertEquals(1.0f, p.delayedRateAtSourceUpdates(4),
                "C59700 restores C571F0's action-entry rate, not C56020's +464 live snapshot");
    }

    @Test void sameAniWriterDuringStopUpdatesTheLiveSlotAndActionEntryCache() {
        var profile = new SourceActionTiming.Profile("m", "a", "i", List.of(
                new SourceActionTiming.Control(1, 0, 17, 2.0f),
                new SourceActionTiming.Control(2, 1, 18, 3.0f)));
        var cursor = new SourceOwnerAxisMotionCursor(profile, 12, 1.0f);
        while (cursor.packedStopState() == 0) cursor.advanceSourceUpdateReceipt();
        assertEquals(0.0f, cursor.rate());
        assertEquals(1.0f, cursor.cachedActionRate());

        cursor.writeExternalRate(4.0f);
        assertEquals(4.0f, cursor.cachedActionRate(),
                "C571F0 writes param3 to the selected action-entry cache after BF2980");
        var written = cursor.advanceSourceUpdateReceipt();
        assertTrue(written.frame() > written.previousFrame(),
                "BF27B0 writes the retained raw slot even while STOP state remains armed");
        assertEquals(4.0f, written.rate());

        cursor.advanceSourceUpdateReceipt();
        var expired = cursor.advanceSourceUpdateReceipt();
        assertEquals(4.0f, expired.rate(),
                "STOP expiry restores the current C571F0 action-entry cache");
        assertEquals(4.0f, cursor.cachedActionRate());
    }

    @Test void retainedSameAniRateWriterKeepsFrameAndDoesNotReplayPriorControls() {
        var profile = new SourceActionTiming.Profile("m", "a", "i", List.of(
                new SourceActionTiming.Control(0, 0, 15, 7),
                new SourceActionTiming.Control(1, 1, 12, 1),
                new SourceActionTiming.Control(4, 2, 12, 2)));
        var cursor = new SourceOwnerAxisMotionCursor(profile, 8, 1.0f);
        var first = cursor.advanceSourceUpdateReceipt();
        assertEquals(.5f, first.frame());
        assertEquals(List.of(7f), first.motions().stream()
                .map(SourceActionTiming.Motion::distanceRaw).toList());

        cursor.writeExternalRate(2.0f);
        var second = cursor.advanceSourceUpdateReceipt();
        assertEquals(1.5f, second.frame());
        assertEquals(2.0f, second.rate());
        assertTrue(second.motions().isEmpty(), "same-ANI rate writes cannot replay frame-zero motion");
        assertEquals(List.of(1), second.messages().stream()
                .map(SourceActionTiming.Message::value).toList());
        assertEquals(1, cursor.externalWriterSerial());
    }

    @Test void nonLoopTerminalReceiptRepeatsWithoutRestartingTheRawClock() {
        var cursor = new SourceOwnerAxisMotionCursor(
                new SourceActionTiming.Profile("m", "a", "i", List.of()), 2, 2.0f);
        var terminal = cursor.advanceSourceUpdateReceipt();
        assertTrue(terminal.finished());
        assertEquals(1.0f, terminal.frame());
        for (int i = 0; i < 4; i++) {
            var repeated = cursor.advanceSourceUpdateReceipt();
            assertTrue(repeated.finished());
            assertEquals(1.0f, repeated.previousFrame());
            assertEquals(1.0f, repeated.frame());
        }
    }

    @Test void replicatedAdmissionDoesNotReplayAlreadyConsumedControls() {
        var profile = new SourceActionTiming.Profile("m", "a", "i", List.of(
                new SourceActionTiming.Control(0, 0, 15, 7),
                new SourceActionTiming.Control(1, 1, 12, 1),
                new SourceActionTiming.Control(3, 2, 15, 9)));
        var cursor = new SourceOwnerAxisMotionCursor(profile, 8,
                new SourceOwnerAxisMotionCursor.Snapshot(
                        4, 2.0f, 1.0f, 1.0f, 0, 0, 0));
        var receipt = cursor.advanceSourceUpdateReceipt();
        assertTrue(receipt.messages().isEmpty());
        assertTrue(receipt.motions().isEmpty(),
                "late client admission must not replay frame-zero/frame-one writes");
        while (cursor.frame() < 3.0f) {
            receipt = cursor.advanceSourceUpdateReceipt();
        }
        assertEquals(List.of(9.0f), receipt.motions().stream()
                .map(SourceActionTiming.Motion::distanceRaw).toList());
    }

    @Test void newerSnapshotFastForwardsWithoutEmittingHistoryAndMissedWriterIsAdopted() {
        var profile = new SourceActionTiming.Profile("m", "a", "i", List.of(
                new SourceActionTiming.Control(0, 0, 15, 7),
                new SourceActionTiming.Control(5, 1, 15, 11)));
        var cursor = new SourceOwnerAxisMotionCursor(profile, 12, 1.0f);
        cursor.advanceSourceUpdateReceipt();
        cursor.reconcile(new SourceOwnerAxisMotionCursor.Snapshot(
                8, 4.0f, 1.5f, 1.5f, 0, 0, 2));
        assertEquals(8, cursor.sourceUpdate());
        assertEquals(4.0f, cursor.frame());
        assertEquals(2, cursor.externalWriterSerial());
        var next = cursor.advanceSourceUpdateReceipt();
        assertTrue(next.motions().isEmpty());
        assertEquals(4.75f, next.frame(), 1e-6);
    }
}
