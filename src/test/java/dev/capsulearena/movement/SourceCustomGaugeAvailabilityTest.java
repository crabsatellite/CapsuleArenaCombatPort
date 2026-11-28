package dev.capsulearena.movement;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Current0234/0235 source-backed profiles must reach the existing loadout API,
 * not live only in a separate extractor. Not full native admission parity. */
class SourceCustomGaugeAvailabilityTest {
    @Test void existingMovementSelectionIsARealPositiveControl(){
        assertTrue(SourceCustomMovementSkillRegistry.getSkillIds().contains(30187));
        assertDoesNotThrow(()->SourceCustomMovementSkillRegistry.resolve(List.of(30187)));
    }
    @Test void gaugeAndZeroPayloadFeatureProfilesAreActuallySelectable(){
        for(int id:new int[]{30190,30191,30192,30024,30025,30034,30035,30036}){
            assertTrue(SourceCustomMovementSkillRegistry.getSkillIds().contains(id),"source gauge option owner absent: "+id);
            assertEquals(List.of(id),assertDoesNotThrow(()->SourceCustomMovementSkillRegistry.resolve(List.of(id))).skillIds());
        }
        assertEquals(SourceCustomGaugeRegistry.skillIds(),SourceCustomMovementSkillRegistry.getSkillIds());
        for(int id:SourceCustomGaugeRegistry.skillIds()) {
            assertDoesNotThrow(()->SourceCustomMovementSkillRegistry.resolve(List.of(id)),"old-family fallback failed: "+id);
            assertDoesNotThrow(()->SourceCustomGaugeRegistry.resolve(List.of(id)),"raw carrier failed: "+id);
        }
    }
}
