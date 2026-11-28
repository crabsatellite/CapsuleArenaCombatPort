package dev.capsulearena.combat;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitHurtStateTest {
    @Test void rawZeroIsAHitDirectiveNotALiveUnitStatus() {
        assertEquals(SourceUnitHurtState.NO_REACTION,SourceUnitHurtState.fromSourceRaw(0));
        assertFalse(SourceUnitHurtState.NO_REACTION.synchronizesUnitStatus());
        assertFalse(SourceUnitHurtState.UNKNOWN.synchronizesUnitStatus());
        for(var state:SourceUnitHurtState.values())
            if(state!=SourceUnitHurtState.NO_REACTION&&state!=SourceUnitHurtState.UNKNOWN)
                assertTrue(state.synchronizesUnitStatus(),state.name());
    }
    @Test void entityRejectsNonSynchronizingDirectivesBeforeAnyStateOrWatchdogWrite() throws Exception {
        String text=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        int begin=text.indexOf("private void setCurrentSourceUnitStatus(");
        int guard=text.indexOf("!status.synchronizesUnitStatus()",begin);
        assertTrue(begin>=0&&guard>begin);
        assertTrue(guard<text.indexOf("sourceTransformNotifications.normalTransition",begin));
        assertTrue(guard<text.indexOf("entityData.set(CURRENT_UNIT_STATUS_RAW",begin));
        int end=text.indexOf("private void writeSourceServerHurtState(",begin);
        String clientMirror=text.substring(begin,end);
        assertFalse(clientMirror.contains("sourceServerHurtRecord."),
                "client pose directives must never write the independent server record");
        // This is a bridge contract, not a claim of actual client/GameTest execution.
    }
}
