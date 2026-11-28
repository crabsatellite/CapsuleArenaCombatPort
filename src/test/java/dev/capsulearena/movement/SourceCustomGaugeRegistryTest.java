package dev.capsulearena.movement;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static dev.capsulearena.movement.SourceCustomGaugeRegistry.*;
import static dev.capsulearena.movement.SourceGaugeRuntime.Truth.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceCustomGaugeRegistryTest {
    private static final AdmissionProvider ADMIT = (o,d) -> Admission.ADMITTED;
    private static Option option(int owner,int slot,int id,int raw) {
        return new Option(owner,slot,id,0,raw,List.of(0,0,0,0));
    }
    private static void bits(float expected,Float actual) {
        assertNotNull(actual);
        assertEquals(Float.floatToRawIntBits(expected),Float.floatToRawIntBits(actual));
    }
    @Test void fullRawCarrierKeepsProfilesAndSourceMetadata() {
        assertEquals(544,profileCount());
        assertEquals(46,relevantSkillIds().size());
        assertEquals(4,definition(3663005).applyTypeRaw());
        assertEquals(10,definition(3663005).featureRaw());
        var p=profile(30191);assertEquals(3663050,p.options().getFirst().optionId());
        assertEquals(2,p.options().getFirst().valueTypeRaw());
        assertEquals(50,p.options().getFirst().rawValue());
        assertEquals(30191,p.options().getFirst().ownerGroup());
        assertEquals(List.of(0,0,0,0),p.options().getFirst().auxiliaryValuesRaw());
    }
    @Test void nativePositiveNegativeDiscountsAndIndependentFields() {
        var plus=resolve(List.of(30190,30191,30192));
        bits(.05f,plus.ba0());bits(.05f,plus.ba8());bits(.1f,plus.ba4());
        // -60 * promoted .001f rounds one f32 ULP away from literal -.06f.
        var minus=resolve(List.of(30364));bits(Float.intBitsToFloat(0xbd75c290),minus.ba0());
        bits(Float.intBitsToFloat(0xbd75c290),minus.ba8());
        bits(0f,minus.ba4());
        assertThrows(IllegalArgumentException.class,()->resolve(List.of(30191,30191)));
        assertThrows(IllegalArgumentException.class,()->resolve(List.of(-1)));
    }
    @Test void perOptionClampAndOwnerDedupAreNotSumThenClamp() {
        var d=definition(3663050);var defs=Map.of(d.optionId(),d);
        var first=option(1,1,d.optionId(),400);
        var second=option(2,1,d.optionId(),-200);
        var r=resolveOptions(List.of(1,2),List.of(first,first,second),defs,ADMIT);
        bits(d.applyFloat(d.applyFloat(0,400),-200),r.ba8());
        assertEquals(2,r.admitted().size());
        var reversed=resolveOptions(List.of(2,1),List.of(second,first),defs,ADMIT);
        assertNotEquals(Float.floatToRawIntBits(r.ba8()),Float.floatToRawIntBits(reversed.ba8()));
        var crossOwner=resolveOptions(List.of(1,2),List.of(option(1,1,d.optionId(),50),option(2,1,d.optionId(),50)),defs,ADMIT);
        bits(.1f,crossOwner.ba8());
    }
    @Test void zeroPayloadFeaturesIncludeMetadataZeroAndThree() {
        for(int id:new int[]{30024,30513}) {
            var r=resolve(List.of(id));assertEquals(YES,r.customFeatures().query(15));
            assertTrue(r.admitted().stream().anyMatch(o->o.optionId()==3663054&&o.rawValue()==0));
        }
        for(int id:new int[]{30025,30514}) assertEquals(YES,resolve(List.of(id)).customFeatures().query(16));
        assertEquals(YES,resolve(List.of(30120)).customFeatures().query(15));
        assertEquals(YES,resolve(List.of(30120)).customFeatures().query(16));
        assertEquals(NO,resolve(List.of()).customFeatures().query(15));
    }
    @Test void conditionalUnknownDoesNotPoisonKnownUnrelatedBits() {
        var r=resolve(List.of(30034));assertEquals(UNKNOWN,r.customFeatures().query(10));
        assertEquals(NO,r.customFeatures().query(15));bits(0,r.ba8());
        assertEquals(1,r.unresolved().size());
        var yes=resolve(List.of(30034),ADMIT);assertEquals(YES,yes.customFeatures().query(10));
        var no=resolve(List.of(30034),(o,d)->Admission.REJECTED);assertEquals(NO,no.customFeatures().query(10));
    }
    @Test void allFeaturePresenceIsIndependentOfScalarSwitchAndCustomBank() {
        var r=resolve(List.of(30034,30024,30025));
        assertEquals(UNKNOWN,r.customFeatures().query(10));
        assertEquals(YES,r.customFeatures().query(15));assertEquals(YES,r.customFeatures().query(16));
        var d=new Definition(7,0,64,0,0,0,0,null);
        var q=resolveOptions(List.of(1),List.of(option(1,1,7,0)),Map.of(7,d),ADMIT);
        assertEquals(Long.MIN_VALUE,q.customFeatures().present());assertEquals(YES,q.customFeatures().query(64));
        assertEquals(0,featureBit(0));assertEquals(0,featureBit(65));
    }
    @Test void observedEmptyAndMissingPayloadRemainDifferent() {
        var empty=resolve(List.of());assertTrue(empty.payloadObserved());bits(0,empty.ba0());
        assertEquals(0,empty.durationMilliseconds());assertEquals(NO,empty.customFeatures().query(16));
        assertFalse(Resolved.UNOBSERVED.payloadObserved());assertNull(Resolved.UNOBSERVED.ba0());
        assertNull(Resolved.UNOBSERVED.durationMilliseconds());assertEquals(UNKNOWN,Resolved.UNOBSERVED.customFeatures().query(16));
    }
    @Test void fullSelectedDomainPreservesEveryAdmittedSlotAndFeature() {
        var all=resolve(skillIds().stream().sorted().toList());
        assertEquals(1353,all.admitted().size());assertEquals(1,all.unresolved().size());
        for(int id=3663001;id<=3663089;id++) {
            int feature=definition(id).featureRaw();
            if(feature!=0)assertEquals(feature==10?UNKNOWN:YES,all.customFeatures().query(feature),"feature "+feature);
        }
        assertEquals(NO,all.customFeatures().query(17));
    }
    @Test void uncertainSameKeyKeepsNumericUnknownButProvenFeaturePresent() {
        var d=new Definition(7,4,16,-300,300,0,0,"BA8");
        var r=resolveOptions(List.of(1),List.of(option(1,1,7,100),option(1,2,7,200)),Map.of(7,d),
                (o,x)->o.slot()==1?Admission.UNOBSERVED:Admission.ADMITTED);
        assertNull(r.ba8());assertEquals(YES,r.customFeatures().query(16));
    }
    @Test void durationUsesSignedTruncatingWrappingArithmeticAndZeroClamp() {
        var d=definition(3663056);assertEquals(0,d.applyDuration(0,-120));
        assertEquals(0,d.applyDuration(0,59));assertEquals(1000,d.applyDuration(0,119));
        assertEquals(1000,d.applyDuration(1000,120));assertEquals(0,resolve(List.of(30061)).durationMilliseconds());
        var broad=new Definition(7,0,0,-60000,60000,0,0,"D3C");
        assertEquals(0,broad.applyDuration(0,-59));assertEquals(-1000,broad.applyDuration(0,-60));
        int wrapped=Integer.MAX_VALUE+(Integer.MAX_VALUE/60)*1000;
        int expected=wrapped < -1000000 ? -1000000 : Math.min(wrapped,1000000);
        assertEquals(expected,broad.applyDuration(Integer.MAX_VALUE,Integer.MAX_VALUE));
    }
}
