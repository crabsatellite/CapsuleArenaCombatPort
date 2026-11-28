package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceTagShipDataTest {
    private static final SourceTagSwitchRuntime.Modifiers NONE=new SourceTagSwitchRuntime.Modifiers(0,0,0,0);
    @Test void allCurrentShipsKeepLiteralFieldsAndIndependentSkills() {
        assertEquals(27,SourceTagShipData.profiles().size());
        var first=SourceTagShipData.profile(270001);
        assertEquals(8,first.minCostByteRaw());assertEquals(10,first.maxCostByteRaw());
        assertEquals(3,first.tagCountByteRaw());assertEquals(35,first.tagCooldownByteRaw());
        assertEquals(2000f,first.maxEnergyRaw());assertEquals(1000f,first.maxEnergyCostRaw());
        assertEquals(277024,first.skill1Raw());assertEquals(277015,first.skill2Raw());
        assertEquals(2,SourceTagShipData.profile(270007).tagCarrier(NONE).remainingCountByteRaw());
        assertEquals(20,SourceTagShipData.profile(270007).tagCarrier(NONE).cooldownSecondsByteRaw());
        assertNull(SourceTagShipData.profile(0));assertNull(SourceTagShipData.profile(270028));
        assertThrows(UnsupportedOperationException.class,()->SourceTagShipData.profiles().clear());
    }
    @Test void zeroAndSpecialCountsArePreservedBeforeNativePostModifierClamps() {
        var zero=SourceTagShipData.profile(270015);assertEquals(0,zero.tagCountByteRaw());assertEquals(0,zero.tagCooldownByteRaw());
        assertEquals(0,zero.tagCarrier(NONE).remainingCountByteRaw());assertEquals(1,zero.tagCarrier(NONE).cooldownSecondsByteRaw());
        assertNull(SourceTagSwitchRuntime.consume(SourceTagSwitchRuntime.initial(zero.tagCarrier(NONE)),100));
        var special=SourceTagShipData.profile(270009);assertEquals(99,special.tagCountByteRaw());assertEquals(3,special.tagCooldownByteRaw());
        assertEquals(10,special.tagCarrier(NONE).remainingCountByteRaw());
        assertEquals(239,special.tagCarrier(new SourceTagSwitchRuntime.Modifiers(0,20,0,0)).cooldownSecondsByteRaw());
        assertEquals(5,SourceTagShipData.profile(270001).tagCarrier(new SourceTagSwitchRuntime.Modifiers(0,30,0,0)).cooldownSecondsByteRaw());
        assertEquals(0,SourceTagShipData.profile(270001).tagCarrier(NONE).outgoingShieldRepairWordRaw());
        assertThrows(IllegalArgumentException.class,()->new SourceTagSwitchRuntime.Modifiers(0,-1,0,0));
        assertThrows(IllegalArgumentException.class,()->new SourceTagSwitchRuntime.Modifiers(0,0,-1,0));
        assertThrows(IllegalArgumentException.class,()->new SourceTagSwitchRuntime.Modifiers(0,0,0,65536));
    }
}
