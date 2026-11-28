package dev.capsulearena.combat;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import dev.capsulearena.movement.*;

class SourceTransformActionTimelineTest {
    @Test void wholeDeclaredCorpusIsExactAndAllRateCommandsArePreserved() {
        assertEquals(624,SourceTransformActionTimeline.profiles().size());
        assertEquals(51,SourceTransformActionTimeline.profiles().values().stream().filter(p->!p.controls().isEmpty()).count());
        for(var p:SourceTransformActionTimeline.profiles().values())for(float rate:new float[]{.5f,1,1.3f}) {
            var plan=p.plan(rate);assertTrue(plan.messages().isEmpty());
            assertEquals(p.controls().size(),plan.rates().size());
            assertEquals(p.frames()-1,SourceTransformActionTimeline.frameAtTicks(p,rate,plan.durationTicks20()),1e-5);
        }
    }
    @Test void liveE34SelectsExactCarrierAndDoesNotBorrowTheOppositeForm() {
        assertNull(SourceTransformActionTimeline.get("12027",true),"3173 has no change_ms; never borrow the named model of units 11126/11127");
        assertNull(SourceTransformActionTimeline.get("12028",false),"target3173 has no change_ma; never borrow the named model of units 11126/11127");
        var early=SourceTransformActionTimeline.get("10021",false);
        assertNotNull(early);assertEquals(0,early.bank());assertEquals("change_ma",early.action());
        assertEquals("10043",early.carrier());assertEquals("13652",early.animation());
        assertNull(SourceTransformActionTimeline.get("10021",true));
        assertNull(SourceTransformActionTimeline.get("10083",false));
        var delayed=SourceTransformActionTimeline.get("10083",true);
        assertNotNull(delayed);assertEquals(1,delayed.bank());assertEquals("change_ms",delayed.action());
        assertEquals("10083",delayed.carrier());assertEquals("26040",delayed.animation());
    }
    @Test void frameZeroPlayrateDoesNotRetroactivelyChangeFirstAdvance() {
        var p=SourceTransformActionTimeline.get("10021",false);
        assertEquals(26,p.frames());assertEquals(2.4f,p.controls().getFirst().get(3).getAsFloat());
        assertEquals(.5f,SourceTransformActionTimeline.frameAtTicks(p,1,1.0/3),1e-6);
        assertEquals(1.7f,SourceTransformActionTimeline.frameAtTicks(p,1,2.0/3),1e-6);
        assertEquals(8,p.durationTicks20(1)); // old fixed producer claimed17.
    }
    @Test void clockCapturesEntryRateWithoutRecapturingItDuringAction() {
        var p=SourceTransformActionTimeline.get("10096",false);assertTrue(p.commitBeforeAnimation());
        float rate=1.5f;var clock=new SourceTransformActionTimeline.Clock(p,rate);rate=.01f;
        int terminal=p.plan(1.5f).terminalSourceUpdate();
        for(int i=0;i<terminal-1;i++)assertFalse(clock.advanceSourceUpdate());
        assertTrue(clock.advanceSourceUpdate());assertEquals(1.5f,clock.initialRate());assertEquals(terminal,clock.sourceUpdates());
    }
    @Test void replicatedAdvancesKeepTheLiteralFrameWithoutAWorldEpoch() {
        for(var p:SourceTransformActionTimeline.profiles().values())for(float rate:new float[]{.5f,1f,2.72f}) {
            int terminal=p.plan(rate).terminalSourceUpdate();
            for(int update:new int[]{0,1,3,terminal/2,terminal})for(double partial:new double[]{0,.25,.875}) {
                double advances=update+partial*3;
                assertEquals(SourceTransformActionTimeline.frameAtTicks(p,rate,update/3.0+partial),
                        SourceTransformActionTimeline.frameAtSourceUpdates(p,rate,advances),1e-4);
            }
        }
        var shortTransform=SourceTransformActionTimeline.get("10083",true);
        assertEquals(0,SourceTransformActionTimeline.frameAtSourceUpdates(shortTransform,2.72f,0));
        assertTrue(SourceTransformActionTimeline.frameAtSourceUpdates(shortTransform,2.72f,3)<shortTransform.frames()-1);
        assertThrows(IllegalArgumentException.class,()->SourceTransformActionTimeline.frameAtSourceUpdates(shortTransform,1,Double.NaN));
    }
    @Test void actualRendererDoesNotSubtractClientAndServerWorldEpochs() throws Exception {
        String renderer=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertFalse(renderer.contains("entity.level().getGameTime()-entity.getTransformSourceStartTick()"));
        assertTrue(renderer.contains("entity.getTransformSourceUpdates(),partialTick"));
        String movement=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
        assertTrue(movement.contains("runtimeBridge.publishTransformSourceUpdates(transformAnimationClock.sourceUpdates())"));
    }
    @Test void nativeEntryOrderAndFrameZeroFenceAreDeclaredWithoutLoadingMinecraftInJvm() throws Exception {
        String movement=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
        String entry=movement.substring(movement.indexOf("public void transformInit(boolean targetIsMA, int"),movement.indexOf("public void transformUpdate()"));
        assertTrue(entry.indexOf("runtimeBridge.commitTransformTarget()")<entry.indexOf("runtimeBridge.transformAnimationInitialRate()"));
        assertTrue(entry.indexOf("runtimeBridge.beginTransformSourceClock(")<entry.indexOf("runtimeBridge.playMovementAnimation("));
        String entity=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("level().getGameTime()>getTransformSourceStartTick()"));
        var clock=new SourceTransformActionTimeline.Clock(SourceTransformActionTimeline.get("10021",false),1);
        assertEquals(0,clock.sourceUpdates());
    }
    @Test void nullLiveBankCannotBorrowSwapOrInventATerminalClock() throws Exception {
        String renderer=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("boolean retainRawRequest=noBoostEndWrite||nativeNullTransform||nativeNullRanged&&!restoreRetainedJump"));
        assertTrue(renderer.contains("if(requestedAnim==null&&!retainRawRequest)requestedAnim=resolveSourceCombatAnimation"));
        assertTrue(renderer.contains("if (animLoc == null && !retainRawRequest)"));
        assertTrue(renderer.contains("else if (animLoc != null)"));
        String movement=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
        assertFalse(movement.contains("transformAnimationClock==null?stateTimer"));
    }
}
