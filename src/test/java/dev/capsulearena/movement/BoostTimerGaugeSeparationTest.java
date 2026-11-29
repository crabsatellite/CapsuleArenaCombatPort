package dev.capsulearena.movement;

import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Compatibility accounting boundaries, not native Feature/B6/B7 parity. */
class BoostTimerGaugeSeparationTest {
    @Test void compatibilityTimersCannotWriteGauge(){
        var boost=new BoostSystem();boost.setBoostGauge(37.125f);
        for(int tick=0;tick<35;tick++)boost.tickCompatibilityTimers(false,true,true);
        assertEquals(37.125f,boost.getBoostGauge());assertTrue(boost.isInFlight());
        boost.tickCompatibilityTimers(true,false,false);
        assertEquals(37.125f,boost.getBoostGauge());assertFalse(boost.isInFlight());
    }
    @Test void aCompatibilityBudgetStepExecutesOnceNotThreeTimes(){
        var boost=new BoostSystem();boost.setBoostGauge(30);
        var budget=new SourceJumpGaugeBudget(.75f,.25f,true,false);
        boost.advanceCompatibilityGaugeStep(false,true,false,budget);
        assertEquals(29.25f,boost.getBoostGauge());
        boost.advanceCompatibilityGaugeStep(false,true,false,budget);
        assertEquals(28.5f,boost.getBoostGauge());
    }
    @Test void sourceOwnedRegenerationSkipsOnlyTheCompatibilityRegeneration(){
        var owned=new BoostSystem();owned.setBoostGauge(30);
        owned.advanceCompatibilityGaugeStep(false,false,false,null,true);
        assertEquals(30f,owned.getBoostGauge(),"the native call or its absence owns this step's regeneration");
        owned.advanceCompatibilityGaugeStep(false,false,false,new SourceJumpGaugeBudget(.75f,.25f,false,true),true);
        assertEquals(30f,owned.getBoostGauge());
        owned.advanceCompatibilityGaugeStep(false,true,false,new SourceJumpGaugeBudget(.75f,.25f,true,false),true);
        assertEquals(29.25f,owned.getBoostGauge(),"the Jump budget's debit is not regeneration");
        owned.advanceCompatibilityGaugeStep(false,false,true,null,true);
        assertTrue(owned.getBoostGauge()<29.25f,"a sustained drain is not regeneration");
        var unresolved=new BoostSystem();unresolved.setBoostGauge(30);
        unresolved.advanceCompatibilityGaugeStep(false,false,false,null,false);
        assertTrue(unresolved.getBoostGauge()>30f,"an unresolved step keeps the compatibility regeneration");
    }
    @Test void sustainedMoveAndHeldJumpChargeSeparateBudgets() {
        var movement = new BoostSystem();
        var combined = new BoostSystem();
        movement.setBoostGauge(30);
        combined.setBoostGauge(30);
        movement.advanceCompatibilityGaugeStep(false, true, true, null);
        combined.advanceCompatibilityGaugeStep(true, true, true, new SourceJumpGaugeBudget(.75f, .25f, true, false));
        assertEquals(movement.getBoostGauge() - .75f, combined.getBoostGauge(), .00001f);
    }

    @Test void airborneStepOnlyRegeneratesWithAnExplicitQualifiedBudget() {
        var boost = new BoostSystem();
        boost.setBoostGauge(30);
        boost.advanceCompatibilityGaugeStep(false, true, false, null);
        assertEquals(30, boost.getBoostGauge());
        boost.advanceCompatibilityGaugeStep(false, true, false, new SourceJumpGaugeBudget(.75f, .25f, false, true));
        assertEquals(30.25f, boost.getBoostGauge());
    }

    @Test void standaloneCompatibilityWrapperEqualsOneTimerAndThreeExplicitSteps(){
        for(boolean air:new boolean[]{false,true})for(boolean held:new boolean[]{false,true})
            for(boolean sustained:new boolean[]{false,true}){
                var batched=new BoostSystem();var explicit=new BoostSystem();
                batched.setBoostGauge(37.125f);explicit.setBoostGauge(37.125f);
                for(int tick=0;tick<40;tick++){
                    batched.tick(!air,held,air,sustained);
                    explicit.tickCompatibilityTimers(!air,held,air);
                    for(int step=0;step<3;step++)explicit.advanceCompatibilityGaugeStep(held,air,sustained,null);
                    assertEquals(batched.getBoostGauge(),explicit.getBoostGauge());
                    assertEquals(batched.isInFlight(),explicit.isInFlight());
                    assertEquals(batched.getDashTimer(),explicit.getDashTimer());
                }
            }
    }

    @Test void groundedCompatibilityFallbackRegeneratesWithExactBudgetWhenJumpIsNotHeld() {
        var boost = new BoostSystem();
        boost.setBoostGauge(40.0f);
        var budget = new SourceJumpGaugeBudget(0.58333337f, 0.25f, false, true);
        boost.advanceCompatibilityGaugeStep(false, false, false, budget, false);
        assertEquals(40.25f, boost.getBoostGauge());
        boost.advanceCompatibilityGaugeStep(false, false, true, budget, false);
        assertTrue(boost.getBoostGauge() < 40.25f, "sustained boost still drains without regenerating");
    }
}
