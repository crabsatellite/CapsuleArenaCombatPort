package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import dev.capsulearena.combat.SourceActionTiming;

/** Dedicated literal jump_01 catalog. Sparse combat-action tables cannot prove
 * the presence or absence of a movement action. Missing/unsupported source
 * entries are not replaced with WAIT or an invented duration. */
public final class SourceJumpActionTimeline {
    public record Profile(String unit,String model,String action,String animation,int frames,
                          List<List<JsonElement>> controls) {
        public boolean supportedClock(){
            return controls.stream().allMatch(c->c.size()==4&&(c.get(2).getAsInt()==17||c.get(2).getAsInt()==18));
        }
        public SourceActionTiming.Profile sourceControls(){
            if(!supportedClock())throw new IllegalStateException("jump Start has unconsumed source controls");
            return new SourceActionTiming.Profile(model,action,animation,controls.stream().map(c->
                    new SourceActionTiming.Control(c.get(0).getAsInt(),c.get(1).getAsInt(),c.get(2).getAsInt(),c.get(3).getAsFloat())).toList());
        }
    }
    private record Library(int schemaVersion,String sourceExeSha256,Map<String,Profile> profiles) { }
    private static final Map<String,Profile> PROFILES=load();
    private SourceJumpActionTimeline() { }
    public static Profile get(String unit){return PROFILES.get(unit);}
    private static Map<String,Profile> load(){
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/jump_action_timing.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)){
            if(stream==null)throw new IllegalStateException("jump action source catalog missing");
            var library=new Gson().fromJson(new InputStreamReader(stream,StandardCharsets.UTF_8),Library.class);
            if(library.schemaVersion()!=1||library.profiles()==null||library.profiles().isEmpty()
                    ||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(library.sourceExeSha256()))
                throw new IllegalStateException("jump action source identity/schema differs");
            for(var entry:library.profiles().entrySet()){
                var p=entry.getValue();
                if(!entry.getKey().equals(p.unit())||!"jump_01".equals(p.action())||p.model().isBlank()
                        ||p.animation().isBlank()||p.frames()<1||p.controls()==null)
                    throw new IllegalStateException("jump action exact binding differs");
            }
            return Map.copyOf(library.profiles());
        }catch(Exception error){throw new IllegalStateException("jump action source unavailable",error);}
    }
}
