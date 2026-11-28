package dev.combatcontent.kernel;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.combatcontent.kernel.ReactionTimeline.*;

class ReactionTimelineTest {
    private Definition<String> definition(){return new Definition<>(new SampledActionClock.Definition<>(4,new SampledActionClock.Timing(.5f,2,256),List.of(new SampledActionClock.Instruction<>(1,0,new SampledActionClock.Rate(2),new Event<>("rate",false)),new SampledActionClock.Instruction<>(1,1,new SampledActionClock.Mark(),new Event<>("pause",true)))),2,2,.5f);}
    @Test void pauseResumeUsesOneSampledActionAndStatusExpiresAfterMovementCompletes(){
        var c=new Clock<>(definition(),true);c.advance(false,true);assertEquals(Stage.HELD,c.sample().stage());assertEquals(1,c.sample().frame());assertEquals(0,c.sample().rate());
        c.advance(false,true);assertEquals(Stage.HELD,c.sample().stage(),"movement transition is queued, not applied retroactively");
        c.advance(false,true);assertEquals(Stage.GETUP,c.sample().stage());assertEquals(1,c.sample().frame());assertEquals(.5f,c.sample().rate());
        int budget=100;while(c.sample().stage()!=Stage.TAIL&&--budget>0)c.advance(false,true);assertTrue(budget>0);assertEquals(2,c.sample().tailUpdates());assertEquals(4,c.sample().frame());
        c.advance(false,true);assertEquals(Stage.TAIL,c.sample().stage());c.advance(false,true);assertEquals(Stage.DONE,c.sample().stage());assertTrue(c.statusClock().normalRequested());assertNull(c.advanceModelPhase());
    }
    @Test void foreignReceiptsAndStatusReplacementNeverChangeTheInstalledMovementOwner(){
        var a=new Clock<>(definition(),true);var b=new Clock<>(definition(),true);assertEquals(Request.NONE,b.advanceMovePhase(a.advanceModelPhase(),false,false));assertEquals(Stage.FALLING,b.sample().stage());assertEquals(0,b.sample().frame());
        var status=new StatusClock(2);status.beginTail();status.beforeMove(true);status.afterMove(true);var replacement=new Clock<>(definition(),false,status);assertEquals(1,replacement.sample().statusCounter());replacement.acceptNormalStatus();assertTrue(replacement.sample().movementLocked());replacement.exitMovementOwner();assertEquals(Stage.DETACHED,replacement.sample().stage());assertFalse(status.normalRequested());
        assertThrows(IllegalArgumentException.class,()->new Clock<>(definition(),false,new StatusClock(3)));
        var clock=new SampledActionClock<>(definition().action(),1);clock.advance();clock.suspend();var frozen=clock.snapshot();assertEquals(frozen.frame(),SampledActionClock.project(definition().action(),frozen,10).frame());assertEquals(frozen,clock.snapshot());clock.writeRate(.5f);assertTrue(clock.advance().frame()>frozen.frame());
    }
}
