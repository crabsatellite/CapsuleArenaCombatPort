package dev.capsulearena.client.animation;
import dev.capsulearena.client.render.SourceModelPlaybackState;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class AnimationParkingStateTest {
    @Test void parkingRestoresLiteralFrameLoopRateFinishedAndScheduleWithoutPlay() {
        var clip=AnimationClip.sourceModelRestOnly();var a=new AnimationState();a.play(clip,true,1.25f);
        var segments=new ArrayList<>(List.of(new AnimationState.SpeedSegment(0,10,.7f)));
        a.setSpeedSchedule(segments);a.setWeight(.3f);var snapshot=a.snapshot();segments.clear();
        var b=new AnimationState();b.play(null,false,3);b.restore(snapshot);
        assertEquals(snapshot,b.snapshot());assertSame(clip,b.getClip());assertEquals(.7f,b.getSpeed());
        b.play(null,false,1);assertSame(clip,snapshot.clip());assertEquals(1,snapshot.speedSchedule().size());
        assertThrows(UnsupportedOperationException.class,()->snapshot.speedSchedule().clear());
    }
    @Test void retainedExternalCallReplacesObsRateWithoutAnObsRewindOrReplay() {
        var rate=new SourceModelPlaybackState();rate.enterOrUpdateExternal(13,1);rate.program(.4f);
        var saved=rate.snapshot();var other=new SourceModelPlaybackState();other.restore(saved);
        assertEquals(saved,other.snapshot());other.reenterExternal(1);
        assertEquals(1,other.rate());assertEquals(13,other.snapshot().actionEpoch());
        assertEquals(1,other.snapshot().commands());assertFalse(other.snapshot().obsOverride());
        other.enterOrUpdateExternal(13,1);assertEquals(1,other.rate());
    }
    @Test void rangedSecondaryAdmissionStateBelongsToItsModel() {
        var a=new SourceRangedLayerState();assertFalse(a.observe(1,dev.capsulearena.movement.MovementState.WAIT,"wait_01"));
        a.observe(1,dev.capsulearena.movement.MovementState.WAIT,"run_left");var saved=a.snapshot();
        a.clear();a.restore(saved);assertTrue(a.observe(1,dev.capsulearena.movement.MovementState.WAIT,"wait_01"));
    }
}
