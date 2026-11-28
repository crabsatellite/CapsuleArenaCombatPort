package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.capsulearena.client.camera.SourceSpecialCameraRegistry;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession;
import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceScriptAnimationGateTest {
    private static final Path UNITS = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
    private static JsonObject weapon(String id) throws Exception {
        return JsonParser.parseString(Files.readString(UNITS.resolve(id + ".json")))
                .getAsJsonObject().getAsJsonObject("combat").getAsJsonObject("weaponSlots")
                .getAsJsonObject("3");
    }
    private static SourceSpecialCameraScriptSession session(int weapon, boolean target) {
        return new SourceSpecialCameraScriptSession(weapon, "ranged",
                new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1), !target, target);
    }

    @Test void repeatedNamesAreDifferentOccurrencesAndOnlyFinalTailCompletesLast() throws Exception {
        var gate = SourceScriptAnimationGate.fromWeapon(weapon("10020"));
        assertEquals(gate.actions().get(3).name(), gate.actions().get(4).name());
        assertTrue(gate.completed(401, "atk0_stay04", "sp_melee_script5", 0));
        assertFalse(gate.completed(464, "atk0_stay04", "sp_melee_script5", 0));
        assertFalse(gate.completed(590, "atk0_stay06", "sp_melee_script7", 0));
        assertTrue(gate.completed(590, "atk0_stay06", "sp_melee_script7", 5));
        assertFalse(gate.completed(196, "atk0_stay01", "idle", 0));
        assertThrows(IllegalStateException.class, () -> gate.completed(196,"wrong","sp_melee_script2",0));
        assertThrows(IllegalStateException.class, () -> gate.completed(9999,"atk0_stay01","sp_melee_script2",0));
    }

    @Test void realActionAdmissionBlocksLuaButNotWallTimeOrCameraInterpolation() throws Exception {
        var gate = SourceScriptAnimationGate.fromWeapon(weapon("10002"));
        var s = session(43005,false);
        for (int i=0; i<120 && s.lastActionPc()<0; i++)
            s.advanceSourceUpdate((id,size)->0,0,(pc,name)->false);
        assertEquals(136,s.lastActionPc());
        long time=s.sourceTimeMillis();
        int combo=s.combo(), calls=s.executedCameraPcs().size();
        for (int i=0; i<90; i++) {
            assertNull(s.advanceSourceUpdate((id,size)->0,0,
                    (pc,name)->gate.completed(pc,name,"sp_ranged_script1",0)));
            s.advanceCameraSourceUpdate();
        }
        assertEquals(time+1500,s.sourceTimeMillis());
        assertEquals(combo,s.combo());
        assertEquals(calls,s.executedCameraPcs().size());
        assertEquals(90,s.blockedAnimationUpdates());
        assertNotNull(s.advanceSourceUpdate((id,size)->0,0,
                (pc,name)->gate.completed(pc,name,"sp_ranged_script2",0)));
        assertEquals(149,s.lastActionPc());
        assertEquals(combo+1,s.combo());
        s.advanceSourceUpdate((id,size)->0,0,
                (pc,name)->gate.completed(pc,name,"sp_ranged_script3",0));
        assertEquals(212,s.lastActionPc());
        for(int i=0;i<30;i++)s.advanceSourceUpdate((id,size)->0,0,
                (pc,name)->gate.completed(pc,name,"sp_ranged_script3",5));
        assertFalse(s.callbackActive(),"native false result stops future callback admission");
        int terminalCalls=s.executedCameraPcs().size();
        assertNull(s.advanceSourceUpdate((id,size)->0,0,(pc,name)->true));
        assertEquals(terminalCalls,s.executedCameraPcs().size());
    }

    @Test void everyDeclaredCarrierJoinsExactCameraProgramAndGatedCallsKeepTheirPc() throws Exception {
        int declared=0, cameraForms=0, cases=0;
        try(var files=Files.list(UNITS)) {
            for(Path path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()) {
                var root=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if(!root.has("combat"))continue;
                var slots=root.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
                if(slots==null||!slots.has("3"))continue;
                var w=slots.getAsJsonObject("3");
                var gate=SourceScriptAnimationGate.fromWeapon(w);
                if(!gate.declared())continue;
                declared++;
                int weapon=w.get("sourceWeaponId").getAsInt();
                var profile=SourceSpecialCameraRegistry.runtimeProgram(weapon,gate);
                assertNotNull(profile,"every currently declared carrier needs its exact program: "+path);
                cameraForms++;
                assertEquals(profile.function(),gate.function(),path.toString());
                assertEquals(profile.prototypeSha256(),gate.prototypeSha256(),path.toString());
                for(boolean target:new boolean[]{false,true}) {
                    if(target&&(weapon==43711||weapon==43721))continue; // Literal pCamersa source error.
                    var s=new SourceSpecialCameraScriptSession(profile,
                            new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),!target,target);
                    // Synthetic completed-handle schedule, not a claim about original real-time cadence.
                    for(int tick=0;tick<1200&&s.callbackActive();tick++) {
                        final int update=tick;
                        s.advanceSourceUpdate((id,size)->0,0,(pc,name)->{
                            var action=gate.actions().stream().filter(a->a.callPc()==pc).findFirst().orElseThrow();
                            assertEquals(action.name(),name,path.toString());
                            return update%7==0;
                        });
                        s.advanceCameraSourceUpdate();
                    }
                    assertFalse(s.callbackActive(),"gated callback never terminated: "+path+" target="+target);
                    assertTrue(s.blockedAnimationUpdates()>0,path.toString());
                    cases++;
                }
            }
        }
        assertEquals(868,declared);
        assertEquals(declared,cameraForms,"the current supplement must cover all 868 declared forms");
        System.out.println("Animation admission declared="+declared+" cameraForms="+cameraForms+" cases="+cases);
    }

    @Test void mapCallerIsNotBorrowedFromMeleeOrRangedAndCorruptJoinFailsClosed() throws Exception {
        assertFalse(SourceScriptAnimationGate.fromWeapon(weapon("10005")).declared());
        assertFalse(SourceScriptAnimationGate.fromWeapon(weapon("16005")).declared());
        var w=weapon("10002");
        w.getAsJsonArray("sourceScriptAnimationSequence").get(0).getAsJsonObject().addProperty("callPc",999);
        assertThrows(IllegalStateException.class,()->SourceScriptAnimationGate.fromWeapon(w));
    }
}
