package dev.capsulearena.client.animation;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import dev.capsulearena.movement.MovementState;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedInitCarrierContractTest {
    @Test void sourceAdmissionAndRendererUseFrozenCarrierNotCurrentSteering()throws Exception {
        String entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("entityData.set(RANGED_INIT_MOVEMENT_STATE,movementFSM.getCurrentState().getStateId())"));
        assertTrue(entity.contains("entityData.set(RANGED_INIT_DIRECTION,getMovementDirection())"));
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String resolver=renderer.substring(renderer.indexOf("public static dev.capsulearena.client.animation.SourceRangedAnimationSelection sourceMovingRangedAnimation("),renderer.indexOf("static AnimationSlot resolveSlot("));
        assertTrue(resolver.contains("entity.getSourceRangedInitCommandType()"));
        assertTrue(resolver.contains("entity.getCombatPlaybackSourceAction()"));
        assertTrue(resolver.contains("entity.getSourceRangedInitDisposition()"));
        assertFalse(resolver.contains("entity.getVisualMovementFsmState(),entity.getMovementDirection()"));
    }
    @Test void liveOppositeDirectionWouldChooseAnotherProgramAndIsNotTheSameInit(){
        var names=List.of("atk01_stay","atk01_run","atk01_dash");
        assertEquals("atk01_run_left",SourceRangedAnimationAction.resolve(names,MovementState.RUN,4));
        assertEquals("atk01_run_right",SourceRangedAnimationAction.resolve(names,MovementState.RUN,3));
        assertNotEquals(SourceRangedAnimationAction.resolve(names,MovementState.RUN,4),SourceRangedAnimationAction.resolve(names,MovementState.RUN,3));
    }
}
