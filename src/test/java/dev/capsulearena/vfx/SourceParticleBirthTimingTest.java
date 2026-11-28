package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.test.NativeParticleBirthOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;
class SourceParticleBirthTimingTest {
    @Test void completeCurrentSchedulerIncludesPositiveInfinityWithoutFabricatingBirths() throws Exception {
        var meta=com.google.gson.JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-schedule.json")))).getAsJsonObject();
        var path=Path.of(meta.get("fixturePath").getAsString());
        assertEquals(meta.get("fixtureSha256").getAsString(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        float[] accumulators={0,.25f,Float.POSITIVE_INFINITY},rates={0,-1,7.5f,1000,Float.POSITIVE_INFINITY},deltas={0,1f/60,.05f};
        int rows=0,exceptional=0;
        for(var line:Files.readAllLines(path)){
            if(!line.startsWith("schedule,"))continue;rows++;var r=line.split(",");
            if(!r[6].equals("1"))continue; // Production emitter always has its owning effect.
            float accumulator=accumulators[Integer.parseInt(r[2])],rate=rates[Integer.parseInt(r[3])],delta=deltas[Integer.parseInt(r[4])];
            var actual=SourceParticleBirthTiming.schedule(accumulator,rate,delta,Integer.parseInt(r[5]));
            assertEquals(Integer.parseInt(r[8]),actual.count());
            float expected=Float.intBitsToFloat((int)Long.parseLong(r[7],16));
            assertEquals(expected,actual.remaining());
            if(!Float.isFinite(rate)||!Float.isFinite(accumulator))exceptional++;
            for(int index=0;index<actual.count();index++){
                float age=Float.intBitsToFloat((int)Long.parseLong(r[11+index],16));
                assertEquals(age,actual.birthAge(index),Math.max(1e-7f,Math.ulp(age)*2));
            }
        }
        assertEquals(332,rows);assertTrue(exceptional>0);
    }
    @Test void automaticRateAfterLifetimeDecayRetainsNativeNonfiniteRemainder() {
        var first=SourceParticleBirthTiming.schedule(.25f,Float.POSITIVE_INFINITY,1f/60,3);
        assertEquals(0,first.count());assertEquals(Float.POSITIVE_INFINITY,first.remaining());
        var next=SourceParticleBirthTiming.schedule(first.remaining(),7.5f,1f/60,3);
        assertEquals(0,next.count());assertEquals(Float.POSITIVE_INFINITY,next.remaining());
        assertThrows(IllegalArgumentException.class,()->SourceParticleBirthTiming.schedule(0,Float.POSITIVE_INFINITY,0,3));
    }
    @Test void originalCompleteBirthAndScheduleGridsMatch() throws Exception{
        var result=NativeParticleBirthOracle.verify(Path.of(""));assertEquals(6048,result.births());assertEquals(160,result.schedules());
    }
    @Test void overflowDropsWholeBacklogButKeepsFraction(){
        var result=SourceParticleBirthTiming.schedule(.25f,1000,.05f,3);
        assertEquals(3,result.count());assertEquals(.25f,result.remaining());assertTrue(result.birthAge(0)>result.birthAge(2));
    }
    @Test void expiryIsStrictAndInitialAgeDoesNotBecomeAnIntegrationInterval(){
        assertFalse(SourceParticleBirthTiming.expired(.5f,.5f));assertTrue(SourceParticleBirthTiming.expired(.50001f,.5f));
    }
}
