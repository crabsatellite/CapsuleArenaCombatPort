package dev.capsulearena.movement;

import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceBoostGaugeAdmissionTest {
    private SourceGaugeRuntime.DebitContext context(Boolean f6,Integer d39,int bc8,int type){
        return new SourceGaugeRuntime.DebitContext(1,d39,bc8,f6,null,type,20f/60f,.1f,0f,0f,
                new SourceGaugeRuntime.Membership(0x5c,null,null));
    }
    @Test void allThreeSourceTypesConsumeBa0AtTheP1SiteWithoutInventedJumpState(){
        for(int type=0;type<3;type++){
            var gauge=new BoostSystem();var r=SourceGaugeRuntime.debit(gauge,context(false,0,0,type),true,false,false);
            float expected=(float)((1.0-(double).1f)*(double)(20f/60f)*(1.25+.25*type));
            assertEquals(SourceGaugeRuntime.Disposition.APPLIED,r.disposition());
            assertEquals(Float.floatToRawIntBits(expected),Float.floatToRawIntBits(r.amount()));
            assertEquals(Float.floatToRawIntBits(100-expected),Float.floatToRawIntBits(gauge.getBoostGauge()));
        }
    }
    @Test void feature6SuppressesP1ButUnknownPersistentHistoryIsNotFalse(){
        var gauge=new BoostSystem();
        assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(gauge,context(true,0,0,0),true,false,false).disposition());
        assertEquals(SourceGaugeRuntime.Disposition.UNRESOLVED,SourceGaugeRuntime.debit(gauge,context(null,0,0,0),true,false,false).disposition());
        assertEquals(100,gauge.getBoostGauge());
    }
    @Test void nativeOuterSuppressionDoesNotDemandAnIrrelevantFeatureOrType(){
        var gauge=new BoostSystem();
        assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(gauge,context(null,1,0,0),true,false,false).disposition());
        assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(gauge,context(null,null,1,0),true,false,false).disposition());
        assertEquals(100,gauge.getBoostGauge());
    }
    @Test void unknownUnitStatusIsNotTheNumericUnknownEnumPassingTheNotSixGate(){
        var c=context(false,0,0,0);
        var unknown=new SourceGaugeRuntime.DebitContext(null,c.d39(),c.attackBc8(),c.feature6(),c.feature16(),
                c.masteredWeaponType(),c.c10(),c.ba0(),c.ba4(),c.ba8(),c.membership());
        var gauge=new BoostSystem();
        assertEquals(SourceGaugeRuntime.Disposition.UNRESOLVED,SourceGaugeRuntime.debit(gauge,unknown,true,false,false).disposition());
        assertEquals(100,gauge.getBoostGauge());
    }
}
