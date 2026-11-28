package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.animation.obs.ObsDataStore;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceObsEffectDetachPolicyTest {
    @Test void parentAndExactNodeAreRequiredWithoutAPathOrOldBoneGate() {
        assertTrue(SourceObsEffectDetachPolicy.mayDetach(true,true));
        assertFalse(SourceObsEffectDetachPolicy.mayDetach(false,true));
        assertFalse(SourceObsEffectDetachPolicy.mayDetach(true,false));
        assertFalse(SourceObsEffectDetachPolicy.mayDetach(false,false));
    }
    @Test void realUnit11126ModelGlobalTwinFilesAreDistinctSourceResourceObjects() throws Exception {
        var store=ObsDataStore.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod"))));
        var global=store.getGlobalScript();
        var left=store.getSourceResource(global,0);var right=store.getSourceResource(global,1);
        assertEquals("Fxrs\\0127.zfx",left.path());assertEquals(left.path(),right.path());
        assertNotEquals(left.index(),right.index());
        assertTrue(left.global());assertTrue(right.global());
    }
    @Test void knownDescriptorLookupFailureCannotFallThroughToFilenameDetach() throws Exception {
        String processor=Files.readString(Path.of("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
        assertTrue(processor.contains("MechVfx.detachPreparedObsEffect(entity, modelOwner(entity), descriptor.index(), store, event.boneName)"));
        assertTrue(processor.contains("selected != null ? selected : MechVfx.detachObsEffect"));
        String mech=Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        int begin=mech.indexOf("public static Integer detachPreparedObsEffect");
        int end=mech.indexOf("public static int detachObsEffect",begin);
        String exact=mech.substring(begin,end);
        assertFalse(exact.contains("equalsIgnoreCase"));
        assertFalse(exact.contains("effectPath"));
        assertTrue(exact.contains("bankEntry.setValue(new SavedObsModel"));
        assertTrue(exact.contains("table.asset().hasSourceNodeExact(requestedNode)"));
    }
    @Test void childAndNamedGlobalEventsDoNotInventDetachCases() {
        for(int index:new int[]{-1001,-2,-1,0,3}) {
            assertEquals(index==-1,SourceObsEffectDetachPolicy.isModelEvent(index,false));
            assertEquals(index<0,SourceObsEffectDetachPolicy.isModelEvent(index,true));
        }
    }
}
