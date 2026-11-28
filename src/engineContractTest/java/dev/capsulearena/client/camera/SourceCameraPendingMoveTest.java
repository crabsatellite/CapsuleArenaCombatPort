package dev.capsulearena.client.camera;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.movement.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual camera predicate and real pending Move slot; no world or GL boot. */
class SourceCameraPendingMoveTest {
    @Test void pendingFourEnablesZoomAndANewerPendingHitDisablesItBeforeEntry(){
        var move=new MovementFSM();move.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public int movementAnimationTerminalFrame(String action){return 1;}
            @Override public float movementAnimationPlaybackRate(String action){return 2;}
        });
        var input=InputState.fromSourceDirection(1,false,true,false,false,false);
        move.tick(InputState.NEUTRAL,100);move.boostInit(1);assertFalse(ArenaCameraController.forwardBoostRequested(move));
        move.beginMinecraftTick(input,input,100);
        try{
            move.advanceSourceStep(0);assertEquals(MovementState.BOOST_START,move.getCurrentState());
            assertEquals(MovementState.BOOST_DASH,move.getPendingSourceState());
            assertTrue(ArenaCameraController.forwardBoostRequested(move),"BE38F0 sees pending4 before entry");
            move.advanceSourceStep(1);assertTrue(ArenaCameraController.forwardBoostRequested(move));
            move.requestHitReaction(new Vec3(1,0,0),0,false);
            assertEquals(MovementState.BOOST_DASH,move.getCurrentState());
            assertFalse(ArenaCameraController.forwardBoostRequested(move),"pending hit must override current4");
            move.advanceSourceStep(2);move.endMinecraftTick();
        }finally{move.abortMinecraftTick();}
    }
    @Test void onlyLiteralForwardDirectionOneAdmitsTheNativeZoom(){
        assertFalse(ArenaCameraController.forwardBoostRequested(null));
        for(int direction:List.of(2,3,4,5,6,7,8)){
            var move=new MovementFSM();move.tick(InputState.NEUTRAL,100);move.boostInit(direction);move.boostDashInit();
            assertEquals(direction,move.getBoostDirection());
            assertFalse(ArenaCameraController.forwardBoostRequested(move));
        }
    }
}
