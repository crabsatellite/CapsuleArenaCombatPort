package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCinematicSelectedSourceTest {
    private static Vec3 vec(JsonArray a){return new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());}
    private static Vec3 world(Vec3 a){return new Vec3(-a.x()/40,a.y()/40,a.z()/40);}
    private static Vec3 axis(Vec3 a){return new Vec3(-a.x(),a.y(),a.z());}
    private static void eq(Vec3 a,Vec3 b){assertArrayEquals(new double[]{a.x(),a.y(),a.z()},new double[]{b.x(),b.y(),b.z()},2e-5);}
    @Test void allUnchangedRayPlansPreserveCustomConsumptionFlagVectorSizeAndDegeneracy()throws Exception{
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-selected-source.json")))).getAsJsonObject();int cases=0;
        for(var c0:r.getAsJsonArray("rays")){
            var c=c0.getAsJsonObject();boolean custom=c.get("custom").getAsBoolean()&&c.get("member").getAsInt()==0;
            var state=new SourceCinematicTargetEffect.State(c.get("enabled").getAsBoolean(),custom?"fxrs\\0248.zfx":"",new Vec3(.2f,.8f,1.6f),true,c.get("axisY").getAsBoolean());
            var p=SourceCinematicTargetEffect.ray(state,c.get("trace").getAsBoolean()?"fxrs\\0044.zfx":"","fxrs\\0027.zfx",.5f,world(vec(c.getAsJsonArray("start"))),world(vec(c.getAsJsonArray("end"))));
            int index=0;
            if(p.traceActive()){var e=c.getAsJsonArray("effects").get(index++).getAsJsonObject();assertEquals(p.tracePath(),e.get("path").getAsString());eq(p.start(),world(vec(e.getAsJsonArray("position"))));eq(p.traceScale(),vec(e.getAsJsonArray("scale")));}
            if(p.impactActive()){var e=c.getAsJsonArray("effects").get(index++).getAsJsonObject();assertEquals(p.impactPath(),e.get("path").getAsString());assertEquals(p.impactNativeInitFlag()?1:0,e.get("flag").getAsInt());eq(p.impactPosition(),world(vec(e.getAsJsonArray("position"))));eq(p.impactScale(),vec(e.getAsJsonArray("scale")));eq(p.forward(),axis(vec(e.getAsJsonArray("forward"))));eq(p.up(),axis(vec(e.getAsJsonArray("up"))));}
            assertEquals(c.getAsJsonArray("effects").size(),index);cases++;
        }
        assertEquals(128,cases);
    }
    @Test void selectedContactDataIsNotFrozenSpecialEvenThoughCinematicActionIsSlotThree()throws Exception{
        for(String form:List.of("10003","11020","11126","16028","13020","13036")){
            var w=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+form+".json"))).getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");var gate=SourceScriptAnimationGate.fromWeapon(w);
            var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();var t=SourceCinematicTimeline.compile(gate,durations,0,false);
            int selected=3;var profile=SourceWeaponNodeScripts.profile(form,3,w.get("sourceWeaponId").getAsInt());
            for(var start:t.actions()){
                for(var call:t.nodeCalls())if(call.sourceUpdate()<=start.sourceUpdate()){
                    var e=profile.events().stream().filter(v->v.callPc()==call.callPc()).findFirst().orElse(null);if(e!=null&&e.operation().equals("ChangeWeapon"))selected=e.targetSlot();
                }
                assertEquals(selected,SourceCinematicWeaponSource.selectedAt(form,w.get("sourceWeaponId").getAsInt(),t,start.sourceUpdate()));
            }
        }
    }
    @Test void completeOriginalSlotCountAdmissionRejectsUnavailableRequestsAndKeepsCurrentData()throws Exception{
        var report=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-selection-admission.json")))).getAsJsonObject();int rows=0;
        for(var item:report.getAsJsonArray("cases")){
            var r=item.getAsJsonObject();int actual=SourceCinematicWeaponSource.selectExplicit(r.get("current").getAsInt(),r.get("requested").getAsInt(),r.get("normalCount").getAsInt(),true);
            assertEquals(r.get("selected").getAsInt(),actual);assertEquals(r.get("dataSlot").getAsInt(),actual);rows++;
        }
        assertEquals(64,rows);assertEquals(5,report.getAsJsonArray("unavailableSelections").size());
        for(var item:report.getAsJsonArray("unavailableSelections")){
            var r=item.getAsJsonObject();String form=r.get("form").getAsString();var p=SourceWeaponNodeScripts.profile(form,3,r.get("sourceWeaponId").getAsInt());
            var w=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+form+".json"))).getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");var gate=SourceScriptAnimationGate.fromWeapon(w);
            var duration=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();var t=SourceCinematicTimeline.compile(gate,duration,0,false);
            var call=t.nodeCalls().stream().filter(c->c.callPc()==r.get("callPc").getAsInt()).findFirst().orElseThrow();
            assertEquals(SourceCinematicWeaponSource.selectedAt(form,p.sourceWeaponId(),t,call.sourceUpdate()-1),SourceCinematicWeaponSource.selectedAt(form,p.sourceWeaponId(),t,call.sourceUpdate()),form+" native rejection retains existing pointer");
        }
    }
}
