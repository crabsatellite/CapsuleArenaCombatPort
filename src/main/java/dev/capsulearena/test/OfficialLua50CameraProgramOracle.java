package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession;
import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Official Lua 5.0.3 replay for all 593 attributed program identities. */
public final class OfficialLua50CameraProgramOracle {
    private OfficialLua50CameraProgramOracle() {}
    public record Result(String randomPolicy,int programs,int prototypes,int cases,int successfulCases,
                         int sourceErrorCases,int comparedTraces,int sourceInvocations,
                         double maximumArgumentError) {}
    private record Expected(int update,int sequence,String api,int argumentCount,
                            float x,float y,float z,float a,float b) {}
    private record SourceError(int update,String function) {}

    public static Result verify(Path root) throws Exception {
        return verify(root,"upper");
    }
    public static Result verify(Path root,String randomPolicy) throws Exception {
        require(List.of("upper","lower","inner-low","inner-high").contains(randomPolicy),"unsupported random policy");
        String file=switch(randomPolicy){
            case "lower"->(ContentIdentity.researchPrefix()+"map/native-camera/lua50-camera-programs-lower.csv.gz");
            case "inner-low"->(ContentIdentity.researchPrefix()+"map/native-camera/lua50-camera-programs-inner-low.csv.gz");
            case "inner-high"->(ContentIdentity.researchPrefix()+"map/native-camera/lua50-camera-programs-inner-high.csv.gz");
            default->(ContentIdentity.researchPrefix()+"map/native-camera/lua50-camera-programs.csv.gz");};
        String text;try(var input=new GZIPInputStream(Files.newInputStream(root.resolve(
                file)))){text=new String(input.readAllBytes(),StandardCharsets.UTF_8);}
        Map<String,List<Expected>> traces=new LinkedHashMap<>();Map<String,String[]> summaries=new HashMap<>();Map<String,SourceError> errors=new HashMap<>();
        for(String line:text.split("\\R")){String[] row=line.split(",");if(row[0].equals("trace")){String key=row[1]+"|"+row[4];traces.computeIfAbsent(key,ignored->new ArrayList<>()).add(new Expected(Integer.parseInt(row[5]),Integer.parseInt(row[6]),row[7],Integer.parseInt(row[8]),f(row[9]),f(row[10]),f(row[11]),f(row[12]),f(row[13])));}else if(row[0].equals("case"))summaries.put(row[1]+"|"+row[4],row);else if(row[0].equals("error"))errors.put(row[1]+"|"+row[4],new SourceError(tag(row[5],"update="),row[3]));}
        require(summaries.size()==1184&&errors.size()==2&&text.contains("complete,cases=1186,errors=2"),"program trace coverage incomplete");
        var manifest=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"special-camera-trace-programs.json")))).getAsJsonObject();
        require(manifest.get("programCount").getAsInt()==593&&manifest.get("distinctPrototypeCount").getAsInt()==569,"program manifest drift");
        int cases=0,successful=0,sourceErrors=0,compared=0,invocations=0;double maximum=0;
        for(var element:manifest.getAsJsonArray("programs")){var program=element.getAsJsonObject();String id=program.get("programId").getAsString();int weapon=program.get("weaponId").getAsInt();String function=program.get("function").getAsString();
            for(String mode:List.of("local","target")){cases++;String key=id+"|"+mode;SourceError expectedError=errors.get(key);var session=new SourceSpecialCameraScriptSession(weapon,"ranged",new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),mode.equals("local"),mode.equals("target"));RuntimeException observedError=null;int observedErrorUpdate=0;
                for(int update=1;update<=180;update++){try{session.invokeSourceScript((sourceId,size)->switch(randomPolicy){case "lower"->0;case "inner-low"->size>=3?1:0;case "inner-high"->size>=4?size-2:size-1;default->size-1;},0);invocations++;}catch(RuntimeException exception){observedError=exception;observedErrorUpdate=update;break;}}
                if(expectedError==null){require(observedError==null,key+" unexpected Java VM error "+(observedError==null?"":observedError.getMessage()));successful++;}
                else{require(observedError!=null&&observedErrorUpdate==expectedError.update()&&expectedError.function().equals(function)&&observedError.getMessage().contains("pCamersa"),key+" source-error mismatch");sourceErrors++;}
                List<Expected> expected=new ArrayList<>(traces.getOrDefault(key,List.of()));if(expectedError!=null)expected.removeIf(value->value.update()>=expectedError.update());
                var actual=session.cameraInvocations();require(expected.size()==actual.size(),key+" trace count expected="+expected.size()+" actual="+actual.size());
                for(int index=0;index<expected.size();index++){Expected e=expected.get(index);var observed=actual.get(index);var a=observed.invocation();require(observed.sourceUpdate()==e.update()&&a.api().equals(e.api())&&a.argumentCount()==e.argumentCount(),key+" trace identity index="+index);float[] left={a.x(),a.y(),a.z(),a.a(),a.b()},right={e.x(),e.y(),e.z(),e.a(),e.b()};for(int field=0;field<left.length;field++)maximum=Math.max(maximum,Math.abs((double)left[field]-right[field]));compared++;}
                if(expectedError==null){String[] summary=summaries.get(key);require(summary!=null&&session.combo()==tag(summary[7],"combo=")&&session.customState()==tag(summary[8],"custom="),key+" terminal state drift");}
            }
        }
        require(cases==1186&&successful==1184&&sourceErrors==2&&compared==29208&&maximum<=1e-5,
                "program differential totals drift compared="+compared+" maximum="+maximum);
        return new Result(randomPolicy,593,569,cases,successful,sourceErrors,compared,invocations,maximum);
    }
    private static int tag(String value,String prefix){require(value.startsWith(prefix),"tag drift");return Integer.parseInt(value.substring(prefix.length()));}
    private static float f(String value){return Float.parseFloat(value);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("official Lua camera programs: "+message);}
}
