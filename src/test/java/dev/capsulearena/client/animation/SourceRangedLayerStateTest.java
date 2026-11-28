package dev.capsulearena.client.animation;

import dev.capsulearena.movement.MovementState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedLayerStateTest {
    @Test void admittedJumpMemberSelectsCommandTwoDespiteLateMinecraftGroundCarrier(){
        assertFalse(SourceRangedLayerState.overlayCommand(true,MovementState.RUN,3));
        assertFalse(SourceRangedLayerState.overlayCommand(false,MovementState.WAIT,3));
        assertTrue(SourceRangedLayerState.overlayCommand(false,MovementState.BOOST_DASH,3));
    }
    @Test void airborneBoostDashRetainsTheOriginalUpperOverlayCommand() {
        assertTrue(SourceRangedLayerState.overlayCommand(false, MovementState.BOOST_DASH));
        assertFalse(SourceRangedLayerState.overlayCommand(false, MovementState.WAIT));
        assertFalse(SourceRangedLayerState.overlayCommand(false, MovementState.RUN));
        assertTrue(SourceRangedLayerState.overlayCommand(true, MovementState.RUN));
    }
    @Test void stationaryAdmissionKeepsTheFullAttackUntilANewMovementCommandArrives() {
        var layers = new SourceRangedLayerState();
        assertFalse(layers.observe(1, MovementState.WAIT, "wait_01"));
        assertFalse(layers.observe(1, MovementState.WAIT, "wait_01"));
        assertTrue(layers.observe(1, MovementState.WAIT, "run_left"));
        assertTrue(layers.observe(1, MovementState.WAIT, "wait_01"));
        assertFalse(layers.observe(2, MovementState.WAIT, "wait_01"));
    }
    @Test void admittedMovementAndLaterWaitDoNotSeekOrEraseTheUpperAction() {
        var layers = new SourceRangedLayerState();
        assertTrue(layers.observe(7, MovementState.BOOST_DASH, "boost_left_02"));
        assertTrue(layers.observe(7, MovementState.BOOST_DASH, "wait_01"));
        layers.clear();
        assertFalse(layers.observe(7, MovementState.WAIT, "wait_01"));
    }
}
