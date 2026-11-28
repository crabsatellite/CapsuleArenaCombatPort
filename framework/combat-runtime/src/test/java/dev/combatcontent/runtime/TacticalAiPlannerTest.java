package dev.combatcontent.runtime;

import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.TacticalAiPolicy;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TacticalAiPlannerTest {
    private TacticalAiPolicy policy(String difficulty) {
        return new TacticalAiPolicy(new ContentId("example:ai/"+difficulty),difficulty,
                difficulty.equals("easy")?"nearest":"opportunity",difficulty.equals("medium")?600:0,
                2500,450,600,1500,700,3000,.2f,.18f,true,true,true,true,true,"opportunity");
    }
    private final List<TacticalAiPlanner.Weapon> weapons=List.of(
            new TacticalAiPlanner.Weapon(0,true,false,3,100,500,true,true),
            new TacticalAiPlanner.Weapon(1,false,true,25,40,500,true,true),
            new TacticalAiPlanner.Weapon(2,false,false,40,60,1000,true,true));

    @Test void protectedAndHiddenTargetsCannotWinOpportunitySelection() {
        var candidates=List.of(new TacticalAiPlanner.Target(1,2,1,true,true),
                new TacticalAiPlanner.Target(2,5,1,false,false),new TacticalAiPlanner.Target(3,10,60,true,false),
                new TacticalAiPlanner.Target(4,20,40,true,false));
        assertEquals(3,TacticalAiPlanner.target(policy("easy"),candidates,weapons).id());
        assertEquals(4,TacticalAiPlanner.target(policy("medium"),candidates,weapons).id());
        assertNull(TacticalAiPlanner.target(policy("hard"),candidates.subList(0,2),weapons));
    }
    @Test void actualRangeReadinessAndFinisherControlSelectionWithoutCooldownChurn() {
        assertEquals(0,TacticalAiPlanner.weapon(policy("hard"),new TacticalAiPlanner.Target(1,2,100,true,false),0,weapons).slot());
        assertEquals(1,TacticalAiPlanner.weapon(policy("medium"),new TacticalAiPlanner.Target(1,10,20,true,false),1,weapons).slot());
        var empty=List.of(new TacticalAiPlanner.Weapon(1,false,true,25,40,500,false,false));
        assertNull(TacticalAiPlanner.weapon(policy("hard"),new TacticalAiPlanner.Target(1,10,100,true,false),1,empty));
    }
}
