package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourcePrimaryAttackCursorTest {
    private static SourceActionTiming.Profile interleavedProfile(){
        return new SourceActionTiming.Profile("source-model","source-action","source-ani",List.of(
                new SourceActionTiming.Control(1,0,15,10),new SourceActionTiming.Control(1,1,12,1),
                new SourceActionTiming.Control(2,2,15,20),new SourceActionTiming.Control(2,3,12,7),
                new SourceActionTiming.Control(3,4,15,30),new SourceActionTiming.Control(3,5,12,8)));
    }
    @Test void eachFactorySeesItsOwnCompletedModelUpdateNotLaterMovement(){
        var profile=interleavedProfile();var plan=SourceActionTiming.resolve(profile,4,2);
        var model=new SourceOwnerAxisMotionCursor(profile,4,2);var messages=new SourcePrimaryAttackCursor(plan);
        var order=new ArrayList<String>();double[] position={0};
        messages.advanceMinecraftTick(model,receipt->{
            for(var motion:receipt.motions())position[0]+=motion.distanceRaw();
            order.add("model"+receipt.sourceUpdate());
        },message->order.add("message"+message.value()+"@"+(int)position[0]),()->true);
        assertEquals(List.of("model1","message1@10","model2","message7@30","model3","message8@60"),order);
        assertEquals(3,model.sourceUpdate());assertEquals(3,messages.sourceUpdate());
        var legacyModel=new SourceOwnerAxisMotionCursor(profile,4,2);
        assertEquals(60,legacyModel.advanceMinecraftTick().stream().mapToDouble(SourceActionTiming.Motion::distanceRaw).sum(),0);
    }
    @Test void messageCallbackCannotConsumeAFutureUpdateOrReplacedEpoch(){
        var profile=interleavedProfile();var plan=SourceActionTiming.resolve(profile,4,2);
        for(boolean cancel:List.of(true,false)){
            var model=new SourceOwnerAxisMotionCursor(profile,4,2);var messages=new SourcePrimaryAttackCursor(plan);
            boolean[] current={true};var observed=new ArrayList<Integer>();
            messages.advanceMinecraftTick(model,receipt->{},message->{
                observed.add(message.value());if(cancel)messages.cancel();else current[0]=false;
            },()->current[0]);
            assertEquals(List.of(1),observed);assertEquals(1,model.sourceUpdate());assertEquals(1,messages.sourceUpdate());
        }
    }
    @Test void divergentClockCannotBeSilentlyRetimed(){
        var profile=interleavedProfile();var plan=SourceActionTiming.resolve(profile,4,2);
        var model=new SourceOwnerAxisMotionCursor(profile,4,2);model.advanceSourceUpdateReceipt();
        assertThrows(IllegalStateException.class,()->new SourcePrimaryAttackCursor(plan)
                .advanceMinecraftTick(model,receipt->{},message->{},()->true));
    }
    @Test void liveRateWriterDeliversActualOwnerPointInsteadOfStalePlanPrediction(){
        var profile=new SourceActionTiming.Profile("fixture","action","clip",List.of(new SourceActionTiming.Control(2,0,12,1)));
        var plan=SourceActionTiming.resolveSampled(profile,20,1);assertEquals(4,plan.messages().getFirst().sourceUpdate());
        var model=new SourceOwnerAxisMotionCursor(profile,20,1);assertFalse(model.retainedModelOwnsClock());assertTrue(model.receiptOwnsMessages());
        var messages=new SourcePrimaryAttackCursor(plan);var delivered=new ArrayList<SourceActionTiming.Message>();
        messages.advanceMinecraftTick(model,receipt->{if(receipt.sourceUpdate()==1)model.writeExternalRate(4);},delivered::add,()->true);
        assertEquals(1,delivered.size());assertEquals(2,delivered.getFirst().sourceUpdate(),"source MODEL already crossed frame2; old plan incorrectly waited until update4");
        assertEquals(3,model.sourceUpdate());assertEquals(3,messages.sourceUpdate());
    }
    @Test void everyLiteralOrdinaryMotionProgramPairsTheOriginalPointPrefixExactly(){
        String[][] cases={{"2218","atk01_stay03","11709"},{"4494","atk03_stay","11709"},
                {"5551","atk03_stay","35786"},{"3245","atk05_stay","33150"},{"16617","atk05_stay01","5956"}};
        int[] frames={43,43,51,36,61};float[] rates={2.4f,2,2.5f,1.5f,2};int points=0;
        for(int index=0;index<cases.length;index++){
            var c=cases[index];var profile=SourceActionControlRegistry.get(c[0],c[1],c[2]);assertNotNull(profile);
            var plan=SourceActionTiming.resolve(profile,frames[index],rates[index],true);
            var model=new SourceOwnerAxisMotionCursor(profile,frames[index],rates[index]);
            var messages=new SourcePrimaryAttackCursor(plan);var emitted=new ArrayList<SourceActionTiming.Message>();
            double[] prefix={0};
            for(int tick=0;tick<plan.durationTicks20()+2;tick++)messages.advanceMinecraftTick(model,
                    receipt->{for(var motion:receipt.motions())prefix[0]+=motion.distanceRaw();},message->{
                        double expected=plan.motions().stream().filter(m->m.sourceUpdate()<=message.sourceUpdate())
                                .mapToDouble(SourceActionTiming.Motion::distanceRaw).sum();
                        assertEquals(expected,prefix[0],1e-7);assertEquals(message.sourceUpdate(),model.sourceUpdate());emitted.add(message);
                    },()->true);
            var expected=plan.messages().stream().filter(m->m.value()==1||m.value()==7||m.value()==8).toList();
            assertEquals(expected,emitted);points+=emitted.size();
        }
        assertEquals(5,points);
    }
    @Test void allFiveRx78PointsFireOnceInTheirSourceOrderWithoutHeldRetrigger() {
        var profile = SourceActionControlRegistry.get("0209", "atk03_stay", "2931");
        var cursor = new SourcePrimaryAttackCursor(SourceActionTiming.resolve(profile, 16, 1.3f));
        List<Integer> frames = new ArrayList<>(), ticks = new ArrayList<>();
        for (int tick = 1; tick <= 40; tick++) for (var p : cursor.advanceMinecraftTick()) { frames.add(p.frame());ticks.add(tick); }
        assertEquals(List.of(2, 5, 8, 11, 14), frames);
        assertEquals(List.of(2, 3, 5, 6, 8), ticks);
    }
    @Test void sameTickPointsKeepDistinctOrdinalsAndCancellationStopsFuturePoints() {
        var p = new SourceActionTiming.Plan(10, List.of(new SourceActionTiming.Message(1, 0, 2, 1),
                new SourceActionTiming.Message(1, 0, 3, 1), new SourceActionTiming.Message(5, 2, 4, 1)), List.of(), List.of(1, 2, 5));
        var cursor = new SourcePrimaryAttackCursor(p);
        assertEquals(List.of(2, 3), cursor.advanceMinecraftTick().stream().map(SourceActionTiming.Message::ordinal).toList());
        cursor.cancel();assertTrue(cursor.advanceMinecraftTick().isEmpty());
    }
    @Test void unreachablePointsDoNotBorrowAnEarlierPresentationRelease() {
        var p = new SourceActionTiming.Plan(3, List.of(), List.of(), List.of(1, 2));
        var cursor = new SourcePrimaryAttackCursor(p);
        assertTrue(cursor.advanceMinecraftTick().isEmpty());assertTrue(cursor.advanceMinecraftTick().isEmpty());
    }
    @Test void secondaryFactoryModesRetainTheirModesNotPrimaryAliases() {
        for (int mode : new int[]{7, 8}) {
            var p = new SourceActionTiming.Plan(3, List.of(new SourceActionTiming.Message(1, 0, 0, mode)), List.of(), List.of(1));
            assertTrue(SourcePrimaryAttackCursor.eligible(p));
            assertEquals(mode,new SourcePrimaryAttackCursor(p).advanceMinecraftTick().getFirst().value());
        }
    }
}
