package dev.combatcontent.kernel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DistanceGainTest {
    @Test void callerParametersOwnTheNearBranchAndFarFalloff(){
        assertEquals(.8f,DistanceGain.linear(2,2,6,.8f,.4f));assertEquals(.2f,DistanceGain.linear(4,2,6,.8f,.4f));assertEquals(0,DistanceGain.linear(6,2,6,.8f,.4f));assertEquals(0,DistanceGain.linear(100,2,6,.8f,.4f));
        assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(DistanceGain.linear(0,0,1,-0f,1)));
    }
}
