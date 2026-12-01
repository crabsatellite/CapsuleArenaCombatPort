package dev.capsulearena.client.audio;

import dev.capsulearena.combat.AttackState;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceMovementAudioTest {
    @Test
    void normalAndSpaceTerrainThrusterContinuityAcrossBoostJumpAndLanding() {
        assertEquals(SourceMovementAudio.Mode.THRUSTER,
                SourceMovementAudio.select(MovementState.BOOST_DASH, AttackState.IDLE,
                        SourceJumpActionRuntime.JUMP, false, false, false));
        assertEquals(SourceMovementAudio.Mode.THRUSTER,
                SourceMovementAudio.select(MovementState.BOOST_END, AttackState.IDLE,
                        SourceJumpActionRuntime.JUMP, false, false, false));
        assertEquals(SourceMovementAudio.Mode.THRUSTER,
                SourceMovementAudio.select(MovementState.WAIT, AttackState.IDLE,
                        SourceJumpActionRuntime.JUMP, false, false, false));
        assertEquals(SourceMovementAudio.Mode.SILENT,
                SourceMovementAudio.select(MovementState.WAIT, AttackState.IDLE,
                        SourceJumpActionRuntime.LANDING, false, false, false));

        assertEquals(SourceMovementAudio.Mode.THRUSTER,
                SourceMovementAudio.select(MovementState.BOOST_DASH, AttackState.IDLE,
                        SourceJumpActionRuntime.JUMP, true, false, false));
        assertEquals(SourceMovementAudio.Mode.SPACE_IDLE,
                SourceMovementAudio.select(MovementState.BOOST_END, AttackState.IDLE,
                        SourceJumpActionRuntime.JUMP, true, false, false));
        assertEquals(SourceMovementAudio.Mode.SILENT,
                SourceMovementAudio.select(MovementState.WAIT, AttackState.IDLE,
                        SourceJumpActionRuntime.LANDING, true, false, false));
    }
}
