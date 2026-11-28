package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Static observer-wiring boundary only; not actual lifecycle/visual proof. */
class HurtRecoveryDiagnosticsContractTest {
    private String source()throws Exception{return Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalHitReactionTest.java"));}
    @Test void diagnosticSamplesActualStateWithoutSupplyingARepair()throws Exception{
        String all=source(),body=all.substring(all.indexOf("private static void observeServerReaction"),all.indexOf("private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound"));
        for(String read:new String[]{"getSourceServerHurtStateRaw()","getSourceServerHurtSinceSeconds()","getSourceReactionStage()","getSourceReactionOpacityCounter()","clock.sample()"})assertTrue(body.contains(read),read);
        for(String write:new String[]{"setCurrentSourceUnitStatus(","setSourceServerHurtRecordForGameTest(","setSourceServerHurtClockForGameTest(",".writeState(",".acceptNormalStatus(",".restore(",".advance("})assertFalse(body.contains(write),write);
    }
    @Test void subscriptionsAreScopedAndSamplingErrorsRemainVisible()throws Exception{
        String all=source();assertTrue(all.contains("reactionObservation.watch(observedVictim.victim())"));assertTrue(all.contains("reactionObservation.close()"));
        assertTrue(all.contains("EVENT_BUS.unregister(HURT_OBSERVER)"));assertTrue(all.contains("observationEpoch"));assertTrue(all.contains("closingObservation.failures()!=0"));
        assertTrue(all.contains("serverObservationFailure"));assertTrue(all.contains("bounded server reaction observation overflow"));
        assertTrue(all.contains("watch==observedVictim"));assertTrue(all.contains("long epoch=watch.epoch()"));
        assertTrue(all.contains("if(!observationFence.isDone())return null"));assertTrue(all.contains("observationFence.join()"));
        assertTrue(all.indexOf("observationFence.join()")<all.indexOf("closingObservation.failures()!=0"));
        assertTrue(all.contains("serverObserverFenceCompleted"));
    }
    @Test void artifactsSeparateRootOpacityChannelsFromStatusAndServerRecord()throws Exception{
        String all=source();for(String field:new String[]{"serverReactionObservations","opacity368","opacity388","submittedModelOpacity","distanceOpacity","statusRaw","opacityCounter","actualReactionClock","ordinaryPersistentBlinkRootCauseProven"})assertTrue(all.contains('"'+field+'"'),field);
        assertTrue(all.contains("passive existing source callback and EntityTickEvent.Post snapshots"));
    }
}
