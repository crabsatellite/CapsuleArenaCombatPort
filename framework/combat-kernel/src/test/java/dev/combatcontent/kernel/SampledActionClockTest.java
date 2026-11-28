package dev.combatcontent.kernel;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static dev.combatcontent.kernel.SampledActionClock.*;
import static org.junit.jupiter.api.Assertions.*;

class SampledActionClockTest {
    private static Definition<String> authored()throws Exception{
        var root=JsonParser.parseString(Files.readString(Path.of("examples/training-action.json"))).getAsJsonObject();var t=root.getAsJsonObject("timing");
        var entries=new ArrayList<Instruction<String>>();
        for(var item:root.getAsJsonArray("instructions")){
            var e=item.getAsJsonObject();Operation op=switch(e.get("operation").getAsString()){
                case "rate"->new Rate(e.get("value").getAsFloat());case "gate"->new ResumeGate(e.get("steps").getAsInt(),e.get("suspend").getAsBoolean());case "mark"->new Mark();default->throw new IllegalArgumentException("unknown example operation");};
            entries.add(new Instruction<>(e.get("frame").getAsInt(),e.get("ordinal").getAsInt(),op,e.get("payload").getAsString()));
        }
        return new Definition<>(root.get("terminalFrame").getAsInt(),new Timing(t.get("secondsPerStep").getAsFloat(),t.get("framesPerSecond").getAsDouble(),t.get("counterPeriod").getAsInt()),entries);
    }
    @Test void originalExternalExampleExecutesRateMarkersAndStepCountedHold()throws Exception{
        var clock=new SampledActionClock<>(authored(),1);var one=clock.advance();assertEquals(.5f,one.frame());assertEquals(2,one.rate());
        var two=clock.advance();assertEquals(1.5f,two.frame());assertEquals("drill:contact",two.applied().getFirst().payload());
        assertEquals(0,clock.advance().rate());
        for(int i=0;i<2;i++)assertEquals(0,clock.advance().rate());
        var expiry=clock.advance();assertEquals(2.5f,expiry.frame());assertEquals(1,expiry.rate());
        var recovered=clock.advance();assertEquals(3,recovered.frame());assertEquals("drill:recover",recovered.applied().getFirst().payload());
        assertThrows(UnsupportedOperationException.class,()->two.applied().clear());
    }
    @Test void projectionRestoreReconciliationAndCancellationHaveOneOwner()throws Exception{
        var definition=authored();var clock=new SampledActionClock<>(definition,1);clock.advance();clock.advance();var before=clock.snapshot();
        var projection=SampledActionClock.project(definition,before,.5);assertEquals(2,projection.frame());assertEquals(before,clock.snapshot());
        var restored=new SampledActionClock<>(definition,before);assertEquals(clock.advance(),restored.advance());
        var ahead=clock.snapshot();clock.reconcile(new State(1,0,3,3,0,0,1));var corrected=clock.snapshot();
        assertEquals(ahead.frame(),corrected.frame());assertEquals(ahead.step(),corrected.step());assertEquals(3,corrected.rate());assertEquals(3,corrected.resumeRate());
        clock.cancel();var cancelled=clock.snapshot();assertTrue(clock.advance().applied().isEmpty());assertEquals(cancelled,clock.snapshot());
        clock.reconcile(corrected);assertFalse(clock.cancelled());assertEquals(corrected,clock.snapshot());
    }
    @Test void explicitCounterCycleAndZeroGateDoNotInventResumeWrites(){
        var definition=new Definition<String>(8,new Timing(.1f,10,8),List.of());
        var clock=new SampledActionClock<>(definition,new State(5,0,0,1,3,7,0));
        assertEquals(0,clock.advance().rate());assertEquals(0,clock.snapshot().gateCounter());
        clock.advance();clock.advance();assertEquals(1,clock.advance().rate());assertEquals(0,clock.snapshot().frame());
        var cancelGate=new Definition<>(8,definition.timing(),List.of(new Instruction<>(0,0,new ResumeGate(0,false),"cancel")));
        var cleared=new SampledActionClock<>(cancelGate,new State(0,0,0,1,3,2,0));assertEquals(1,cleared.advance().rate());assertEquals(0,cleared.snapshot().gateTarget());
        var held=new SampledActionClock<>(cancelGate,new State(0,0,0,1,3,1,0));assertEquals(0,held.advance().rate());assertEquals(0,held.snapshot().gateTarget());
    }
    @Test void invalidDomainsOrderingAndProjectionBudgetsFailExplicitly()throws Exception{
        assertThrows(IllegalArgumentException.class,()->new Timing(Float.NaN,24,8));assertThrows(IllegalArgumentException.class,()->new Rate(0));
        assertThrows(IllegalArgumentException.class,()->new Timing(Float.MAX_VALUE,Double.MAX_VALUE,8));
        assertThrows(IllegalArgumentException.class,()->new Timing(Float.MIN_VALUE,Double.MIN_VALUE,8));
        var a=new Instruction<>(1,0,new Mark(),"a");assertThrows(IllegalArgumentException.class,()->new Definition<>(8,new Timing(.1f,10,8),List.of(a,a)));
        assertThrows(IllegalArgumentException.class,()->new Definition<>(8,new Timing(.1f,10,8),List.of(new Instruction<>(0,0,new ResumeGate(8,true),"hold"))));
        var definition=authored();var clock=new SampledActionClock<>(definition,1);
        for(double d:new double[]{-1,Double.NaN,Double.POSITIVE_INFINITY,1_000_001})assertThrows(IllegalArgumentException.class,()->SampledActionClock.project(definition,clock.snapshot(),d));
        assertThrows(IllegalArgumentException.class,()->new SampledActionClock<>(definition,new State(1,9,1,1,0,0,0)));
        var single=new SampledActionClock<>(new Definition<>(0,definition.timing(),List.of(new Instruction<>(0,0,new Mark(),"start"))),1);
        assertEquals("start",single.advance().applied().getFirst().payload());assertTrue(single.advance().applied().isEmpty());
        var exhausted=new SampledActionClock<>(definition,new State(Integer.MAX_VALUE,0,1,1,0,0,Integer.MAX_VALUE));var unchanged=exhausted.snapshot();
        assertThrows(IllegalStateException.class,exhausted::advance);assertThrows(IllegalStateException.class,()->exhausted.writeRate(2));assertEquals(unchanged,exhausted.snapshot());
    }
}
