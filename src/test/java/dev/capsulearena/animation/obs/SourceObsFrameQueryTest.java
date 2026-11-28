package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class SourceObsFrameQueryTest {
    @Test void everyCompleteOriginalQueryMatchesWithoutIntegerSentinels() throws Exception {
        int count=0;
        for(String line:Files.readAllLines(Path.of("build/native/obs-frame-query.stdout.csv"))) {
            String[] row=line.split(",");if(!row[0].equals("query"))continue;
            float previous=raw(row[2]),current=raw(row[3]),terminal=raw(row[4]);
            List<Integer> expected=java.util.Arrays.stream(row).skip(6).map(Integer::parseInt).toList();
            assertEquals(expected,IntStream.rangeClosed(-2,32)
                    .filter(key->SourceObsFrameQuery.includes(key,previous,current,terminal)).boxed().toList(),line);
            count++;
        }
        assertEquals(504,count);
    }

    @Test void ordinaryRowsKeepMultiplicityButNeverInitializeNegativeKeys() {
        var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,-1);bytes.putInt(4,10);var scale=AnimEventDef.parse(bytes,0);
        var data=new ObsAnimationData("wait_01",32,Map.of(-1,List.of(scale),0,List.of(scale,scale),1,List.of(scale),5,List.of(scale)));
        var first=data.queryFrameEvents(0,1.9f,1);
        assertEquals(List.of(0,0,1),first.stream().map(ObsAnimationData.FrameEvent::sourceFrame).toList());
        assertEquals(List.of(0,1,0),first.stream().map(ObsAnimationData.FrameEvent::ordinal).toList());
        assertTrue(data.queryFrameEvents(-1,32,32).isEmpty());
        assertTrue(data.queryFrameEvents(4.999f,0,5).isEmpty(),"wrap must not replay frame0 early");
        assertEquals(2,data.queryFrameEvents(0,0,5).size(),"paused zero-origin updates still query frame0");
        assertTrue(data.queryFrameEvents(.001f,.49f,5).isEmpty());
        assertEquals(2,data.queryFrameEvents(.0009f,0,5).size());
    }

    @Test void gadelazaWaitNegativeSelfScaleIsNotAnOrdinaryRuntimeEvent() throws Exception {
        var data=ObsDataStore.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/6388.mod")))).getAnimation("wait_01");
        assertTrue(data.getEventsAtFrame(-1).stream().anyMatch(e->e.resourceIndex==-1&&e.rawEventType==10
                &&e.paramX==.5f&&e.paramY==.5f&&e.paramZ==.5f));
        assertTrue(data.queryFrameEvents(0,32,32).stream().noneMatch(e->e.sourceFrame()<0));
        assertThrows(IllegalArgumentException.class,()->SourceObsFrameQuery.includes(0,Float.NaN,0,5));
    }
    private static float raw(String value){return Float.intBitsToFloat((int)Long.parseLong(value,16));}

    @Test void runtimeConsumesAdvanceFloatsForBothLayersAndDoesNotRewindChangedActions() throws Exception {
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("animState.obsPreviousAdvanceFrame = previousAnimationFrame;"));
        assertTrue(renderer.contains("float prevFrame = animState.obsPreviousAdvanceFrame;"));
        assertTrue(renderer.contains("float previous=state.sourceMovementObsPreviousAdvanceFrame;"));
        assertFalse(renderer.contains("int prevFrame = changedAnimation ? -1"));
        assertFalse(renderer.contains("if (loopedAnimation)"));
        String processor=Files.readString(Path.of("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
        assertTrue(processor.contains("action.queryFrameEvents(previous,frame,terminal)"));
        assertTrue(processor.contains("var rows = selection.rows()"));
        assertFalse(processor.contains("Math.max(-1, prevFrame)"));
    }
}
