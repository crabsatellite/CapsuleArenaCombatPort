package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCinematicTraceOverrideTest {
    @Test void sourceSizePersistsButDoesNotOverrideAnEmptyTraceString(){
        var size=new SourceRangedAimRuntime.Vec3(2,3,4);
        var state=new SourceCinematicTraceOverride("custom",size);
        assertEquals(size,state.effectiveScale(430));
        assertEquals(size,state.afterRay().scale());
        assertEquals(new SourceRangedAimRuntime.Vec3(1,1,2),state.afterRay().effectiveScale(430));
        assertEquals(new SourceRangedAimRuntime.Vec3(1,1,2),new SourceCinematicTraceOverride("custom").effectiveScale(430));
        var call=new dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation(1,3,"SetTraceEffSize",List.of(new dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue(.5f,.5f,.5f)));
        assertThrows(IllegalStateException.class,()->state.apply(call),"a known D10 consumer does not prove the Lua writer binding");
    }
    @Test void completeOriginalBaseGateSingleMuzzleConsumptionAndExplicitRestoreMatch()throws Exception {
        var report=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-trace-override.json")))).getAsJsonObject();int cases=0;
        for(var item:report.getAsJsonArray("cases")){
            var c=item.getAsJsonObject();var state=new SourceCinematicTraceOverride(c.get("mode").getAsInt()==1&&c.get("member").getAsInt()==0?"fxrs\\2431.zfx":"");
            String expected=c.get("base").getAsBoolean()?c.getAsJsonArray("effects").get(0).getAsJsonObject().get("path").getAsString():"";
            assertEquals(expected,state.effectivePath(c.get("base").getAsBoolean()?"fxrs\\0044.zfx":""));assertEquals("",state.afterRay().path());cases++;
        }
        assertEquals(96,cases);
    }
    @Test void originalAgeFxTypedTraceRequestsAndCurrentDataClocksMatchOfficialLua()throws Exception {
        var report=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-trace-program.json")))).getAsJsonObject();
        var w=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/24426.json")))).getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");var gate=SourceScriptAnimationGate.fromWeapon(w);
        var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();int cases=0;
        for(var item:report.getAsJsonArray("cases")){
            var c=item.getAsJsonObject();String mode=c.get("mode").getAsString();var timeline=SourceCinematicTimeline.compileRoles(gate,durations,0,mode.equals("local"),mode.equals("target"));var actual=timeline.targetEffectCalls();var expected=c.getAsJsonArray("events");assertEquals(expected.size(),actual.size());int trace=0;
            for(int i=0;i<actual.size();i++){var a=actual.get(i);var e=expected.get(i).getAsJsonObject();assertEquals(e.get("api").getAsString(),a.api());assertEquals(e.get("pc").getAsInt(),a.pc());assertEquals(e.get("update").getAsInt(),a.sourceUpdate());if(a.api().equals("SetTraceEffect")){assertEquals("fxrs\\2240.zfx",SourceCinematicTraceOverride.initial().apply(a).path());trace++;}}
            assertEquals(2,trace);cases++;
        }
        assertEquals(3,cases);
    }
}
