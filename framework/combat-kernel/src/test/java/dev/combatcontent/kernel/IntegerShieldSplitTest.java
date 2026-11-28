package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IntegerShieldSplitTest {
    @Test void partialShieldKeepsTheIndependentHealthShare() {
        var result=IntegerShieldSplit.resolve(100,40,50,50,50);
        assertEquals(new IntegerShieldSplit.Result(100,50,40,60,0,true,50),result);
    }

    @Test void fullShieldAbsorptionLeavesOnlyTheDeclaredHealthShare() {
        var result=IntegerShieldSplit.resolve(100,80,50,50,50);
        assertEquals(new IntegerShieldSplit.Result(100,50,50,50,30,false,50),result);
    }

    @Test void invalidSharesFailClosed() {
        assertThrows(IllegalArgumentException.class,()->IntegerShieldSplit.resolve(1,1,1,1,101));
        assertThrows(IllegalArgumentException.class,()->IntegerShieldSplit.resolve(-1,1,1,1,50));
    }
}
