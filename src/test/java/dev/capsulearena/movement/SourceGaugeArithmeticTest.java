package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.entity.BoostSystem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 65CC20 finite scalar semantics on the actual shared BoostSystem store.
 * This is not proof of the still-unmigrated live Move/Jump call schedule. */
class SourceGaugeArithmeticTest {
    @Test void aDebitStoresItsNegativeResultBeforeAnyLaterDepletionPredicate(){
        var gauge=new BoostSystem();gauge.setBoostGauge(.125f);
        gauge.consume(.25f);
        assertEquals(Float.floatToRawIntBits(-.125f),Float.floatToRawIntBits(gauge.getBoostGauge()),
                "native 65CC20 does not lower-clamp the debit");
    }
    @Test void aFollowingWriterMustSeeTheActualNegativeStoredValue(){
        var gauge=new BoostSystem();gauge.setBoostGauge(.125f);
        gauge.consume(.25f);gauge.consume(-.0625f);
        assertEquals(Float.floatToRawIntBits(-.0625f),Float.floatToRawIntBits(gauge.getBoostGauge()),
                "an invented intermediate zero changes later source arithmetic");
    }
    @Test void subtractionDoesNotInventAnUpperClampForANegativeDebitAmount(){
        var gauge=new BoostSystem();gauge.setBoostGauge(95);gauge.consume(-10);
        assertEquals(105,gauge.getBoostGauge());
    }
    private static SourceGaugeRuntime.DebitContext debit(Boolean feature6,Boolean feature16,
            SourceGaugeRuntime.Membership membership){
        return new SourceGaugeRuntime.DebitContext(1,0,0,feature6,feature16,0,20f/60f,.2f,.2f,.2f,membership);
    }
    @Test void literalFlagsHavePriorityAndUseMasteredTypeNotAnAttackCategory(){
        var members=new SourceGaugeRuntime.Membership(0x20,0x20,0x20);
        for(int raw=1;raw<8;raw++){
            var gauge=new BoostSystem();float before=gauge.getBoostGauge();
            boolean p1=(raw&1)!=0,p2=(raw&2)!=0,p3=(raw&4)!=0;
            var r=SourceGaugeRuntime.debit(gauge,debit(false,false,members),p1,p2,p3);
            float expected=(float)((1.0-(double).2f)*(p1?(double)(20f/60f)*1.25:p2?15.0:(double)(20f/60f)*1.75));
            assertTrue(r.debitWritten());assertEquals(Float.floatToRawIntBits(expected),Float.floatToRawIntBits(r.amount()));
            assertEquals(Float.floatToRawIntBits(before-expected),Float.floatToRawIntBits(gauge.getBoostGauge()));
        }
    }
    @Test void feature6CannotMakeLiteralP3FreeAndFeature16IsAP3OnlyGate(){
        var unknown=new SourceGaugeRuntime.Membership(null,null,null);
        var gauge=new BoostSystem();
        assertTrue(SourceGaugeRuntime.debit(gauge,debit(true,false,unknown),false,false,true).debitWritten());
        var boost=new SourceGaugeRuntime.Membership(0x5c,0x48,0x20);
        assertFalse(SourceGaugeRuntime.debit(gauge,debit(false,true,boost),false,false,true).mutated());
        assertTrue(SourceGaugeRuntime.debit(gauge,debit(false,true,boost),true,false,true).debitWritten());
    }
    @Test void suppressionAndUnknownAreDifferentAndNeitherFabricatesAState(){
        var gauge=new BoostSystem();var unknown=new SourceGaugeRuntime.Membership(null,null,null);
        var missing=new SourceGaugeRuntime.DebitContext(null,null,null,null,null,null,null,null,null,null,unknown);
        assertEquals(SourceGaugeRuntime.Disposition.UNRESOLVED,SourceGaugeRuntime.debit(gauge,missing,true,false,false).disposition());
        var suppressed=new SourceGaugeRuntime.DebitContext(null,null,1,null,null,null,null,null,null,null,unknown);
        assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(gauge,suppressed,true,false,false).disposition());
        assertEquals(100,gauge.getBoostGauge());
        var unknownType=new SourceGaugeRuntime.DebitContext(1,0,0,false,false,3,null,null,null,null,unknown);
        assertEquals(SourceGaugeRuntime.Disposition.NO_WRITE,SourceGaugeRuntime.debit(gauge,unknownType,true,false,false).disposition());
    }
    @Test void feature5ZeroIsBeforeTheRegenerationGateNotAnAfterthought(){
        var gauge=new BoostSystem();gauge.setBoostGauge(50);
        var noContact=new SourceGaugeRuntime.Membership(0x34,0x20,0x20);
        var blocked=new SourceGaugeRuntime.RegenerationContext(true,0,false,false,false,noContact,.55f);
        var r=SourceGaugeRuntime.regenerate(gauge,blocked);
        assertTrue(r.zeroWritten());assertFalse(r.addWritten());assertEquals(0,gauge.getBoostGauge());
        gauge.setBoostGauge(50);
        var unresolved=new SourceGaugeRuntime.RegenerationContext(true,0,null,null,null,noContact,.55f);
        r=SourceGaugeRuntime.regenerate(gauge,unresolved);
        assertEquals(SourceGaugeRuntime.Disposition.UNRESOLVED,r.disposition());assertTrue(r.zeroWritten());
        assertEquals(0,gauge.getBoostGauge(),"known zero must not be replaced by compatibility regeneration");
    }
    @Test void regenerationUsesLiteralContactCrossProductAndUpperOnlyImmediateClamp(){
        var gauge=new BoostSystem();gauge.setBoostGauge(Math.nextDown(100f));
        var c=new SourceGaugeRuntime.RegenerationContext(false,0,true,false,false,
                new SourceGaugeRuntime.Membership(0x34,0x20,0x20),2*Math.ulp(100f));
        assertTrue(SourceGaugeRuntime.regenerate(gauge,c).addWritten());assertEquals(100,gauge.getBoostGauge());
        gauge.setBoostGauge(0);gauge.consume(.125f);
        var terrain=new SourceGaugeRuntime.RegenerationContext(false,0x400,null,null,null,
                new SourceGaugeRuntime.Membership(null,null,null),.0625f);
        assertTrue(SourceGaugeRuntime.regenerate(gauge,terrain).addWritten());assertEquals(-.0625f,gauge.getBoostGauge());
        var groundWithUnknownTerrain=new SourceGaugeRuntime.RegenerationContext(false,null,true,null,null,
                new SourceGaugeRuntime.Membership(0x34,0x20,0x20),.0625f);
        assertTrue(SourceGaugeRuntime.regenerate(gauge,groundWithUnknownTerrain).addWritten());assertEquals(0,gauge.getBoostGauge());
    }
    @Test void rawP3AmountStillMatchesAllRetainedNativeDebitBitPatterns() throws Exception {
        int rows=0;
        for(String mode:new String[]{"027f","037f"})for(String line:java.nio.file.Files.readAllLines(
                java.nio.file.Path.of(("build/native/"+ContentIdentity.researchPrefix()+"jump-gauge-")+mode+".stdout.csv"))){
            if(!line.startsWith("debit,"))continue;var row=line.split(",");if(!row[3].equals("00671FF4"))continue;
            int fixture=Integer.parseInt(row[1]),mastered=fixture/4;float discount=(fixture/2)%2==1?.2f:0;
            var context=new SourceGaugeRuntime.DebitContext(1,0,0,false,false,mastered,20f/60f,0f,0f,discount,
                    new SourceGaugeRuntime.Membership(0x20,0x48,0x20));
            var result=SourceGaugeRuntime.debit(new BoostSystem(),context,false,false,true);
            assertEquals((int)Long.parseLong(row[4],16),Float.floatToRawIntBits(result.amount()));rows++;
        }
        assertEquals(216,rows);
    }
}
