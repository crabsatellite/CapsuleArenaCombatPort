package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ObsGlobalInitializationTest {
    private AnimEventDef event(int type) {
        var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,-1);bytes.putInt(4,type);return AnimEventDef.parse(bytes,0);
    }
    @Test void initializerIncludesNegativeZeroAndPositiveGroupsInMapOrder() {
        var groups=new LinkedHashMap<Integer,List<AnimEventDef>>();
        var last=event(20);var first=event(21);var second=event(10);var third=event(9);
        groups.put(5,List.of(last));groups.put(-2,List.of(first));groups.put(0,List.of(second,third));
        var global=new ObsAnimationData("Global_Script",0,groups);
        var sequence=global.initializationEvents();
        assertEquals(List.of(-2,0,0,5),sequence.stream().map(ObsAnimationData.InitializationEvent::sourceFrame).toList());
        assertEquals(List.of(0,0,1,0),sequence.stream().map(ObsAnimationData.InitializationEvent::ordinal).toList());
        assertSame(first,sequence.getFirst().event());assertSame(last,sequence.getLast().event());
        assertThrows(IllegalStateException.class,()->new ObsAnimationData("attack",0,groups).initializationEvents());
    }
    @Test void real1788ModelInitializesItsFrameZeroEffectAttachment() throws Exception {
        var store=ObsDataStore.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/1788.mod"))));
        var global=store.getGlobalScript();
        assertEquals(1,global.getEventsAtFrame(-1).size());
        assertEquals(3,global.initializationEvents().size());
        assertTrue(global.initializationEvents().stream().anyMatch(row->row.sourceFrame()==0
                && row.event().resolvedType()==AnimEventType.ATTACH_EFFECT_FORCED));
    }
}
