package dev.capsulearena.battle;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PracticeBotPlannerTest {
    private final List<PracticeBotPlanner.Weapon> w=List.of(new PracticeBotPlanner.Weapon(0,true,4,true),
            new PracticeBotPlanner.Weapon(1,false,20,true),new PracticeBotPlanner.Weapon(2,false,40,true));
    @Test void sourceRangeAndCurrentUsableSlotControlChoiceWithoutSelectionOscillation() {
        assertEquals(0,PracticeBotPlanner.choose(3,true,1,w).slot());
        assertEquals(1,PracticeBotPlanner.choose(12,true,1,w).slot());
        assertEquals(2,PracticeBotPlanner.choose(12,true,0,w).slot());
    }
    @Test void commandsApproachBoostAndFireButNeverThroughOcclusion() {
        var chase=PracticeBotPlanner.choose(70,true,2,w);assertTrue(chase.boost());assertEquals(1,chase.forward());assertFalse(chase.fire());
        var aim=PracticeBotPlanner.choose(12,true,2,w);assertTrue(aim.fire());assertEquals(0,aim.forward());
        var wall=PracticeBotPlanner.choose(12,false,2,w);assertFalse(wall.fire());assertEquals(1,wall.forward());
    }
    @Test void emptyBanksWaitForNaturalReloadAndRejectInvalidGeometry() {
        assertEquals(PracticeBotPlanner.Plan.NEUTRAL,PracticeBotPlanner.choose(3,true,1,List.of()));
        assertEquals(PracticeBotPlanner.Plan.NEUTRAL,PracticeBotPlanner.choose(3,true,1,List.of(new PracticeBotPlanner.Weapon(1,false,20,false))));
        assertThrows(IllegalArgumentException.class,()->PracticeBotPlanner.choose(Double.NaN,true,1,w));
        assertThrows(IllegalArgumentException.class,()->new PracticeBotPlanner.Weapon(4,false,20,true));
    }
}
