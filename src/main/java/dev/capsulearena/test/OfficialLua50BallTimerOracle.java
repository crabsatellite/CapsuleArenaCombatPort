package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession;
import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Official Lua versus Java timer/custom/combo boundary trace for both 250/500 ms. */
public final class OfficialLua50BallTimerOracle {
    private OfficialLua50BallTimerOracle() {}
    public record Result(int stateEvents,int deadlineEqualityEvents,
                         int deadlineChangeEvents,int comparedFields) {}
    private record State(int update,long now,int combo,int custom,long deadline) {}
    public static Result verify(Path root) throws Exception {
        String text;try(var input=new GZIPInputStream(Files.newInputStream(root.resolve(
                (ContentIdentity.researchPrefix()+"map/native-camera/lua50-ball-timer.csv.gz"))))){text=new String(input.readAllBytes(),StandardCharsets.UTF_8);}
        Map<String,List<State>> expected=new HashMap<>();Map<String,String[]> cases=new HashMap<>();
        for(String line:text.split("\\R")){String[] row=line.split(",");if(row[0].equals("state"))expected.computeIfAbsent(row[1],ignored->new ArrayList<>()).add(new State(i(row[2]),Long.parseLong(row[3]),i(row[4]),i(row[5]),Long.parseLong(row[6])));else if(row[0].equals("case"))cases.put(row[1],row);}
        require(expected.size()==2&&expected.values().stream().mapToInt(List::size).sum()==48,"official timer state coverage incomplete");
        int equality=0,changes=0,fields=0;
        for(String mode:List.of("local","target")){
            var session=new SourceSpecialCameraScriptSession(43028,"ranged",
                    new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),mode.equals("local"),mode.equals("target"));
            List<State> actual=new ArrayList<>();long previousDeadline=0;
            for(int update=1;update<=180;update++){
                int beforeCombo=session.combo(),beforeCustom=session.customState();long beforeDeadline=session.timerDeadlineMillis(),previousNow=(long)(update-1)*1000L/60L;
                session.invokeSourceScript((id,size)->size-1,0);long now=session.sourceTimeMillis(),deadline=session.timerDeadlineMillis();
                if(session.combo()!=beforeCombo||session.customState()!=beforeCustom||deadline!=beforeDeadline
                        ||(beforeDeadline>0&&previousNow<beforeDeadline&&now>=beforeDeadline))
                    actual.add(new State(update,now,session.combo(),session.customState(),deadline));
            }
            List<State> source=expected.get(mode);require(source.equals(actual),mode+" timer state trace drift expected="+source+" actual="+actual);
            for(int index=0;index<source.size();index++){State state=source.get(index);if(state.now()==state.deadline())equality++;if(index==0||state.deadline()!=previousDeadline){changes++;previousDeadline=state.deadline();}fields+=5;}
            String[] summary=cases.get(mode);require(summary!=null&&tag(summary[2],"states=")==actual.size()
                    &&tag(summary[3],"combo=")==session.combo()&&tag(summary[4],"custom=")==session.customState()
                    &&Long.parseLong(summary[5].substring("now=".length()))==session.sourceTimeMillis()
                    &&Long.parseLong(summary[6].substring("deadline=".length()))==session.timerDeadlineMillis(),mode+" timer summary drift");
            previousDeadline=0;
        }
        require(equality==20&&changes==22,"timer equality/change totals drift");return new Result(48,equality,changes,fields);
    }
    private static int tag(String value,String prefix){require(value.startsWith(prefix),"timer tag drift");return Integer.parseInt(value.substring(prefix.length()));}
    private static int i(String value){return Integer.parseInt(value);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("official Lua Ball timer: "+message);}
}
