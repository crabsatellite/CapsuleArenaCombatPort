package dev.capsulearena.client.camera;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import dev.capsulearena.combat.SourceCinematicTimeline;
import dev.capsulearena.combat.SourceScriptAnimationGate;
import dev.capsulearena.combat.ArenaTimebase;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCurrentCameraProgramsTest {
    private static final Path UNITS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
    private static String sha(Path path)throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }
    private static JsonObject load(Path path)throws Exception {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }
    @Test void exactCurrentIndexDoesNotOverwriteHistoricalWeaponNumbers()throws Exception {
        var library=SourceSpecialCameraRegistry.currentLibrary();
        assertEquals(593,SourceSpecialCameraRegistry.root().weaponCount());
        assertEquals(219,library.programs().size());
        assertEquals(239,library.formBindings().size());
        for(var binding:library.formBindings()){
            var w=load(UNITS.resolve(binding.unit()+".json")).getAsJsonObject("combat")
                    .getAsJsonObject("weaponSlots").getAsJsonObject("3");
            var gate=SourceScriptAnimationGate.fromWeapon(w);
            assertEquals(binding.programIdentity(),gate.function()+"|"+gate.prototypeSha256());
            assertSame(library.programs().get(binding.programIdentity()),
                    SourceSpecialCameraRegistry.runtimeProgram(binding.sourceWeaponId(),gate));
            assertSame(library.programs().get(binding.programIdentity()),
                    SourceSpecialCameraRegistry.runtimeProgram(-1,gate),
                    "exact current identity must not depend on a reused historical number");
        }
    }
    @Test void everyImportedFormMatchesIndependentLuaForBothViewpointsEveryUpdateAndCameraArgument()throws Exception {
        var report=load(Path.of((ContentIdentity.researchPrefix()+"map/native-camera/lua50-current-cinematic-clock.json")));
        // Preserve the independent 237-form oracle instead of rerunning it for
        // two added programs. Bind each unchanged literal unit/prototype/SCP
        // and compare every actual invocation; the new text has its own oracle.
        assertEquals(64,report.get("librarySha256").getAsString().length());
        var baselineCases=new HashSet<String>();
        for(var value:report.getAsJsonArray("cases")){
            var c=value.getAsJsonObject();String key=c.get("key").getAsString();
            Path unit=UNITS.resolve(c.get("unit").getAsString()+".json");
            dev.capsulearena.infra.TransformMetadataOracleBinding.assertMatches(unit,c.get("unitSha256").getAsString(),key);
            var w=load(unit).getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");
            var gate=SourceScriptAnimationGate.fromWeapon(w);
            assertEquals(c.get("prototypeSha256").getAsString(),gate.prototypeSha256(),key);
            assertEquals(c.get("scpSha256").getAsString(),sha(Path.of("../extracted_data/scp")
                    .resolve(w.getAsJsonObject("sourceScriptExecutionTimeline").get("scriptFile").getAsString())),key);
            var frames=w.getAsJsonObject("sourceAnimationFrames");
            var rates=w.getAsJsonObject("sourceAnimationPlaybackRate");
            var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                    frames.get(a.token()).getAsInt(),rates.get(a.token()).getAsFloat())).toList();
            boolean target=c.get("mode").getAsString().equals("target");
            int initial=c.get("initialRemainingTicks").getAsInt();
            if(initial==0)baselineCases.add(key);
            var timeline=SourceCinematicTimeline.compile(gate,durations,initial,target);
            assertEquals(c.get("terminalUpdate").getAsInt(),timeline.terminalUpdate(),key);
            assertEquals(c.getAsJsonArray("actions").size(),timeline.actions().size(),key);
            for(int i=0;i<timeline.actions().size();i++){
                var expected=c.getAsJsonArray("actions").get(i).getAsJsonObject();
                var actual=timeline.actions().get(i);
                assertEquals(expected.get("sourceUpdate").getAsInt(),actual.sourceUpdate(),key);
                assertEquals(expected.get("name").getAsString(),gate.actions().get(actual.index()).name(),key);
                assertEquals(expected.get("ticks20").getAsInt(),durations.get(actual.index()),key);
            }
            var session=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(-1,gate),
                    new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),!target,target);
            var csv=Path.of(c.get("csvPath").getAsString());
            assertEquals(c.get("csvSha256").getAsString(),sha(csv),key);
            var cameraRows=new ArrayList<String[]>();
            int clocks=0,cameraCalls=0,executed=0;
            for(String line:Files.readAllLines(csv)){
                String[] fields=line.split(",");
                if(fields[0].equals("trace")){cameraRows.add(fields);continue;}
                if(!fields[0].equals("clock"))continue;
                int update=Integer.parseInt(fields[3]);
                assertEquals(clocks++,update,key);
                assertEquals(Integer.parseInt(fields[5]),session.combo(),key);
                var result=update==0?session.initializeNativeCallback((id,size)->0,0)
                        :session.advanceNativeUpdate((id,size)->0,0,timeline.admittedAt(update));
                assertEquals(fields[7].equals("1"),result!=null,key);
                assertEquals(Integer.parseInt(fields[6]),session.combo(),key);
                assertEquals(fields[8].equals("1"),session.callbackActive(),key);
                assertEquals(Long.parseLong(fields[4]),session.sourceTimeMillis(),key);
                var actual=result==null?List.<SourceSpecialCameraScriptVm.CameraInvocation>of():result.cameraInvocations();
                assertEquals(cameraRows.size(),actual.size(),key);
                if(result!=null)executed++;
                for(int i=0;i<actual.size();i++){
                    var row=cameraRows.get(i);var call=actual.get(i);
                    assertEquals(update,Integer.parseInt(row[5]),key);
                    assertEquals(row[7],call.api(),key);
                    assertEquals(Integer.parseInt(row[8]),call.argumentCount(),key);
                    float[] scalars={call.x(),call.y(),call.z(),call.a(),call.b()};
                    for(int j=0;j<5;j++){
                        double expected=Double.parseDouble(row[9+j]);
                        assertEquals(expected,scalars[j],Math.max(1e-5,Math.abs(expected)*1e-6),key);
                    }
                    cameraCalls++;
                }
                cameraRows.clear();
            }
            assertEquals(c.get("updateCount").getAsInt(),clocks,key);
            assertEquals(c.get("cameraCallCount").getAsInt(),cameraCalls,key);
            assertEquals(c.get("executedUpdateCount").getAsInt(),executed,key);
            assertTrue(cameraRows.isEmpty(),key);
            assertFalse(session.callbackActive(),key);
        }
        assertEquals(474,baselineCases.size(),"237 exact current forms, attacker and target");
    }
}
