package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MomentumTest {
    @Test void explicitlyDifferentYOperationsRetainTheirSignedZeroAndArithmeticGrouping(){
        var old=new Momentum.Vector(.3,-0d,-.8);var a=Momentum.scaleAndAddHorizontal(old,.24f,.12f,.6);var b=Momentum.scaleAndAdd(old,new Momentum.Vector(.24f,0,.12f),.6);
        assertEquals(Double.doubleToRawLongBits(-0d),Double.doubleToRawLongBits(a.y()));assertEquals(Double.doubleToRawLongBits(0d),Double.doubleToRawLongBits(b.y()));
        assertEquals(.3*.6+(double).24f,a.x());assertEquals(-.8*.6+(double).12f,a.z());
    }
}
