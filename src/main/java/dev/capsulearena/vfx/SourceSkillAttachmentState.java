package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CSkill admission/release and one shared object, independent of model swaps.
 * Driver resolves literal memberships; no per-form duplication of shared FX. */
public final class SourceSkillAttachmentState {
    public record Profile(int skillId,String family,String path,String node,float x,float y,float z,
                          float scale,boolean shared,boolean deleteOnRelease) { }
    public record Creation(int handle,List<String> memberships,String parentForm) { }
    public record Instance(int skillId,String form,int handle,Profile profile,boolean released,List<String> memberships,String parentForm) { }
    public interface Driver {
        Creation create(Profile profile,List<String> forms);
        void detach(int handle);
        void destroy(int handle);
    }
    private static final Map<String,List<Profile>> PROFILES=load();
    private final Map<Integer,List<Instance>> instances=new LinkedHashMap<>();
    private List<Integer> active=List.of(),unconsumedShared=List.of();
    public static List<Profile> profiles(String form){return PROFILES.getOrDefault(form,List.of());}
    public List<Instance> snapshot(){return instances.values().stream().flatMap(List::stream).toList();}
    public List<Integer> unconsumedShared(){return unconsumedShared;}
    public void clear(Driver driver){for(var i:snapshot())driver.destroy(i.handle());instances.clear();active=unconsumedShared=List.of();}
    public void synchronize(String activeForm,List<String> loadedForms,List<Integer> skillIds,Driver driver){
        var next=profiles(activeForm).stream().filter(p->skillIds.contains(p.skillId())).map(Profile::skillId).distinct().toList();
        for(int sid:active)if(!next.contains(sid)){
            var old=instances.getOrDefault(sid,List.of());var retained=new ArrayList<Instance>();
            for(var i:old){if(i.released()){retained.add(i);continue;}driver.detach(i.handle());if(i.profile().deleteOnRelease())driver.destroy(i.handle());
                else retained.add(new Instance(i.skillId(),i.form(),i.handle(),i.profile(),true,i.memberships(),i.parentForm()));}
            if(retained.isEmpty())instances.remove(sid);else instances.put(sid,List.copyOf(retained));
        }
        var open=new ArrayList<Integer>();
        for(int sid:next){
            var p=profiles(activeForm).stream().filter(v->v.skillId()==sid).findFirst().orElseThrow();
            if(active.contains(sid))continue;
            // Release retains these pointers in native slots, but a subsequent
            // admission allocates new objects. Detached originals are not reset
            // and resurrected. The adapter retains them until owner cleanup.
            var rows=new ArrayList<>(instances.getOrDefault(sid,List.of()));
            // Native always attaches active first, then parked, independently
            // of the original load order; missing nodes never change +F8.
            if(p.shared()){
                var ordered=new ArrayList<String>();ordered.add(activeForm);loadedForms.stream().filter(f->!f.equals(activeForm)).forEach(ordered::add);
                var result=driver.create(p,List.copyOf(ordered));rows.add(new Instance(sid,activeForm,result.handle(),p,false,result.memberships(),result.parentForm()));
            }else for(String form:loadedForms){var result=driver.create(p,List.of(form));rows.add(new Instance(sid,form,result.handle(),p,false,result.memberships(),result.parentForm()));}
            instances.put(sid,List.copyOf(rows));
        }
        active=next;unconsumedShared=List.copyOf(open);
    }
    private static Map<String,List<Profile>> load(){
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/skill_attachments.json"))){
            if(input==null)throw new IllegalStateException("missing skill attachment source carrier");
            var root=JsonParser.parseString(new String(input.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceExeSha256").getAsString()))throw new IllegalStateException("skill attachment source differs");
            var result=new LinkedHashMap<String,List<Profile>>();
            for(var entry:root.getAsJsonObject("profiles").entrySet()){
                var rows=new ArrayList<Profile>();for(var element:entry.getValue().getAsJsonObject().getAsJsonArray("skills")){
                    var p=element.getAsJsonObject();var pos=p.getAsJsonArray("position");
                    rows.add(new Profile(p.get("skillId").getAsInt(),p.get("family").getAsString(),p.get("path").getAsString(),p.get("node").getAsString(),
                        pos.get(0).getAsFloat(),pos.get(1).getAsFloat(),pos.get(2).getAsFloat(),p.get("scale").getAsFloat(),p.get("shared").getAsBoolean(),p.get("deleteOnRelease").getAsBoolean()));
                }result.put(entry.getKey(),List.copyOf(rows));
            }
            return Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("source skill attachment profiles unavailable",e);}
    }
}
