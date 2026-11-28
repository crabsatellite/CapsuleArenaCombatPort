package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real MovementFSM recurrence/request points, no Minecraft/device start.
 * Supplied gate snapshots do not claim original scene membership/lifetime. */
class SourceMovementWriterPointTest {
    private static SourceMovementAnimationWriter.Gates ordinary(){
        return new SourceMovementAnimationWriter.Gates(NO,NO,NO,NO,1,NO,-1,-1,0,UNKNOWN);
    }
    private record Event(SourceMovementAnimationWriter.Site site,int step,
            SourceMovementAnimationWriter.Decision decision,Vec3 velocity) {}
    private MovementFSM observed(List<Event> events,SourceMovementAnimationWriter.Gates gates){
        var movement=new MovementFSM();
        movement.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public SourceMovementAnimationWriter.Gates movementAnimationGates(SourceMovementAnimationWriter.Site site){return gates;}
            @Override public void movementAnimationDecision(SourceMovementAnimationWriter.Site site,int step,SourceMovementAnimationWriter.Decision decision){
                events.add(new Event(site,step,decision,movement.getVelocity()));
            }
            @Override public void playMovementAnimation(String action,boolean loop){fail("WAIT/RUN must not use the lossy legacy hook");}
        });return movement;
    }
    @Test void runEntryDoesNotPlayAndThreeUnchangedSourceUpdatesEachWriteThePostRecurrenceRate(){
        var events=new ArrayList<Event>();var movement=observed(events,ordinary());
        movement.setMaxRunSpeed(.13449999f);movement.setVelocity(new Vec3(.03,0,.02));
        var input=InputState.fromSourceDirection(1,false,false,false,false,false);
        movement.runInit(input);assertTrue(events.isEmpty(),"native RUN entry is not the writer");
        movement.tick(input,100);assertEquals(3,events.size());
        double x=.03,z=.02;
        for(int i=0;i<3;i++){
            x*=.6;z=z*.6+movement.getMaxRunSpeed();var event=events.get(i);
            assertEquals(i+1,event.step());assertEquals(SourceMovementAnimationWriter.Site.RUN_UPDATE,event.site());
            assertEquals(SourceMovementAnimationWriter.Disposition.WRITE,event.decision().disposition());
            var request=event.decision().request();assertEquals("run_forward",request.action());assertEquals(2,request.command());
            assertEquals(x,event.velocity().x,1e-12);assertEquals(z,event.velocity().z,1e-12);
            assertEquals(SourceMovementAnimationRate.runRateFromMinecraftSpeed(Math.sqrt(x*x+z*z)),request.entryRate());
        }
        assertNotEquals(events.getFirst().decision().request().entryRate(),events.getLast().decision().request().entryRate());
    }
    @Test void directionChangeStillProducesExactlyOneWriterPerSourceUpdateNotAnExtraNameChangePlay(){
        var events=new ArrayList<Event>();var movement=observed(events,ordinary());
        var forward=InputState.fromSourceDirection(1,false,false,false,false,false);
        var right=InputState.fromSourceDirection(3,false,false,false,false,false);
        movement.runInit(forward);movement.tick(forward,right,100);
        assertEquals(List.of("run_forward","run_right","run_right"),events.stream().map(e->e.decision().request().action()).toList());
        assertEquals(List.of(1,2,3),events.stream().map(Event::step).toList());
    }
    @Test void waitUsesTheSuppliedNativeGateNotVanillaGroundAndKeepsBlockedSeparateFromUnknown(){
        var events=new ArrayList<Event>();var movement=observed(events,ordinary());
        movement.setOnGround(false);movement.waitInit();
        assertEquals("wait_01",events.getLast().decision().request().action());assertEquals(0,events.getLast().step());
        var air=new SourceMovementAnimationWriter.Gates(NO,NO,UNKNOWN,NO,-1,UNKNOWN,-1,-1,0x400,NO);
        events.clear();movement=observed(events,air);movement.setOnGround(true);movement.waitInit();
        assertEquals("jump_02",events.getLast().decision().request().action());
        events.clear();movement=observed(events,new SourceMovementAnimationWriter.Gates(YES,UNKNOWN,UNKNOWN,UNKNOWN,-1,UNKNOWN,-1,-1,null,UNKNOWN));
        movement.waitInit();assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,events.getLast().decision().disposition());
        events.clear();movement=observed(events,SourceMovementAnimationWriter.Gates.unknown());movement.waitInit();
        assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,events.getLast().decision().disposition());
    }
}
