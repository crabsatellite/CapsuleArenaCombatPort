package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeEffectOpacityOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceEffectOpacityStateTest {
    @Test void fadeSetterRefreshesTheSameLogicalStepWithoutChangingCameraOnlyRefreshRules(){
        var state=new SourceEffectOpacityState();var root=new SourceEffectOpacityState.Root(true);state.bind(root);
        root.publishWithFade(1,1,1,10,0);state.refreshPublishedLogicalUpdate();assertEquals(1,state.opacity());
        root.publishWithFade(1,.5f,1,10,0);state.refreshPublishedLogicalUpdate();assertEquals(1,state.opacity());
        root.publishWithFade(1,.5f,0,10,1);state.refreshPublishedLogicalUpdate();assertEquals(0,state.opacity());assertFalse(state.enterQueue());
        root.publishWithFade(1,.5f,.8f,10,2);state.refreshPublishedLogicalUpdate();assertEquals(.4f,state.opacity());assertTrue(state.enterQueue());
    }
    @Test void completeCurrentExeJoinedOpacityProtocol()throws Exception {var result=NativeEffectOpacityOracle.verify(Path.of("."));assertEquals(30240,result.frames());System.out.println(result);}
    @Test void rootRefreshCanResumeAPausedQueue(){var state=new SourceEffectOpacityState();var root=new SourceEffectOpacityState.Root(true);state.bind(root);root.set(1,1,0);state.refresh();assertFalse(state.enterQueue());root.set(1,1,.8f);assertFalse(state.enterQueue());state.refresh();assertTrue(state.enterQueue());}
    @Test void sourceBytePackingWrapsInsteadOfSaturating(){assertEquals(0xfefefefe,SourceEffectOpacityState.pack(2,2,2,2));assertEquals(0x01010101,SourceEffectOpacityState.pack(-1,-1,-1,-1));assertEquals(0,SourceEffectOpacityState.pack(16777216,16777216,16777216,16777216));}
    @Test void halfByteRoundingKeepsTheNativeDoubleAddition(){float low=Math.nextDown(.5f)/255f;assertEquals(0,SourceEffectOpacityState.pack(low,low,low,low));}
}
