package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import dev.capsulearena.client.camera.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCinematicTargetEffectTest {
    @Test void nextParentInvocationClearsB6cEvenWhenItDoesNotWriteAnotherCallback(){
        var first=new dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation(3,14,"first");
        var second=new dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.SpecialCallbackInvocation(9,22,"second");
        var calls=List.of(first,second);var admissions=Set.of(0,3,6,9);
        assertNull(SourceCinematicTargetEffect.callbackAt(calls,admissions,0));
        assertEquals(first,SourceCinematicTargetEffect.callbackAt(calls,admissions,5));
        assertNull(SourceCinematicTargetEffect.callbackAt(calls,admissions,6));
        assertEquals(second,SourceCinematicTargetEffect.callbackAt(calls,admissions,9));
    }
    @Test void rangedMessageSelectsOneTargetFromTheRosterNotAllFinalHpVictims(){
        var roster=List.of(22,33,44);
        assertEquals(22,SourceCinematicTargetEffect.rangedPresentationTarget(roster,0));
        assertEquals(33,SourceCinematicTargetEffect.rangedPresentationTarget(roster,4));
        assertEquals(44,SourceCinematicTargetEffect.rangedPresentationTarget(roster,32765));
        assertThrows(IllegalArgumentException.class,()->SourceCinematicTargetEffect.rangedPresentationTarget(List.of(),1));
        assertThrows(IllegalArgumentException.class,()->SourceCinematicTargetEffect.rangedPresentationTarget(roster,32768));
    }
    @Test void terminalMeleePointDoesNotBorrowBipcoreOrMultiplyTheFxByWordArgument(){
        var owner=new SourceRangedAimRuntime.Vec3(100,200,300);
        var forward=new SourceRangedAimRuntime.Vec3(1,0,0);
        var terminal=SourceCinematicTargetEffect.terminalMeleePoint(owner,forward,2f);
        assertEquals(new SourceRangedAimRuntime.Vec3(100.5,200.5,300),terminal);
        var ordinary=SourceCinematicTargetEffect.meleePoint(owner,forward,2f,
                new SourceRangedAimRuntime.Vec3(110,210,310),new SourceRangedAimRuntime.Vec3(120,210,310));
        assertNotEquals(ordinary,terminal,"native terminal branch never queries Bipcore");
        var effect=SourceCinematicTargetEffect.point(SourceCinematicTargetEffect.State.initial(),"fxrs\\0081.zfx",.5f,terminal);
        assertEquals(new SourceRangedAimRuntime.Vec3(.5,.5,.5),effect.scale(),"698080 third float belongs to word size, not FX");
    }
    @Test void onlyMeleeHasTheTerminalPresentationConsumer(){
        for(var family:List.of(SpecialAttackFamily.SPECIAL_MELEE,SpecialAttackFamily.SPECIAL_RANGED))
            assertTrue(SourceCinematicTargetEffect.presentationMessage(family,1));
        assertTrue(SourceCinematicTargetEffect.presentationMessage(SpecialAttackFamily.SPECIAL_MELEE,5));
        assertFalse(SourceCinematicTargetEffect.presentationMessage(SpecialAttackFamily.SPECIAL_RANGED,5),"6C85D0(1) must not borrow6C79C0's point branch");
        assertFalse(SourceCinematicTargetEffect.presentationMessage(SpecialAttackFamily.SPECIAL_MELEE,2));
    }
    @Test void callbackGateDoesNotConfuseEmptyTrueFalseOrPointWithGenericRay(){
        var empty=SourceCinematicTargetEffect.CallbackResult.EMPTY;
        var yes=SourceCinematicTargetEffect.CallbackResult.TRUE;
        var no=SourceCinematicTargetEffect.CallbackResult.FALSE;
        var unknown=SourceCinematicTargetEffect.CallbackResult.UNRESOLVED;
        assertEquals(SourceCinematicTargetEffect.ContactBranch.RAY,SourceCinematicTargetEffect.contactBranch(1,2,empty));
        assertEquals(SourceCinematicTargetEffect.ContactBranch.NONE,SourceCinematicTargetEffect.contactBranch(5,2,empty));
        for(int message:List.of(1,5)){
            assertEquals(SourceCinematicTargetEffect.ContactBranch.SCRIPT_OWNS,SourceCinematicTargetEffect.contactBranch(message,2,yes));
            assertEquals(SourceCinematicTargetEffect.ContactBranch.RAY,SourceCinematicTargetEffect.contactBranch(message,2,no));
            assertEquals(SourceCinematicTargetEffect.ContactBranch.UNRESOLVED,SourceCinematicTargetEffect.contactBranch(message,2,unknown));
            assertEquals(SourceCinematicTargetEffect.ContactBranch.POINT,SourceCinematicTargetEffect.contactBranch(message,1,unknown));
        }
    }
    private static JsonObject report()throws Exception{return JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-target-effect.json")))).getAsJsonObject();}
    @Test void allOriginalRolePcClocksAndTypedSettersMatchIndependentOfficialLua()throws Exception{
        int cases=0;
        for(var c0:report().getAsJsonArray("cases")){
            var c=c0.getAsJsonObject();String unit=c.get("unit").getAsString(),mode=c.get("mode").getAsString();
            var w=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+unit+".json"))).getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
            var gate=SourceScriptAnimationGate.fromWeapon(w);var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();
            var t=SourceCinematicTimeline.compileRoles(gate,durations,0,mode.equals("local"),mode.equals("target"));
            assertEquals(c.get("terminalUpdate").getAsInt(),t.terminalUpdate());var expected=c.getAsJsonArray("events");var actual=t.targetEffectCalls();assertEquals(expected.size(),actual.size(),unit+"/"+mode);
            var state=SourceCinematicTargetEffect.State.initial();
            for(int i=0;i<actual.size();i++){
                var e=expected.get(i).getAsJsonObject();var a=actual.get(i);assertEquals(e.get("update").getAsLong(),a.sourceUpdate());assertEquals(e.get("pc").getAsInt(),a.pc());assertEquals(e.get("api").getAsString(),a.api());
                var arg=e.getAsJsonArray("arguments").get(0).getAsJsonObject();Object v=a.arguments().getFirst();
                switch(arg.get("type").getAsString()){
                    case "s" -> assertEquals(arg.get("value").getAsString(),v);
                    case "b" -> assertEquals(arg.get("value").getAsBoolean(),v);
                    case "v" -> {var vec=(SourceSpecialCameraScriptVm.VectorValue)v;var ev=arg.getAsJsonArray("value");assertArrayEquals(new float[]{ev.get(0).getAsFloat(),ev.get(1).getAsFloat(),ev.get(2).getAsFloat()},new float[]{vec.x(),vec.y(),vec.z()},1e-6f);}
                    default -> fail("unknown original target argument");
                }
                state=state.apply(a);
            }
            cases++;
        }
        assertEquals(12,cases);
    }
    @Test void completeUnchangedNativeConsumerBranchesMatchIncludingEmptyRestoreAndZeroSize()throws Exception{
        int cases=0;
        for(var c0:report().getAsJsonObject("native").getAsJsonArray("cases")){
            var c=c0.getAsJsonObject();var s=c.getAsJsonArray("scale");var size=new SourceRangedAimRuntime.Vec3(s.get(0).getAsDouble(),s.get(1).getAsDouble(),s.get(2).getAsDouble());
            var state=new SourceCinematicTargetEffect.State(c.get("enabled").getAsBoolean(),c.get("custom").getAsInt()==1?"fxrs\\2282.zfx":"",size,true,c.get("axisY").getAsBoolean());
            var p=SourceCinematicTargetEffect.point(state,c.get("builtin").getAsBoolean()?"fxrs\\0081.zfx":"",.5f,new SourceRangedAimRuntime.Vec3(120,-2400,880));
            assertEquals(!c.get("effect").isJsonNull(),p.active());if(p.active()){var e=c.getAsJsonObject("effect");assertEquals(e.get("path").getAsString(),p.path());assertEquals(1,e.get("flag").getAsInt());var es=e.getAsJsonArray("scale");assertArrayEquals(new double[]{es.get(0).getAsDouble(),es.get(1).getAsDouble(),es.get(2).getAsDouble()},new double[]{p.scale().x(),p.scale().y(),p.scale().z()},1e-7);assertEquals(new SourceRangedAimRuntime.Vec3(0,0,1),p.forward());}
            cases++;
        }
        assertEquals(72,cases);
    }
    @Test void scalarSizeIsRejectedAndEnableIsIndependentFromPathRestore(){
        var s=SourceCinematicTargetEffect.State.initial();
        assertThrows(IllegalStateException.class,()->s.apply(new SourceSpecialCameraScriptSession.TargetEffectInvocation(0,0,"SetTargetDamageEffSize",List.of(2.0))));
        var disabled=s.apply(new SourceSpecialCameraScriptSession.TargetEffectInvocation(0,0,"SetEnableTargetDamageEffect",List.of(false)));
        assertFalse(SourceCinematicTargetEffect.point(disabled,"fxrs\\0081.zfx",.5f,SourceRangedAimRuntime.Vec3.ZERO).active());
    }
    @Test void everyPackagedExactCinematicProgramUsesTypedSourceWritersAcrossRoles()throws Exception{
        int forms=0,calls=0,positiveWithoutSize=0;
        try(var files=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var file:files.filter(p->p.toString().endsWith(".json")).toList()){
                var d=JsonParser.parseString(Files.readString(file)).getAsJsonObject();if(!d.has("combat"))continue;var slots=d.getAsJsonObject("combat").getAsJsonObject("weaponSlots");if(slots==null||!slots.has("3"))continue;
                var w=slots.getAsJsonObject("3");var gate=SourceScriptAnimationGate.fromWeapon(w);if(!gate.declared()||SourceSpecialCameraRegistry.runtimeProgram(-1,gate)==null)continue;
                var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(w.getAsJsonObject("sourceAnimationFrames").get(a.token()).getAsInt(),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();
                var t=SourceCinematicTimeline.compile(gate,durations,0,false);
                for(var role:List.of(new boolean[]{true,false},new boolean[]{false,true},new boolean[]{false,false})){
                    if((w.get("sourceWeaponId").getAsInt()==43711||w.get("sourceWeaponId").getAsInt()==43721)&&role[1])continue;
                    var state=SourceCinematicTargetEffect.State.initial();
                    for(var call:t.targetEffectsForRole(role[0],role[1])){state=state.apply(call);calls++;}
                    for(var start:t.actions()){var at=SourceCinematicTargetEffect.at(t.targetEffectsForRole(role[0],role[1]),start.sourceUpdate());if(at.enabled()&&!at.path().isBlank()&&!at.scaleKnown())positiveWithoutSize++;}
                }
                forms++;
            }
        }
        System.out.println("CINEMATIC_TARGET_SETTERS forms="+forms+" typedCalls="+calls+" positiveWithoutSize="+positiveWithoutSize);
        assertEquals(868,forms);assertTrue(calls>2000);assertEquals(0,positiveWithoutSize,"never invent a missing positive override scale");
    }
}
