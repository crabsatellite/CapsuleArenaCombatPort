package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import dev.capsulearena.client.camera.SourceSpecialCameraRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCinematicTimelineTest {
    private static final Path UNITS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
    @Test void previouslyMissingWeaponSelectionsFollowExecutedLuaBranchesAndExactCallOrder()throws Exception {
        for(String unit:List.of("12005","12007","13004","14003","22121")) {
            var w=weapon(unit);var gate=SourceScriptAnimationGate.fromWeapon(w);
            var profile=SourceWeaponNodeScripts.profile(unit,3,w.get("sourceWeaponId").getAsInt());
            assertNotNull(profile,unit);
            for(boolean target:List.of(false,true)) {
                var t=SourceCinematicTimeline.compile(gate,durations(w,gate),0,target);
                var calls=t.nodeCalls().stream().filter(c->profile.events().stream().anyMatch(e->e.callPc()==c.callPc())).toList();
                assertEquals(profile.events().size(),calls.size(),"every original selection executes once "+unit);
                assertEquals(profile.events().stream().map(SourceWeaponNodeScripts.Event::callPc).toList(),calls.stream().map(SourceCinematicTimeline.NodeCall::callPc).toList());
                assertEquals(t.terminalUpdate(),calls.getLast().sourceUpdate(),"final original selection belongs to native timer deadline");
                assertTrue(calls.stream().allMatch(c->t.admittedAt(c.sourceUpdate())));
                System.out.println("CINEMATIC_SELECTION unit="+unit+" target="+target+" calls="+calls);
            }
        }
    }
    /** 22121's script calls ChangeWeapon(UNIT_WEAPON_CHANGE_THIRD) (CALL at PC 20) inside
     * {@code if IsLocalPlayer() or IsTargetLocalPlayerRanged()}: only the caster's and the target's
     * own clients run it; the replicated (observer) timeline does not hold it. */
    @Test void unit22121ThirdWeaponAtUpdateZeroRunsOnlyOnTheCasterAndTargetClients()throws Exception{
        var w=weapon("22121");var gate=SourceScriptAnimationGate.fromWeapon(w);var d=durations(w,gate);
        var observer=SourceCinematicTimeline.compileRoles(gate,d,0,false,false);
        for(boolean target:List.of(false,true)){
            var role=SourceCinematicTimeline.compileRoles(gate,d,0,!target,target);
            var extra=new java.util.ArrayList<>(role.nodeCalls());
            observer.nodeCalls().forEach(extra::remove);
            assertEquals(List.of(new SourceCinematicTimeline.NodeCall(20,0)),extra,"target="+target);
        }
        var profile=SourceWeaponNodeScripts.profile("22121",3,w.get("sourceWeaponId").getAsInt());
        var event=profile.events().stream().filter(e->e.callPc()==20).findFirst().orElseThrow();
        assertEquals("ChangeWeapon",event.operation());
        assertEquals(2,event.targetSlot());
    }
    private static JsonObject weapon(String unit)throws Exception{
        return JsonParser.parseString(Files.readString(UNITS.resolve(unit+".json"))).getAsJsonObject()
                .getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
    }
    @Test void unit10021SceneParentingKeepsOriginalLocalOnlyBranchAndSharedAdmissionClock()throws Exception {
        var w=weapon("10021");var gate=SourceScriptAnimationGate.fromWeapon(w);
        var timeline=SourceCinematicTimeline.compile(gate,durations(w,gate),0,false);
        var local=timeline.targetNodesForRole(true,false);var target=timeline.targetNodesForRole(false,true);var remote=timeline.targetNodesForRole(false,false);
        assertEquals("AttachSpecialNode",local.getFirst().api());assertEquals(27,local.getFirst().callPc());assertEquals(0,local.getFirst().sourceUpdate());
        assertTrue(target.stream().noneMatch(c->c.api().equals("AttachSpecialNode")));
        assertTrue(remote.stream().noneMatch(c->c.api().equals("AttachSpecialNode")));
        assertEquals("DatachSpecialNode",local.getLast().api());
    }
    private static List<Integer> durations(JsonObject w,SourceScriptAnimationGate gate){
        var frames=w.getAsJsonObject("sourceAnimationFrames");
        var rates=w.getAsJsonObject("sourceAnimationPlaybackRate");
        return gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                frames.get(a.token()).getAsInt(),rates.get(a.token()).getAsFloat())).toList();
    }
    @Test void rangedPreludeAndTailAreLiteralClockIntervalsNotExtraAniFrames()throws Exception{
        var w=weapon("10002");
        var gate=SourceScriptAnimationGate.fromWeapon(w);
        var timeline=SourceCinematicTimeline.resolve(gate,durations(w,gate),0);
        assertEquals(30,timeline.firstActionUpdate());
        assertEquals(List.of(30,180,291),timeline.actions().stream().map(SourceCinematicTimeline.ActionStart::sourceUpdate).toList());
        assertEquals(483,timeline.finalAnimationEndUpdate());
        assertEquals(498,timeline.terminalUpdate());
        assertTrue(timeline.admittedAt(0));
        assertFalse(timeline.admittedAt(31));
        assertTrue(timeline.admittedAt(180));
        assertTrue(timeline.admittedAt(498));
        var pending=SourceCinematicTimeline.resolve(gate,durations(w,gate),20);
        assertEquals(60,pending.firstActionUpdate(),"preparation handle admission must also complete");
        assertEquals(528,pending.terminalUpdate());
    }
    @Test void sameUpdateOverwritesAndRepeatedActionNamesRetainTheirOccurrences()throws Exception{
        var w=weapon("11020");var g=SourceScriptAnimationGate.fromWeapon(w);
        var t=SourceCinematicTimeline.resolve(g,durations(w,g),0);
        assertEquals(6,t.actions().size());
        assertEquals(t.actions().get(1).sourceUpdate(),t.actions().get(2).sourceUpdate());
        assertEquals(t.actions().get(4).sourceUpdate(),t.actions().get(5).sourceUpdate());
        assertEquals(147*3,t.terminalUpdate()-t.firstActionUpdate());
        w=weapon("10020");g=SourceScriptAnimationGate.fromWeapon(w);
        t=SourceCinematicTimeline.resolve(g,durations(w,g),0);
        assertEquals(g.actions().get(3).name(),g.actions().get(4).name());
        assertEquals(17*3,t.actions().get(4).sourceUpdate()-t.actions().get(3).sourceUpdate());
    }
    @Test void allExactProgramsKeepOneIdenticalActionAndAdmissionClockAcrossViewpoints()throws Exception{
        int forms=0;
        var missingPreparation=new java.util.ArrayList<String>();
        try(var files=Files.list(UNITS)){
            for(var path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()){
                var root=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if(!root.has("combat"))continue;
                var slots=root.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
                if(slots==null||!slots.has("3"))continue;
                var w=slots.getAsJsonObject("3");var g=SourceScriptAnimationGate.fromWeapon(w);
                if(!g.declared()||SourceSpecialCameraRegistry.runtimeProgram(-1,g)==null)continue;
                var animations=new java.util.HashMap<String,String>();
                var frames=new java.util.HashMap<String,Integer>();
                w.getAsJsonObject("animations").entrySet().forEach(e->animations.put(e.getKey(),e.getValue().getAsString()));
                w.getAsJsonObject("sourceAnimationFrames").entrySet().forEach(e->frames.put(e.getKey(),e.getValue().getAsInt()));
                if(!SourceCinematicTimeline.hasPreparation(g,animations,frames))
                    missingPreparation.add(path.getFileName().toString());
                int id=w.get("sourceWeaponId").getAsInt();
                var ticks=durations(w,g);
                var local=SourceCinematicTimeline.compile(g,ticks,0,false);
                if(id!=43711&&id!=43721){
                    var target=SourceCinematicTimeline.compile(g,ticks,0,true);
                    assertEquals(local.actions(),target.actions(),path.toString());
                    assertEquals(local.invocationUpdates(),target.invocationUpdates(),path.toString());
                    assertEquals(local.terminalUpdate(),target.terminalUpdate(),path.toString());
                    assertEquals(local.nodeCalls(),target.nodeCalls(),path.toString());
                    // Scene attachments are explicitly viewpoint-dependent
                    // in original programs (unit 10021's program attaches only local).
                }
                assertTrue(local.actions().size()<=g.actions().size(),path.toString());
                assertEquals(15,local.terminalUpdate()-local.finalAnimationEndUpdate(),path.toString());
                forms++;
            }
        }
        assertEquals(868,forms);
        assertEquals(List.of("20016.json"),missingPreparation,
                "exact Lua identity is not proof of a native preparation handle; keep these compatibility-only");
    }
    @Test void duplicateComboBranchDoesNotPlayUnreachableUnit17019Action()throws Exception{
        var w=weapon("17019");var g=SourceScriptAnimationGate.fromWeapon(w);
        var timeline=SourceCinematicTimeline.resolve(g,durations(w,g),0);
        // 0364.scp tests combo==1 at both PCs218 and279; the latter arm is unreachable.
        assertEquals(List.of(209,273,395,456),
                timeline.actions().stream().map(SourceCinematicTimeline.ActionStart::callPc).toList());
        assertEquals(List.of(0,1,3,4),
                timeline.actions().stream().map(SourceCinematicTimeline.ActionStart::index).toList());
    }
    @Test void officialLuaVmIndependentlyMatchesAdmissionActionsAndTerminalCallback()throws Exception{
        var oracle=JsonParser.parseString(Files.readString(
                Path.of((ContentIdentity.researchPrefix()+"map/native-camera/lua50-cinematic-clock.json")))).getAsJsonObject();
        assertEquals("official-lua-vm-with-recovered-caller-not-original-client",
                oracle.get("scope").getAsString());
        assertTrue(oracle.getAsJsonArray("cases").size()>=10);
        for(var value:oracle.getAsJsonArray("cases")){
            var c=value.getAsJsonObject();
            var w=weapon(c.get("unit").getAsString());
            var gate=SourceScriptAnimationGate.fromWeapon(w);
            boolean target=c.get("mode").getAsString().equals("target");
            var timeline=SourceCinematicTimeline.compile(gate,durations(w,gate),
                    c.get("initialRemainingTicks").getAsInt(),target);
            assertEquals(c.get("prototypeSha256").getAsString(),gate.prototypeSha256());
            assertEquals(c.get("terminalUpdate").getAsInt(),timeline.terminalUpdate());
            assertEquals(c.getAsJsonArray("actions").size(),timeline.actions().size());
            for(int i=0;i<timeline.actions().size();i++){
                var expected=c.getAsJsonArray("actions").get(i).getAsJsonObject();
                var actual=timeline.actions().get(i);
                assertEquals(expected.get("sourceUpdate").getAsInt(),actual.sourceUpdate(),c.get("key").toString());
                assertEquals(expected.get("name").getAsString(),gate.actions().get(actual.index()).name());
                assertEquals(expected.get("ticks20").getAsInt(),timeline.actionTicks20().get(actual.index()));
            }
            var session=new dev.capsulearena.client.camera.SourceSpecialCameraScriptSession(
                    SourceSpecialCameraRegistry.runtimeProgram(-1,gate),
                    new dev.capsulearena.client.camera.SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),
                    !target,target);
            for(var expectedValue:c.getAsJsonArray("updates")){
                var expected=expectedValue.getAsJsonObject();
                int update=expected.get("sourceUpdate").getAsInt();
                assertEquals(expected.get("comboBefore").getAsInt(),session.combo());
                var result=update==0?session.initializeNativeCallback((id,size)->0,0)
                        :session.advanceNativeUpdate((id,size)->0,0,timeline.admittedAt(update));
                assertEquals(expected.get("executed").getAsBoolean(),result!=null);
                assertEquals(expected.get("comboAfter").getAsInt(),session.combo());
                assertEquals(expected.get("callbackActiveAfter").getAsBoolean(),session.callbackActive());
                assertEquals(expected.get("sourceTimeMillis").getAsLong(),session.sourceTimeMillis());
                var apis=new java.util.ArrayList<String>();
                expected.getAsJsonArray("cameraApis").forEach(a->apis.add(a.getAsString()));
                assertEquals(apis,result==null?List.of():result.cameraInvocations().stream()
                        .map(dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.CameraInvocation::api).toList());
            }
            assertFalse(session.callbackActive());
        }
    }
    @Test void replicaClockCodecRejectsMissingOrUnboundedInputs(){
        var s=new SourceCinematicTimeline.ClockSnapshot(7,498,20);
        assertEquals(s,SourceCinematicTimeline.ClockSnapshot.decode(s.encode()));
        assertNull(SourceCinematicTimeline.ClockSnapshot.decode(""));
        assertThrows(IllegalArgumentException.class,()->SourceCinematicTimeline.ClockSnapshot.decode("0:1:0"));
        assertThrows(IllegalArgumentException.class,()->SourceCinematicTimeline.ClockSnapshot.decode("1:-1:0"));
        assertThrows(IllegalArgumentException.class,()->SourceCinematicTimeline.ClockSnapshot.decode("1:40000:0"));
    }
}
