package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceTagSwitchRuntimeTest {
    @Test void firstSwapThenLiteralCooldownMinusOneAndFiniteCharges() {
        var s=SourceTagSwitchRuntime.initial(new SourceTagSwitchRuntime.Carrier(2,35,0,0));
        assertTrue(s.ready()); s=SourceTagSwitchRuntime.consume(s,100);
        assertEquals(1,s.remainingCountByteRaw()); assertFalse(s.ready());
        assertNull(SourceTagSwitchRuntime.consume(SourceTagSwitchRuntime.tick(s,133),133));
        s=SourceTagSwitchRuntime.consume(SourceTagSwitchRuntime.tick(s,134),134);
        assertEquals(0,s.remainingCountByteRaw()); assertFalse(SourceTagSwitchRuntime.tick(s,1000).ready());
        assertNull(SourceTagSwitchRuntime.consume(s,1000));
    }
    @Test void byteWrapPrecedesClampAndRepairUsesNativeLowUintSum() {
        var c=SourceTagSwitchRuntime.modified(255,5,2,10,6000,6000);
        assertEquals(1,c.remainingCountByteRaw()); assertEquals(251,c.cooldownSecondsByteRaw());
        assertEquals(5000,c.outgoingRepairUintRaw()); assertEquals(5000,c.outgoingShieldRepairWordRaw());
        assertEquals(1001,SourceTagSwitchRuntime.repairedHp(999,1001,c));
        assertEquals(4999,SourceTagSwitchRuntime.repairedHp(0xffff_ffffL,0xffff_ffffL,c));
        assertEquals(600,SourceTagSwitchRuntime.repairedShield(500,2000,100));
        assertEquals(2000,SourceTagSwitchRuntime.repairedShield(1999,2000,100));
        assertEquals(0,SourceTagSwitchRuntime.repairedShield(0,0,100));
        assertEquals(99,SourceTagSwitchRuntime.repairedShield(0xffff_ffffL,2000,100));
        assertThrows(IllegalArgumentException.class,()->new SourceTagSwitchRuntime.Carrier(11,0,0,0));
    }
    @Test void respawnClearsLastTimestampWithoutGrantingAnyChargeOrRelativeClockDelay() {
        var s=SourceTagSwitchRuntime.consume(SourceTagSwitchRuntime.initial(new SourceTagSwitchRuntime.Carrier(2,35,0,0)),100);
        assertFalse(SourceTagSwitchRuntime.tick(s,107).ready());
        s=SourceTagSwitchRuntime.respawn(s);assertEquals(1,s.remainingCountByteRaw());assertEquals(0,s.lastTagSecondUintRaw());assertTrue(s.ready());
        s=SourceTagSwitchRuntime.consume(s,107);assertFalse(SourceTagSwitchRuntime.respawn(s).ready());
        assertEquals(0,SourceTagSwitchRuntime.respawn(s).remainingCountByteRaw());
    }
    @Test void roundScopedVoluntarySwapPreservesRetainedHpStockAndDeathSequence() {
        var authority=UUID.randomUUID();var a=UUID.randomUUID();var b=UUID.randomUUID();
        var root=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,1001);
        var other=new SourceBattleLifeRuntime.UnitCarrier(1,65535,5,2001);
        var m=new SourceTagMatchSession(authority,100,2);
        for(var id:List.of(a,b)) { assertTrue(m.prepareBanks(id,List.of(root,other),0,0));assertTrue(m.join(id,id.equals(a)?1:2,root)); }
        assertTrue(m.prepareTagCarrier(a,new SourceTagSwitchRuntime.Carrier(2,5,10,0)));assertTrue(m.start(0));
        assertFalse(m.tag(authority,b,1,0,root,other)); // no default carrier
        assertTrue(m.observeActiveHp(authority,a,111));
        assertFalse(m.tag(UUID.randomUUID(),a,1,0,root,other));
        assertFalse(m.tag(authority,a,0,0,root,root));assertFalse(m.tag(authority,a,4,0,root,other));
        assertTrue(m.tag(authority,a,1,0,root,other));
        assertEquals(121,m.stock(a).banks().get(0).hpRaw());assertEquals(2001,m.stock(a).banks().get(1).hpRaw());
        assertEquals(2,m.stock(a).remainingCountByteRaw()); assertEquals(8,m.teamRemainingStars(1)); assertEquals(0,m.participant(a).deathSequence());
        assertTrue(m.observeActiveHp(authority,a,222));assertFalse(m.tag(authority,a,0,79,other,root));
        assertTrue(m.tag(authority,a,0,80,other,root));assertEquals(121,m.participant(a).life().hpRaw());
        assertEquals(232,m.stock(a).banks().get(1).hpRaw());assertFalse(m.tag(authority,a,1,1000,root,other));
        assertTrue(m.death(authority,a,1));assertFalse(m.tag(authority,a,1,1001,root,other));
        assertEquals(232,m.admitRespawn(authority,a,1).hpRaw());assertEquals(5,m.teamRemainingStars(1));
        m.close();assertFalse(m.tag(authority,a,0,1002,other,root));
    }
}
