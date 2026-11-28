package dev.capsulearena.movement;

import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceMoveGaugeAdmissionTest {
    @SuppressWarnings("removal")
    @Test void nativeRecordIdsAreNeverShiftedIntoSyntheticOrClosestStates(){
        for(int id=1;id<=0x13;id++) {
            var state=MovementState.fromId(id);assertEquals(0x20+(id-1)*0x14,state.sourceMemberOffset());
            assertEquals(state,MovementState.fromLegacyId(id));assertEquals(id,state.toLegacyId());
        }
        assertEquals(MovementState.THRUST_START,MovementState.fromLegacyId(6));
        assertEquals(MovementState.KNOCK_UP,MovementState.fromLegacyId(13));
        assertNull(MovementState.DASH.sourceMemberOffset());assertNull(MovementState.KNOCKDOWN_RECOVERY.sourceMemberOffset());
        assertNull(MovementState.UNKNOWN.sourceMemberOffset());
    }
    private SourceGaugeRuntime.DebitContext context(int status,int bc8,Integer d39,Boolean f6,int move) {
        return new SourceGaugeRuntime.DebitContext(status,d39,bc8,f6,null,null,
                null,null,.1f,null,new SourceGaugeRuntime.Membership(move,null,null));
    }
    @Test void p2SideMembershipProvesCostForBothFeatureSixValuesAndTheirUnknownUnion(){
        for(Boolean f6:new Boolean[]{false,true,null})for(int move:new int[]{0x84,0x98,0xac}) {
            var boost=new BoostSystem();boost.setBoostGauge(100);
            var result=SourceGaugeRuntime.debit(boost,context(1,0,0,f6,move),false,true,false);
            assertEquals(SourceGaugeRuntime.Disposition.APPLIED,result.disposition());
            assertEquals(13.5f,result.amount());assertEquals(86.5f,boost.getBoostGauge());
        }
    }
    @Test void tautologyDoesNotEraseOuterStatusBc8OrUnknownD39Gates(){
        var boost=new BoostSystem();boost.setBoostGauge(100);
        for(var c:new SourceGaugeRuntime.DebitContext[]{context(6,0,0,null,0x84),context(1,1,0,null,0x84)})
            assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(boost,c,false,true,false).disposition());
        assertEquals(SourceGaugeRuntime.Disposition.UNRESOLVED,
                SourceGaugeRuntime.debit(boost,context(1,0,null,null,0x84),false,true,false).disposition());
        assertEquals(100,boost.getBoostGauge());
    }
}
