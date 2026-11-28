package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCombatEpochTest {
    @Test void rateOnlyUpdatesCannotCreateANewActionOrReplayItsObs(){
        var command=new SourceCombatEpoch.Command("RANGE_ATTACK",0,1,"range_fire","25129");
        // Rate has no place in the semantic identity: changing its network
        // scalar cannot turn the same command into a new action. Do not loop
        // over unused rates and imply four distinct integration observations.
        assertEquals(java.util.List.of("state","combo","slot","token","animation"),
                java.util.Arrays.stream(SourceCombatEpoch.Command.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getName).toList());
        assertFalse(SourceCombatEpoch.changes(command,command,false));
    }
    @Test void realActionChangeOrRepeatedHurtStillStartsAFreshEpoch(){
        var a=new SourceCombatEpoch.Command("RANGE_ATTACK",0,1,"range_fire","25129");
        assertTrue(SourceCombatEpoch.changes(a,new SourceCombatEpoch.Command("IDLE",0,1,"idle",""),false));
        assertTrue(SourceCombatEpoch.changes(a,new SourceCombatEpoch.Command("RANGE_ATTACK",0,2,"range_fire","36700"),false));
        assertTrue(SourceCombatEpoch.changes(a,a,true));
    }
}
