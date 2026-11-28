package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import dev.capsulearena.client.camera.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Independent official Lua trace; identity defaults cannot hide heading bugs. */
class SourceCinematicSceneControlTest {
    private static SourceSpecialCameraScriptVm.VectorValue vector(JsonArray a){return new SourceSpecialCameraScriptVm.VectorValue(a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat());}
    @Test void originalLiteralForwardUsesNonUnitRowsAndDoesNotMultiplyByScale()throws Exception{
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-scene-control-native.json")))).getAsJsonObject();int cases=0;
        for(var c0:r.getAsJsonArray("cases")){
            var c=c0.getAsJsonObject();var position=vector(c.getAsJsonArray("position"));
            var result=c.get("present").getAsBoolean()?SourceCinematicEffectTransform.forward(position,vector(c.getAsJsonArray("direction")),c.get("scalar").getAsFloat()):position;
            var expected=vector(c.getAsJsonArray("outputPosition"));
            assertArrayEquals(new float[]{expected.x(),expected.y(),expected.z()},new float[]{result.x(),result.y(),result.z()},3e-5f);cases++;
        }
        assertEquals(192,cases);
    }
    @Test void allChangedProgramsKeepOriginalScenePcTimeHandleScaleAndNonIdentityFrame()throws Exception {
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-scene-control.json")))).getAsJsonObject();
        assertFalse(r.get("originalClientExecuted").getAsBoolean());assertFalse(r.get("originalParity").getAsBoolean());
        int cases=0,scaleCalls=0,directionCases=0;
        for(var c0:r.getAsJsonArray("cases")){
            var c=c0.getAsJsonObject();var unit=c.get("unit").getAsString();var mode=c.get("mode").getAsString();
            var w=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+unit+".json"))).getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
            var gate=SourceScriptAnimationGate.fromWeapon(w);
            assertEquals(c.get("prototypeSha256").getAsString(),gate.prototypeSha256());
            var ticks=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();
            var timeline=SourceCinematicTimeline.compile(gate,ticks,0,mode.equals("target"));
            var s=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(-1,gate),new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),mode.equals("local"),mode.equals("target"));
            var frame=c.getAsJsonObject("sceneFrame");var actual=new ArrayList<SourceSpecialCameraScriptSession.SceneInvocation>();
            s.setSceneRuntime(new SourceSpecialCameraScriptSession.SceneRuntime(){
                public SourceSpecialCameraScriptVm.VectorValue position(){return vector(frame.getAsJsonArray("position"));}
                public SourceSpecialCameraScriptVm.VectorValue right(){return vector(frame.getAsJsonArray("right"));}
                public SourceSpecialCameraScriptVm.VectorValue up(){return vector(frame.getAsJsonArray("up"));}
                public SourceSpecialCameraScriptVm.VectorValue direction(){return vector(frame.getAsJsonArray("direction"));}
                public void invoke(SourceSpecialCameraScriptSession.SceneInvocation e){actual.add(e);}
            });
            for(int u=0;u<=timeline.terminalUpdate();u++){
                if(u==0)s.initializeNativeCallback((id,n)->0,0);else s.advanceNativeUpdate((id,n)->0,0,timeline.admittedAt(u));
            }
            assertFalse(s.callbackActive(),unit+"/"+mode);assertEquals(c.get("terminalUpdate").getAsInt(),timeline.terminalUpdate());
            var expected=c.getAsJsonArray("events");assertEquals(expected.size(),actual.size(),unit+"/"+mode);
            for(int i=0;i<actual.size();i++){
                var e=expected.get(i).getAsJsonObject();var a=actual.get(i);String label=unit+"/"+mode+"/"+c.get("frameId")+" pc"+a.pc();
                assertEquals(e.get("update").getAsLong(),a.sourceUpdate(),label);assertEquals(e.get("pc").getAsInt(),a.pc(),label);
                assertEquals(e.get("api").getAsString(),a.api(),label);assertEquals(e.get("handle").getAsInt(),a.effectHandle(),label);
                var args=e.getAsJsonArray("arguments");assertEquals(args.size(),a.arguments().size(),label);
                for(int j=0;j<args.size();j++){
                    var arg=args.get(j).getAsJsonObject();var value=a.arguments().get(j);
                    switch(arg.get("type").getAsString()){
                        case "vector" -> {var v=(SourceSpecialCameraScriptVm.VectorValue)value;var ev=arg.getAsJsonArray("value");assertArrayEquals(new float[]{ev.get(0).getAsFloat(),ev.get(1).getAsFloat(),ev.get(2).getAsFloat()},new float[]{v.x(),v.y(),v.z()},2e-5f,label);}
                        case "number" -> assertEquals(arg.get("value").getAsDouble(),((Number)value).doubleValue(),1e-8,label);
                        case "string" -> assertEquals(arg.get("value").getAsString(),value,label);
                        case "handle" -> assertEquals(arg.get("value").getAsInt(),((SourceSpecialCameraScriptSession.EffectHandle)value).id(),label);
                        default -> fail("unrecorded original argument "+label);
                    }
                }
                if(a.api().equals("SetScale")){assertEquals(0,((Number)a.arguments().getFirst()).doubleValue());scaleCalls++;}
            }
            if(c.getAsJsonArray("queries").asList().stream().anyMatch(v->v.getAsJsonObject().get("api").getAsString().equals("GetDirection")))directionCases++;
            cases++;
        }
        assertEquals(90,cases);assertEquals(6,scaleCalls);assertTrue(directionCases>20);
    }
}
