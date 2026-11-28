package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession;
import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Official Lua 5.0.3 versus Java VM/session traces for ten high-coverage families. */
public final class OfficialLua50CameraFamilyOracle {
    private OfficialLua50CameraFamilyOracle() {}
    public record Result(int families,int weaponCoverage,int cases,int traces,
                         int sourceInvocations,double maximumArgumentError) {}
    private record Expected(int update,int sequence,String api,int argumentCount,
                            float x,float y,float z,float a,float b) {}

    public static Result verify(Path root) throws Exception {
        String text;
        try(var input=new GZIPInputStream(Files.newInputStream(root.resolve(
                (ContentIdentity.researchPrefix()+"map/native-camera/lua50-camera-families.csv.gz"))))) {
            text=new String(input.readAllBytes(),StandardCharsets.UTF_8);
        }
        Map<String,List<Expected>> traces=new LinkedHashMap<>();
        Map<String,String[]> summaries=new LinkedHashMap<>();
        for(String line:text.split("\\R")) {
            String[] row=line.split(",");
            if(row[0].equals("trace")) {
                String key=row[1]+"|"+row[4];
                traces.computeIfAbsent(key,ignored->new ArrayList<>()).add(new Expected(
                        Integer.parseInt(row[5]),Integer.parseInt(row[6]),row[7],Integer.parseInt(row[8]),
                        f(row[9]),f(row[10]),f(row[11]),f(row[12]),f(row[13])));
            } else if(row[0].equals("case")) summaries.put(row[1]+"|"+row[4],row);
        }
        require(traces.size()==202&&summaries.size()==202&&text.contains("complete,cases=202"),
                "official family trace coverage incomplete");
        int compared=0,invocations=0;double maximum=0;
        for(var entry:summaries.entrySet()) {
            String[] summary=entry.getValue();int weaponId=Integer.parseInt(summary[2]);
            boolean target=summary[4].equals("target");
            var session=new SourceSpecialCameraScriptSession(weaponId,"ranged",
                    new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),!target,target);
            for(int update=0;update<180;update++) {session.invokeSourceScript((id,size)->size-1,0);invocations++;}
            List<Expected> expected=traces.get(entry.getKey());var actual=session.cameraInvocations();
            require(expected.size()==actual.size(),entry.getKey()+" trace count expected="+expected.size()+" actual="+actual.size());
            for(int index=0;index<expected.size();index++) {
                Expected e=expected.get(index);var observed=actual.get(index);var a=observed.invocation();
                require(observed.sourceUpdate()==e.update()&&index==e.sequence()&&a.api().equals(e.api())
                        &&a.argumentCount()==e.argumentCount(),entry.getKey()+" trace identity index="+index);
                float[] left={a.x(),a.y(),a.z(),a.a(),a.b()},right={e.x(),e.y(),e.z(),e.a(),e.b()};
                for(int field=0;field<left.length;field++)maximum=Math.max(maximum,Math.abs((double)left[field]-right[field]));
                compared++;
            }
            require(session.combo()==tag(summary[7],"combo=")&&session.customState()==tag(summary[8],"custom="),
                    entry.getKey()+" terminal session state drift");
        }
        var representatives=JsonParser.parseString(Files.readString(root.resolve(
                (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"special-camera-trace-representatives.json")))).getAsJsonObject();
        int families=representatives.get("selectedFamilyCount").getAsInt(),coverage=representatives.get("representativeWeaponCoverage").getAsInt();
        require(families==101&&coverage==593&&compared==4394&&maximum<=1e-5,
                "family differential totals/max error drift maximum="+maximum);
        return new Result(families,coverage,summaries.size(),compared,invocations,maximum);
    }
    private static int tag(String value,String prefix){require(value.startsWith(prefix),"case tag drift");return Integer.parseInt(value.substring(prefix.length()));}
    private static float f(String value){return Float.parseFloat(value);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("official Lua camera families: "+message);}
}
