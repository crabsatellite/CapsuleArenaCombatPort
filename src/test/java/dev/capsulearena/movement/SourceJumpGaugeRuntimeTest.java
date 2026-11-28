package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpGaugeRuntimeTest {
    private static SourceJumpStartRoot.Input startInput(int terrain,int bf){
        return SourceJumpStartRoot.Input.known(0,false,null,null,null,terrain,bf,1f,.2f,new SourceJumpStartRoot.AttackAe0(null));
    }
    private static SourceJumpStartRoot.Root root(float y){return new SourceJumpStartRoot.Root(new SourceJumpStartRoot.Position(2,y,3));}
    @Test void actualStartIntegratesRetainedStepBeforeTerminalAndDoesNotReadB8(){
        var f=partial(null);f.enterStart(0);var root=root(100);
        var r=f.updateStart(1,raw->{assertNull(raw.b8());return raw.ac()*.98f-.2f;},root,startInput(0,0),(x,z)->{
            assertEquals(2,x);assertEquals(3,z);return 0;
        });
        assertTrue(r.executed());assertEquals(97.84f,root.position().y());assertEquals(-2.16f,f.rawFields().ac());
        assertNull(f.rawFields().b8());assertEquals(17,f.rawFields().c8());assertTrue(root.dirty());
    }
    @Test void startSceneRootGateReturnsBeforeAccelerationGeometryAndDirtyWrites(){
        var f=partial(null);var root=root(30);
        var r=f.updateStart(1,raw->{fail();return 0;},root,
                new SourceJumpStartRoot.Input(1,null,null,null,null,null,null,null,null,null),(x,z)->{fail();return 0;});
        assertFalse(r.executed());assertEquals(-2,f.rawFields().ac());assertEquals(30,root.position().y());assertFalse(root.dirty());
    }
    @Test void unusedProjectionFieldsMayRemainUnknownButAReachedFactorOrBfCannot(){
        var f=partial(null);var in=new SourceJumpStartRoot.Input(0,false,null,null,null,0,Integer.valueOf(0),null,null,null);
        assertTrue(f.updateStart(1,raw->0,root(20),in,(x,z)->0).executed());
        for(boolean factor:new boolean[]{false,true}){
            var unknown=partial(null);var root=root(20);
            var missing=new SourceJumpStartRoot.Input(0,factor,null,null,null,0,factor?Integer.valueOf(0):null,null,null,null);
            assertThrows(IllegalStateException.class,()->unknown.updateStart(1,raw->1,root,missing,(x,z)->0));
            assertFalse(unknown.valid());assertEquals(1,unknown.rawFields().ac());assertFalse(root.dirty());
        }
    }
    @Test void startFloorEqualityAndTenUnitBandRetainBcAndStrictPenetrationClearsOnlyNegativeAc(){
        for(float y:new float[]{0,10}){
            var f=partial(null);var root=root(y);var r=f.updateStart(1,raw->0,root,startInput(0,0),(x,z)->0);
            assertFalse(r.bcWritten());assertEquals(1,f.rawFields().bc());assertFalse(r.attackAe0Cleared());
        }
        var high=partial(null);var hr=high.updateStart(1,raw->0,root(Math.nextUp(10f)),startInput(0,0),(x,z)->0);
        assertTrue(hr.bcWritten());assertEquals(0,high.rawFields().bc());
        for(float ac:new float[]{-2f,0f,2f}){
            var f=partial(null);var root=root(-5);var in=startInput(0,1);var r=f.updateStart(1,raw->ac,root,in,(x,z)->0);
            assertTrue(r.penetration());assertTrue(r.attackAe0Cleared());assertEquals(0,root.position().y());
            assertEquals(ac<0?0:ac,f.rawFields().ac());assertEquals(ac<0,r.acCleared());
            assertEquals(0,in.attackAe0().value());
        }
    }
    @Test void carrierAndTerrainApplySeparateF32StagesAndBfStillSamplesTheFloor(){
        var f=partial(null);var root=root(100);float initial=-7.123457f;
        var r=f.updateStart(1,raw->initial,root,
                SourceJumpStartRoot.Input.known(0,true,30f,10f,5f,0x500,0,1,.2f,new SourceJumpStartRoot.AttackAe0(7)),(x,z)->0);
        float projected=initial*.2f;projected*=.2f;
        assertEquals(Float.floatToRawIntBits(projected),Float.floatToRawIntBits(r.projectedStep()));
        assertEquals(100+projected,root.position().y());assertEquals(initial,f.rawFields().ac());
        var skip=partial(null);var unchanged=root(10);int[] polls={0};
        skip.updateStart(1,raw->-9,unchanged,startInput(0,255),(x,z)->{polls[0]++;return 0;});
        assertEquals(10,unchanged.position().y());assertEquals(1,polls[0]);assertTrue(unchanged.dirty());
    }
    @Test void unstoredThresholdsDoNotSilentlyBorrowDoubleOrRoundToFloat(){
        // A threshold just below1 is visible in64-significand-bit x87 but
        // rounds to1 in53 bits. Unknown gameplay precision must refuse it.
        float tiny=-0x1p-60f;
        assertFalse(SourceJumpGaugeRuntime.aboveUnstoredSum(1,1,tiny,SourceJumpGaugeRuntime.Precision.X87_027F));
        assertTrue(SourceJumpGaugeRuntime.aboveUnstoredSum(1,1,tiny,SourceJumpGaugeRuntime.Precision.X87_037F));
        assertThrows(IllegalStateException.class,()->SourceJumpGaugeRuntime.aboveUnstoredSum(1,1,tiny,null));
        // floor+10 is NOT rounded to f32 before the strict comparison.
        assertTrue(SourceJumpGaugeRuntime.aboveUnstoredSum(33554448f,33554436f,10f,null));
        var f=partial(null);var root=root(33554448f);
        var r=f.updateStart(1,raw->0,root,startInput(0,255),(x,z)->33554436f);
        assertTrue(r.bcWritten());assertEquals(0,f.rawFields().bc());
    }
    @Test void rawStartReadsThePostControllerWorkingRootAndFirstJumpBodyContinuesItsEpoch(){
        var f=partial(null);f.enterStart(0);var root=root(0);
        root.write(new SourceJumpStartRoot.Position(4,50,6)); // preceding Move/Attack
        f.updateStart(1,raw->1,root,startInput(0,0),(x,z)->{assertEquals(4,x);assertEquals(6,z);return 0;});
        assertEquals(51,root.position().y());f.enterJump(0,0,0);assertEquals(0f,f.rawFields().b8());
        var r=f.updateRaw(2,input(0,0,0x20,0,false),new BoostSystem(),()->{fail();return null;},raw->-1,x->fail(),(o,h)->{});
        assertTrue(r.resolved());assertEquals(2,r.sourceUpdate());
    }
    @Test void reachedUnknownRootInputAndConcealedCallbackFailureInvalidateWithoutUndoingEarlierAc(){
        var f=partial(null);var root=root(20);
        assertThrows(IllegalStateException.class,()->f.updateStart(1,raw->-3,root,
                SourceJumpStartRoot.Input.known(0,null,null,null,null,0,0,1,.2f,null),(x,z)->0));
        assertFalse(f.valid());assertEquals(-3,f.rawFields().ac());assertEquals(20,root.position().y());assertFalse(root.dirty());
        var other=partial(null);
        assertThrows(IllegalStateException.class,()->other.updateStart(1,raw->{try{other.resetFields();}catch(IllegalStateException ignored){}return -4;},root,startInput(0,0),(x,z)->0));
        assertFalse(other.valid());assertEquals(-4,other.rawFields().ac());
    }
    @Test void concealedFloorRecursionCannotPerformLaterAe0BcOrRootWrites(){
        var f=partial(null);var root=root(-10);var in=startInput(0,0);in.attackAe0().write(7);
        assertThrows(IllegalStateException.class,()->f.updateStart(1,raw->-3,root,in,(x,z)->{
            try{f.resetFields();}catch(IllegalStateException ignored){}return 0;
        }));
        assertFalse(f.valid());assertEquals(-3,f.rawFields().ac());assertEquals(1,f.rawFields().bc());
        assertEquals(7,in.attackAe0().value());assertEquals(-10,root.position().y());assertFalse(root.dirty());
    }
    @Test void malformedRecursiveCallsAndDirectIntegrationCannotBypassOwnerGuard(){
        for(int variant=0;variant<3;variant++){
            var f=partial(null);var root=root(20);int which=variant;
            assertThrows(IllegalStateException.class,()->f.updateStart(1,raw->{
                try{
                    if(which==0)f.updateStart(2,null,null,null,null);
                    else if(which==1)f.updateRaw(2,null,null,null,null,null,null);
                    else SourceJumpStartRoot.integrate(f,root,startInput(0,0),(x,z)->0);
                }catch(RuntimeException ignored){}return -3;
            },root,startInput(0,0),(x,z)->0));
            assertFalse(f.valid());assertEquals(-3,f.rawFields().ac());assertFalse(root.dirty());
        }
        var direct=partial(null);assertThrows(IllegalStateException.class,()->SourceJumpStartRoot.integrate(direct,root(20),startInput(0,0),(x,z)->0));
        assertFalse(direct.valid());
    }
    @Test void startRootReplaysEveryActualUnchangedNativeKernelRowInBothDeclaredPrecisionModes() throws Exception {
        var directory=Path.of("build/combat-timing/20261018-ec-jump-root/native-start-01");
        for(String mode:new String[]{"027f","037f"}){
            int rows=0;
            for(String line:Files.readAllLines(directory.resolve(mode+".csv"))){
                if(!line.startsWith("start,"))continue;var r=line.split(",");
                int f8=Integer.parseInt(r[2]),support=Integer.parseInt(r[3]),terrain=Integer.parseInt(r[4]);
                int bf=Integer.parseInt(r[5]),bc=Integer.parseInt(r[6]);
                float ac=Float.intBitsToFloat((int)Long.parseLong(r[7],16));
                float y=Float.intBitsToFloat((int)Long.parseLong(r[8],16));
                var f=new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.RawFields(0,0,0,0,null,bc,0,1,17,ac),null);
                var root=root(y);
                var ae0=new SourceJumpStartRoot.AttackAe0(7);
                var result=f.updateStart(1,raw->SourceJumpCurve.sourceReleasedVerticalStep(raw.ac(),
                        new SourceJumpCurve.ReleasedContext(10001,0,1,support!=0,false,false,false,true,1,1,terrain)),root,
                        SourceJumpStartRoot.Input.known(f8,support!=0,support==1?14f:support==2?15f:16f,10f,5f,terrain,bf,1.25f,.2f,ae0),(x,z)->0);
                assertEquals(r[9],String.format("%08X",Float.floatToRawIntBits(f.rawFields().ac())),mode+" AC "+line);
                assertEquals(r[10],String.format("%08X",Float.floatToRawIntBits(root.position().y())),mode+" rootY "+line);
                assertEquals(Integer.parseInt(r[11]),f.rawFields().bc(),mode+" BC "+line);
                assertEquals(Integer.parseInt(r[12]),ae0.value(),mode+" AE0 "+line);
                assertEquals(Integer.parseInt(r[13])!=0,root.dirty(),mode+" dirty "+line);
                assertNull(f.rawFields().b8());assertEquals(2,root.position().x());assertEquals(3,root.position().z());rows++;
            }
            assertEquals(768,rows);
        }
    }
    @Test void actualNativeThresholdForkHasReadBackControlWordAndMatchesBothExplicitProfiles() throws Exception {
        var dir=Path.of("build/combat-timing/20261018-ec-jump-root/native-threshold-01");
        for(String mode:new String[]{"027f","037f"}){
            int rows=0;var precision=mode.equals("027f")?SourceJumpGaugeRuntime.Precision.X87_027F:SourceJumpGaugeRuntime.Precision.X87_037F;
            for(String line:Files.readAllLines(dir.resolve(mode+".csv"))){
                if(!line.startsWith("boundary,"))continue;var r=line.split(",");int id=Integer.parseInt(r[1]);
                assertEquals(mode.toUpperCase(),r[2]);assertEquals(r[2],r[3]);
                var f=new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.RawFields(0,0,0,0,null,1,0,1,17,-1),precision);
                var root=root(id==2?33554448f:id==3?33554444f:100f);var ae0=new SourceJumpStartRoot.AttackAe0(7);
                var input=SourceJumpStartRoot.Input.known(0,id<2,1f,id==0?-0x1p-60f:0x1p-60f,1f,0,id>=2?1:0,1,.2f,ae0);
                f.updateStart(1,raw->SourceJumpCurve.sourceReleasedVerticalStep(raw.ac(),
                        new SourceJumpCurve.ReleasedContext(10001,0,1,id<2,false,false,false,true,1,1,0)),root,input,(x,z)->id>=2?33554436f:0);
                assertEquals(r[4],String.format("%08X",Float.floatToRawIntBits(f.rawFields().ac())),line);
                assertEquals(r[5],String.format("%08X",Float.floatToRawIntBits(root.position().y())),line);
                assertEquals(Integer.parseInt(r[6]),f.rawFields().bc());assertEquals(Integer.parseInt(r[7]),ae0.value());
                assertEquals(Integer.parseInt(r[8])!=0,root.dirty());rows++;
            }
            assertEquals(4,rows);
        }
    }
    private static SourceJumpGaugeRuntime partial(Float b8){
        return new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.RawFields(
                0,0,0,0,b8,1,0,1,17,-2f),null);
    }
    @Test void startResetNeutralAndStopDoNotInventUnknownHeldTimeOrPrecision(){
        var f=partial(null);f.resetFields();f.enterNeutral(0);f.enterStart(1);
        assertNull(f.rawFields().b8());assertEquals(1,f.rawFields().bd());assertEquals(0,f.rawFields().be());
        assertEquals(17,f.rawFields().c8());assertEquals(1,f.rawFields().bc());
        assertThrows(IllegalStateException.class,f::fields);
        f.requestStop(1,0,0x34,x->assertEquals(0x70,x));f.enterStop(0);
        assertNull(f.rawFields().b8());assertTrue(f.valid());
    }
    @Test void jumpEntryResetsHeldTimeOnlyWhenActualAe0IsZero(){
        var retained=partial(null);retained.enterJump(0,1,0);assertNull(retained.rawFields().b8());
        retained.enterJump(0,0,0);assertEquals(0f,retained.rawFields().b8());
        var known=partial(2.5f);known.enterStart(0);known.enterJump(0,1,0);
        assertEquals(2.5f,known.rawFields().b8());
    }
    @Test void releasedBodyCanRunWithoutEverReadingUnknownB8OrCubicPrecision(){
        var f=partial(null);var store=new BoostSystem();
        var r=f.updateRaw(1,input(0,0,0x20,0,false),store,()->{fail();return null;},raw->{
            assertNull(raw.b8());assertEquals(7,raw.c8());return -3;
        },x->fail(),(o,h)->assertEquals(-3,o.rawFields().ac()));
        assertTrue(r.resolved());assertNull(f.rawFields().b8());assertEquals(1,f.rawFields().b6());
        assertEquals(100,store.getBoostGauge());
    }
    @Test void firstUnknownHeldReadFailsBeforeItsTimeOrMotionWrite(){
        var f=partial(null);f.enterJump(0,1,0);var store=new BoostSystem();
        var r=f.updateRaw(1,input(1,0,0x20,0,false),store,()->{fail();return null;},null,x->fail(),(o,h)->fail());
        assertFalse(r.resolved());assertEquals("held-time-B8-unobserved",r.reason());assertFalse(f.valid());
        assertNull(f.rawFields().b8());assertEquals(-2,f.rawFields().ac());assertEquals(7,f.rawFields().c8());
        assertEquals(100,store.getBoostGauge());
    }
    @Test void missingPrecisionPreservesExactlyTheReachedPrefixRatherThanChoosingAProfile(){
        for(int member:new int[]{0x20,0x84}){
            var f=partial(0f);var r=f.updateRaw(1,input(1,0,member,0,false),new BoostSystem(),
                    ()->{fail();return null;},null,x->fail(),(o,h)->fail());
            assertFalse(r.resolved());assertEquals("held-precision-unobserved",r.reason());
            assertEquals(.05f,f.rawFields().b8());assertEquals(-2,f.rawFields().ac());
            assertEquals(member==0x84?1:0,f.rawFields().bd());assertFalse(f.valid());
        }
    }
    @Test void onlyExecutedStartIsAnUnconditionalNoCallAndMissingJumpB6IsNotAPositive(){
        assertEquals(SourceGaugeRuntime.Truth.NO,SourceJumpGaugeRuntime.continuousCall(0x34,null));
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,SourceJumpGaugeRuntime.continuousCall(0x48,null));
        assertEquals(SourceGaugeRuntime.Truth.YES,SourceJumpGaugeRuntime.continuousCall(0x48,0));
        assertEquals(SourceGaugeRuntime.Truth.NO,SourceJumpGaugeRuntime.continuousCall(0x48,255));
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,SourceJumpGaugeRuntime.continuousCall(null,0));
    }
    private static SourceJumpGaugeRuntime runtime(int b6,int b7,int bc){
        return new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.Fields(0,0,b6,b7,0,bc,0,1,0,0),SourceJumpGaugeRuntime.Precision.X87_027F);
    }
    private static SourceJumpGaugeRuntime.Input input(int held,int terrain,Integer attack,Integer bc8,Boolean f15){
        return new SourceJumpGaugeRuntime.Input(held,7,attack,bc8,terrain,0,0,0,f15,1f);
    }
    private static SourceGaugeRuntime.DebitContext debit(int bc8){return new SourceGaugeRuntime.DebitContext(
        1,0,bc8,false,false,0,1f,0f,0f,0f,new SourceGaugeRuntime.Membership(0x20,0x48,0x20));}
    @Test void secondUsesLiveStoreFixed15ThenP3BeforeIntegration(){
        var f=runtime(1,0,0);var store=new BoostSystem();store.setBoostGauge(25);var seen=new ArrayList<Float>();
        var r=f.update(1,input(1,0,0x20,0,false),store,()->{seen.add(store.getBoostGauge());return debit(0);},null,x->fail(),
                (owner,held)->seen.add(store.getBoostGauge()));
        assertEquals(java.util.List.of(10f,8.25f),seen);assertTrue(r.fixed15Written());assertTrue(r.p3().debitWritten());
        assertEquals(SourceJumpGaugeRuntime.Branch.SECOND,r.branch());assertTrue(r.resolved());
        assertEquals(0,f.fields().b6());assertEquals(1,f.fields().b7());assertEquals(7,f.fields().c8());
    }
    @Test void feature15AndBc8HaveDistinctSuppressionAndDoNotCancelSecondStateWrites(){
        for(int bc8:new int[]{0,1,255})for(boolean f15:new boolean[]{false,true}){
            var f=runtime(1,0,0);var store=new BoostSystem();store.setBoostGauge(25);
            var r=f.update(1,input(2,0,0x20,bc8,f15),store,()->debit(bc8),null,x->fail(),(o,h)->{});
            assertEquals(!f15&&bc8==0,r.fixed15Written());assertEquals(bc8==0,r.p3().debitWritten());
            assertEquals(0,f.fields().b6());assertEquals(1,f.fields().b7());assertEquals(1,f.fields().bd());
        }
    }
    @Test void secondTerrainClearsOnlyItsSourceBytesAndLow25NeedsLiteralContact(){
        var f=runtime(1,0,0);var store=new BoostSystem();store.setBoostGauge(25);
        f.update(1,input(1,0x1500,0x20,0,false),store,()->debit(0),null,x->fail(),(o,h)->{});
        assertEquals(0,f.fields().b6());assertEquals(0,f.fields().b7());assertEquals(0,f.fields().bd());
        var queues=new ArrayList<Integer>();f=runtime(1,0,1);store.setBoostGauge(Math.nextDown(25f));
        var r=f.update(1,input(1,0,0x20,0,false),store,()->{fail();return null;},null,queues::add,(o,h)->{});
        assertEquals(java.util.List.of(0x5c),queues);assertEquals(SourceJumpGaugeRuntime.Branch.LOW_GAUGE_JUMP3,r.branch());
        assertEquals(Math.nextDown(25f),store.getBoostGauge());assertEquals(1,f.fields().b6());
    }
    @Test void rawByteAndExcludedAttackBranchPriorityAreNotBooleanized(){
        for(int member:new int[]{0x84,0x110,0x124,0x70}){
            assertEquals(SourceJumpGaugeRuntime.Branch.EXCLUDED_ATTACK_HELD,
                    SourceJumpGaugeRuntime.selectBranch(255,0,99,0,member,null,0,null,null));
            assertEquals(SourceJumpGaugeRuntime.Branch.RELEASED,
                    SourceJumpGaugeRuntime.selectBranch(1,1,0,100,member,0,1,0,0));
        }
        assertEquals(SourceJumpGaugeRuntime.Branch.RELEASED,SourceJumpGaugeRuntime.selectBranch(1,2,0,100,null,null,0,null,null));
        assertEquals(SourceJumpGaugeRuntime.Branch.UNRESOLVED,SourceJumpGaugeRuntime.selectBranch(1,1,0,0,0x20,0,0,0,null));
        assertEquals(SourceJumpGaugeRuntime.Branch.LOW_GAUGE_JUMP3,SourceJumpGaugeRuntime.selectBranch(1,1,0,0,0x20,0,0,null,2));
    }
    @Test void releasePreservesB7AndUsesRefreshedRawC8BeforeNeutralAndIntegration(){
        var f=runtime(0,1,0);var store=new BoostSystem();var order=new ArrayList<String>();
        var in=new SourceJumpGaugeRuntime.Input(0,255,null,null,0,2,null,null,null,null);
        var r=f.update(1,in,store,()->{fail();return null;},raw->{assertEquals(255,raw.c8());order.add("released");return -3;},
                member->{assertEquals(0x20,member);order.add("queue");},(o,h)->{order.add("integration");o.integratedContact(1,0);});
        assertEquals(java.util.List.of("released","queue","integration"),order);assertEquals(1,f.fields().b7());
        assertEquals(1,f.fields().b6());assertEquals(0,f.fields().bd());assertEquals(1,f.fields().bc());assertTrue(r.resolved());
    }
    @Test void stopResetAndEntryPreserveFieldsUntilTheirExactWriters(){
        var f=new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.Fields(3,4,1,1,2.5f,1,1,0,99,-5),SourceJumpGaugeRuntime.Precision.X87_027F);
        f.resetFields();assertEquals(1,f.fields().bc());assertEquals(2.5f,f.fields().b8());assertEquals(99,f.fields().c8());assertEquals(3,f.fields().b4());
        var q=new ArrayList<Integer>();f.requestStop(255,1,0x48,q::add);f.enterStop(1);f.resumeStop(0x70,q::add);
        assertEquals(java.util.List.of(0x70,0x48),q);assertEquals(1,f.fields().b5());assertEquals(0,f.fields().b4());
        f.enterJump(0,1,0);assertEquals(1,f.fields().b6());assertEquals(1,f.fields().b7());assertEquals(2.5f,f.fields().b8());
        f.exitJump(1);assertEquals(1,f.fields().b7());f.exitJump(0);assertEquals(0,f.fields().b7());
        f.enterStart(1);assertEquals(0,f.fields().be());f.enterJump3(0);assertEquals(1,f.fields().be());assertEquals(99,f.fields().c8());
    }
    @Test void partialOrFailedSourceUpdateCannotBeRetriedAsCompleteHistory(){
        var f=runtime(0,0,0);var store=new BoostSystem();
        var r=f.update(1,input(1,0,null,0,false),store,()->debit(0),null,x->{},(o,h)->fail());
        assertFalse(r.resolved());assertEquals(7,f.fields().c8());assertFalse(f.valid());
        assertThrows(IllegalStateException.class,()->f.update(2,input(1,0,0x20,0,false),store,()->debit(0),null,x->{},(o,h)->{}));
        var second=runtime(1,0,0);store.setBoostGauge(25);
        r=second.update(1,new SourceJumpGaugeRuntime.Input(1,0,0x20,0,null,0,0,0,false,1f),store,()->debit(0),null,x->{},(o,h)->{});
        assertTrue(r.fixed15Written());assertEquals(10,store.getBoostGauge());assertEquals(0,second.fields().b6());assertFalse(second.valid());
    }
    @Test void queueAndIntegrationFailuresInvalidateTheExactOwnerWithoutRollingBackKnownWrites(){
        var stop=runtime(1,0,1);
        assertThrows(IllegalStateException.class,()->stop.requestStop(1,1,0x48,x->{throw new IllegalStateException("queue");}));
        assertFalse(stop.valid());assertEquals(1,stop.fields().b5());
        assertThrows(IllegalStateException.class,()->stop.resumeStop(0x70,x->{}));
        var f=runtime(1,0,0);var store=new BoostSystem();store.setBoostGauge(25);
        assertThrows(IllegalStateException.class,()->f.update(1,input(1,0,0x20,0,false),store,()->debit(0),null,x->{},
                (o,h)->{throw new IllegalStateException("integration");}));
        assertEquals(8.25f,store.getBoostGauge());assertFalse(f.valid());
    }
    @Test void irrelevantUnknownsDoNotBlockReleaseAndConflictingBc8SnapshotsCannotBeMixed(){
        assertEquals(SourceJumpGaugeRuntime.Branch.RELEASED,
                SourceJumpGaugeRuntime.selectBranch(255,1,1,25,null,null,0,null,null));
        var f=runtime(1,0,0);var store=new BoostSystem();store.setBoostGauge(25);
        assertThrows(IllegalStateException.class,()->f.update(1,input(1,0,0x20,0,false),store,()->debit(1),null,x->{},(o,h)->fail()));
        assertEquals(10,store.getBoostGauge());assertFalse(f.valid());
    }
    @Test void repeatedOrSkippedUpdatePoisonsContinuationRatherThanRetryingAnUnobservedHistory(){
        var f=runtime(0,0,0);var store=new BoostSystem();
        assertThrows(IllegalStateException.class,()->f.update(2,input(1,0,0x20,0,false),store,()->debit(0),null,x->{},(o,h)->{}));
        assertFalse(f.valid());assertEquals(100,store.getBoostGauge());
        assertThrows(IllegalStateException.class,()->f.update(1,input(1,0,0x20,0,false),store,()->debit(0),null,x->{},(o,h)->{}));
    }
    @Test void missingHeldFactsPreserveOnlyTheirEarlierSourceStores(){
        var store=new BoostSystem();var f=runtime(0,0,0);
        var r=f.update(1,new SourceJumpGaugeRuntime.Input(1,9,0x20,0,null,0,0,0,false,1f),store,()->debit(0),null,x->{},(o,h)->fail());
        assertFalse(r.resolved());assertEquals(.05f,f.fields().b8());assertEquals(0,f.fields().ac());assertEquals(0,f.fields().bd());
        var missingScale=runtime(0,0,0);
        r=missingScale.update(1,new SourceJumpGaugeRuntime.Input(1,9,0x20,0,0,0,0,0,false,null),store,()->debit(0),null,x->{},(o,h)->fail());
        assertFalse(r.resolved());assertEquals(.05f,missingScale.fields().b8());assertEquals(.780125f,missingScale.fields().ac());assertEquals(1,missingScale.fields().bd());
        assertEquals(100,store.getBoostGauge());
    }
    @Test void secondTerrainStoresPrecedeUnknownScaleAndUnknownP3StopsBeforeGeometry(){
        var store=new BoostSystem();store.setBoostGauge(25);var f=runtime(1,0,0);
        var r=f.update(1,new SourceJumpGaugeRuntime.Input(1,9,0x20,0,0x1500,0,0,0,false,null),store,()->debit(0),null,x->{},(o,h)->fail());
        assertFalse(r.resolved());assertEquals(10,store.getBoostGauge());assertEquals(0,f.fields().b7());assertEquals(0,f.fields().bd());
        var unknownP3=runtime(0,0,0);store.setBoostGauge(100);
        r=unknownP3.update(1,input(1,0,0x20,0,false),store,()->new SourceGaugeRuntime.DebitContext(
                null,0,0,false,false,0,1f,0f,0f,0f,new SourceGaugeRuntime.Membership(0x20,0x48,0x20)),null,x->fail(),(o,h)->fail());
        assertFalse(r.resolved());assertFalse(r.integrationCalled());assertNotNull(r.p3());assertEquals(100,store.getBoostGauge());
        assertEquals(1,unknownP3.fields().bd());assertEquals(.05f,unknownP3.fields().b8());assertFalse(unknownP3.valid());
    }
    @Test void swallowedRecursiveLifecycleErrorCannotBecomeASuccessfulSourceStep(){
        var f=runtime(0,0,0);var store=new BoostSystem();
        assertThrows(IllegalStateException.class,()->f.update(1,input(1,0,0x20,0,false),store,()->{
            try{f.resetFields();}catch(IllegalStateException expected){}
            return debit(0);
        },null,x->{},(o,h)->fail()));
        assertEquals(100,store.getBoostGauge());assertFalse(f.valid());
    }
    @Test void heldRowsReplayEveryRetainedNativeTimeAndMotionStore() throws Exception {
        for(String mode:new String[]{"027f","037f"}){
            SourceJumpGaugeRuntime f=null;int count=0;var store=new BoostSystem();
            for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"jump-hold-")+mode+".stdout.csv"))){
                if(!line.startsWith("hold,"))continue;var row=line.split(",");int terrain=Integer.parseInt(row[1]),step=Integer.parseInt(row[2]);
                if(step==1)f=new SourceJumpGaugeRuntime(new SourceJumpGaugeRuntime.Fields(0,0,0,0,0,0,0,1,0,0),
                        mode.equals("027f")?SourceJumpGaugeRuntime.Precision.X87_027F:SourceJumpGaugeRuntime.Precision.X87_037F);
                var r=f.update(step,input(Integer.parseInt(row[3]),terrain,0x20,0,false),store,()->debit(0),
                        raw->SourceJumpCurve.sourceReleasedVerticalStep(raw.ac(),1,terrain),x->fail(),(o,h)->{});
                assertTrue(r.resolved());
                assertEquals(row[4],String.format("%08X",Float.floatToRawIntBits(f.fields().b8())),mode+" time "+line);
                assertEquals(row[5],String.format("%08X",Float.floatToRawIntBits(f.fields().ac())),mode+" motion "+line);
                assertEquals(Integer.parseInt(row[6]),f.fields().b6());assertEquals(Integer.parseInt(row[7]),f.fields().bd());count++;
            }
            assertEquals(252,count);
        }
    }
}
