package dev.capsulearena.client.animation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceAnimationWrapperStateTest {
    private static SourceModelSlotPlayback.Slot raw(int animation,float frame,int handle) {
        return new SourceModelSlotPlayback.Slot(animation,frame,1,1,0,.1f,handle,3);
    }
    private static SourceAnimationWrapperState.Cache cache(int handle,String action,int animation,float rate) {
        return new SourceAnimationWrapperState.Cache(handle,action,animation,0,rate,.1f);
    }
    private static SourceAnimationWrapperState.State state(boolean split,int primary,int secondary) {
        return new SourceAnimationWrapperState.State(new SourceModelSlotPlayback.Model(split,100,
                raw(primary,9.5f,41),raw(primary,7.75f,53),raw(secondary,17.25f,67)),
                cache(37,"wait_01",11,1),cache(17,"run_forward",11,1.3f),cache(29,"atk02_run_forward",7,2.1f));
    }
    private static SourceAnimationWrapperState.Step play(SourceAnimationWrapperState.State before,
            int command,int animation,String action,boolean retain,boolean force,int loop) {
        return new SourceAnimationWrapperState(before).play(
                new SourceAnimationWrapperState.Request(action,animation,loop,1.25f,.01f,command,retain,force));
    }
    @Test void commandTwoWithDistinctOverlayDoesNotOwnItsDelayCache() {
        var step=play(state(true,7,11),2,13,"atk03_stay",false,false,0);
        assertEquals(2,step.route().modelPart());assertEquals(29,step.state().overlay().handle());
        assertEquals(7,step.state().raw().primary().animation());assertEquals(13,step.state().raw().secondary().animation());
        assertEquals(101,step.returnedHandle());assertNull(step.selectedFullRawAction());
        assertSame(step.state(),SourceAnimationWrapperState.consumeTerminal(step.state(),101,1).state(),
                "the new main's terminal cannot clear the surviving overlay");
    }
    @Test void fullRouteReturningZeroDoesNotOverwriteOldCachedIdentityOrAuthorizeDelay() {
        var before=state(true,11,7);
        var step=play(before,2,7,"different-overlay-name",false,true,0);
        assertEquals(0,step.route().modelPart());assertEquals(0,step.returnedHandle());
        assertEquals(7,step.state().raw().primary().animation());assertEquals(67,step.state().raw().primary().handle());
        assertEquals(17.25f,step.state().raw().primary().frame());
        assertEquals(0,step.state().overlay().handle());assertEquals(0,step.state().main().handle());
        assertEquals(before.main().action(),step.state().main().action());
        assertEquals(before.main().entryRate(),step.state().main().entryRate());
        assertNull(step.selectedFullRawAction());
    }
    @Test void onlyNewFullNonloopMainWithMatchingCacheReportsRawOwnershipNotAnAniLabel() {
        for(boolean split:new boolean[]{false,true}){
            var before=SourceAnimationWrapperState.reset(state(split,11,7));
            var step=play(before,2,13,"atk03_stay",false,false,0);
            assertEquals(101,step.returnedHandle());assertNotNull(step.selectedFullRawAction());
            assertTrue(step.selectedFullRawAction().isCurrent());
            assertEquals(13,step.selectedFullRawAction().animationIndex());
            assertEquals(101,step.selectedFullRawAction().handle());
            assertNull(play(before,2,13,"atk03_stay",true,false,0).selectedFullRawAction());
            assertNull(play(before,2,13,"atk03_stay",false,false,1).selectedFullRawAction());
            assertNull(play(before,3,13,"atk03_stay",false,false,0).selectedFullRawAction());
            assertNull(play(before,2,-1,"missing",false,false,0).selectedFullRawAction());
        }
    }
    @Test void onlyExactOverlayTerminalRetiresItAndRestoresMainWithoutChangingWrapperMetadata() {
        var before=state(true,7,11);
        assertSame(before,SourceAnimationWrapperState.consumeTerminal(before,29,0).state());
        assertSame(before,SourceAnimationWrapperState.consumeTerminal(before,17,1).state());
        var result=SourceAnimationWrapperState.consumeTerminal(before,29,1);
        assertTrue(result.matched());assertEquals(1,result.restoredWrapperSlot());assertEquals(0,result.returnedHandle());
        var after=result.state();
        assertEquals(0,after.overlay().handle());assertEquals(before.overlay().action(),after.overlay().action());
        assertEquals(before.main(),after.main());
        assertEquals(11,after.raw().primary().animation());assertEquals(11,after.raw().secondary().animation());
        assertEquals(1.3f,after.raw().primary().rate());
        assertEquals(1f,after.raw().secondary().rate(),"changed-primary promotion returns0 before the secondary-rate write");
        assertEquals(17.25f,after.raw().primary().frame(),"raw part0 promotion inherits the secondary clock");
        assertEquals(67,after.raw().primary().handle());
    }
    @Test void ordinarySwapCommandFourCreatesOverlayRatherThanResettingTheModel() {
        var before=SourceAnimationWrapperState.reset(state(true,11,7));
        before=play(before,2,11,"run_forward",false,false,1).state();
        var swap=play(before,4,19,"swap01",true,false,0);
        assertEquals(3,swap.route().modelPart());assertEquals(102,swap.state().overlay().handle());
        assertEquals(11,swap.state().raw().secondary().animation());assertNull(swap.selectedFullRawAction());
        var range=play(swap.state(),2,13,"atk03_stay",false,false,0);
        assertEquals(2,range.route().modelPart());assertNull(range.selectedFullRawAction());
        assertSame(range.state(),SourceAnimationWrapperState.consumeTerminal(range.state(),range.returnedHandle(),1).state());
        assertEquals(0,SourceAnimationWrapperState.consumeTerminal(range.state(),swap.returnedHandle(),1).state().overlay().handle());
    }
    @Test void explicitResetPreservesAllocatorRawStatusesAndStaleCacheMetadata() {
        var before=state(true,11,7);var after=SourceAnimationWrapperState.reset(before);
        assertEquals(100,after.raw().nextHandle());assertTrue(after.raw().split());
        for(var slot:new SourceModelSlotPlayback.Slot[]{after.raw().single(),after.raw().primary(),after.raw().secondary()}){
            assertEquals(-1,slot.animation());assertEquals(0,slot.handle());assertEquals(0,slot.frame());
            assertEquals(1,slot.rate());assertEquals(1,slot.loop());assertEquals(3,slot.status());
        }
        assertEquals(0,after.locomotion().handle());assertEquals(0,after.main().handle());assertEquals(0,after.overlay().handle());
        assertEquals(before.main().action(),after.main().action());assertEquals(before.main().entryRate(),after.main().entryRate());
    }
    @Test void laterWriterOrUnknownHistoryInvalidatesPreviouslyIssuedOwnership() {
        var wrapper=new SourceAnimationWrapperState(SourceAnimationWrapperState.reset(state(true,11,7)));
        var request=new SourceAnimationWrapperState.Request("atk03_stay",13,0,1.25f,.01f,2,false,false);
        var first=wrapper.play(request).selectedFullRawAction();assertNotNull(first);
        assertTrue(first.isCurrent());
        wrapper.consumeTerminal(999,1);
        assertTrue(first.isCurrent(),"unrelated receipt changes no state");
        var second=wrapper.play(request).selectedFullRawAction();assertNotNull(second);
        assertFalse(first.isCurrent());
        wrapper.invalidate();assertFalse(second.isCurrent());
        assertThrows(IllegalStateException.class,()->wrapper.play(request));
        assertThrows(IllegalStateException.class,wrapper::reset);
    }
    @Test void terminalRestoreExposesNewOldHandleReceiptsForTheNextModelUpdate() {
        var before=state(true,7,11);var raw=before.raw();
        var primary=new SourceModelSlotPlayback.Slot(7,7.75f,1,0,0,.1f,53,1);
        before=new SourceAnimationWrapperState.State(new SourceModelSlotPlayback.Model(true,100,raw.single(),primary,raw.secondary()),
                before.locomotion(),before.main(),before.overlay());
        var result=SourceAnimationWrapperState.consumeTerminal(before,29,1);
        assertEquals(java.util.List.of(53),result.endedHandles());
        assertEquals(0,result.returnedHandle());assertEquals(0,result.state().overlay().handle());
    }
}
