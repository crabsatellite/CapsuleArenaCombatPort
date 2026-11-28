package dev.capsulearena.test;

import dev.capsulearena.vfx.SourceSwordLightGeometry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Diagnostic retention only, no game, GL, invented pixels or gameplay pass. */
class SubmissionAttributionTraceTest {
    private static void withAdmission(Runnable check){
        String enabled=System.getProperty("capsulearena.tests.enabled");
        String scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP);
        try{
            System.setProperty("capsulearena.tests.enabled","true");
            System.setProperty(ArenaScenarioTests.SCENARIOS_PROP,ArenaSwordLightAdmissionClientTest.SCENARIO);
            ArenaStreakSubmissionTrace.beginWorldFrame();check.run();
        }finally{
            if(enabled==null)System.clearProperty("capsulearena.tests.enabled");else System.setProperty("capsulearena.tests.enabled",enabled);
            if(scenario==null)System.clearProperty(ArenaScenarioTests.SCENARIOS_PROP);else System.setProperty(ArenaScenarioTests.SCENARIOS_PROP,scenario);
            ArenaStreakSubmissionTrace.beginWorldFrame();
        }
    }
    private static SourceSwordLightGeometry empty(){return new SourceSwordLightGeometry(1,.9f,-1,-1,true);}
    @Test void admissionDoesNotDiscardSubBlockGeometry(){withAdmission(()->{
        ArenaStreakSubmissionTrace.sword(37,"test-texture",empty());
        var rows=ArenaStreakSubmissionTrace.frame().getAsJsonArray();assertEquals(1,rows.size());
        assertEquals(37,rows.get(0).getAsJsonObject().get("owner").getAsInt());
        assertEquals(0,rows.get(0).getAsJsonObject().get("edgeBlocks").getAsDouble());
        assertEquals(0,ArenaStreakSubmissionTrace.retention().getAsJsonObject().get("minimumEdgeBlocks").getAsInt());
    });}
    @Test void overflowIsVisibleAndNextWorldFrameResetsAllCounters(){withAdmission(()->{
        var geometry=empty();for(int i=0;i<4097;i++)ArenaStreakSubmissionTrace.sword(37,"test-texture",geometry);
        var retention=ArenaStreakSubmissionTrace.retention().getAsJsonObject();
        assertEquals(4096,retention.get("retained").getAsInt());assertEquals(1,retention.get("discarded").getAsInt());
        assertEquals(4097,retention.getAsJsonObject("observedByKind").get("sword-light").getAsInt());
        ArenaStreakSubmissionTrace.beginWorldFrame();retention=ArenaStreakSubmissionTrace.retention().getAsJsonObject();
        assertEquals(0,retention.get("retained").getAsInt());assertEquals(0,retention.get("discarded").getAsInt());
        assertTrue(retention.getAsJsonObject("observedByKind").isEmpty());
    });}
}
