package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit directed graph. No reverse edge, model identity, clock or refill is inferred. */
public record FormSetDocument(ContentId id,String initial,Map<String,ContentId> forms,List<Edge> edges,String pools,String vitals) {
    public enum Commit { ENTRY, RELEASE }
    public record Edge(String id,String from,String to,String trigger,String visual,String pose,ContentId clock,
                       Commit commit,float initialRate,double coastingRetention,int clockAdvancesPerStep,FormAdmission admission) {
        public Edge(String id,String from,String to,String trigger,String visual,String pose,ContentId clock,Commit commit,float initialRate,double coastingRetention,int clockAdvancesPerStep){this(id,from,to,trigger,visual,pose,clock,commit,initialRate,coastingRetention,clockAdvancesPerStep,FormAdmission.unrestricted());}
        public Edge(String id,String from,String to,String trigger,String visual,String pose,ContentId clock,Commit commit,float initialRate,double coastingRetention){this(id,from,to,trigger,visual,pose,clock,commit,initialRate,coastingRetention,1);}
        public Edge {
            for(String name:List.of(id,from,to,trigger,visual,pose))ModelDocument.name(name);
            Objects.requireNonNull(clock);Objects.requireNonNull(commit);Objects.requireNonNull(admission);
            if(from.equals(to)||(!visual.equals(from)&&!visual.equals(to))||!Float.isFinite(initialRate)||initialRate<=0||!Double.isFinite(coastingRetention)||coastingRetention<0||coastingRetention>1||clockAdvancesPerStep<1||clockAdvancesPerStep>16)throw bad("invalid directed form edge");
        }
    }
    public FormSetDocument {
        Objects.requireNonNull(id);ModelDocument.name(initial);forms=Map.copyOf(forms);edges=List.copyOf(edges);
        if(forms.isEmpty()||forms.size()>64||!forms.containsKey(initial)||edges.size()>256||!"form_local_tick_all".equals(pools)||!"preserve_absolute_clamp".equals(vitals))throw bad("unsupported form graph/resource policy");
        forms.forEach((name,assembly)->{ModelDocument.name(name);Objects.requireNonNull(assembly);});var ids=new HashSet<String>();var inputs=new HashSet<String>();
        for(var edge:edges)if(!forms.containsKey(edge.from())||!forms.containsKey(edge.to())||!ids.add(edge.id())||!inputs.add(edge.from()+"/"+edge.trigger()))throw bad("unbound/ambiguous form edge");
    }
    void bind(Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,PresentationDocument> presentations,Map<ContentId,ActionDocument> actions){
        for(var assembly:forms.values())if(!assemblies.containsKey(assembly))throw bad("form assembly absent");
        for(var edge:edges){
            for(var resource:edge.admission().resources()){
                if(!forms.containsKey(resource.form()))throw bad("admission form absent");
                var assembly=assemblies.get(forms.get(resource.form()));
                if(assembly==null||assembly.weapons().stream().noneMatch(w->w.role().equals(resource.weapon())))throw bad("unbound admission magazine");
            }
            var visual=assemblies.get(forms.get(edge.visual()));var pose=presentations.get(visual.presentation()).action(edge.pose());
            if(pose.loop()||!actions.containsKey(edge.clock()))throw bad("form requires explicit nonloop pose and clock");
        }
    }
    public static FormSetDocument decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","id","initial","forms","edges","pools","vitals");
        int version=integer(root.get("version"));if(!string(root.get("format")).equals("combat-form-set")||(version<1||version>3))throw bad("unsupported form-set format/version");
        var forms=new TreeMap<String,ContentId>();object(root.get("forms")).entrySet().forEach(e->forms.put(e.getKey(),new ContentId(string(e.getValue()))));var edges=new ArrayList<Edge>();
        for(var value:array(root.get("edges"))){var e=object(value);
            if(version==1)fields(e,"id","from","to","trigger","visual","pose","clock","commit","initialRate","coastingRetention");
            else if(version==2)fields(e,"id","from","to","trigger","visual","pose","clock","commit","initialRate","coastingRetention","clockAdvancesPerStep");
            else fields(e,"id","from","to","trigger","visual","pose","clock","commit","initialRate","coastingRetention","clockAdvancesPerStep","admission");
            edges.add(new Edge(string(e.get("id")),string(e.get("from")),string(e.get("to")),string(e.get("trigger")),string(e.get("visual")),string(e.get("pose")),new ContentId(string(e.get("clock"))),Commit.valueOf(string(e.get("commit"))),number(e.get("initialRate")),number64(e.get("coastingRetention")),version==1?1:integer(e.get("clockAdvancesPerStep")),version<3?FormAdmission.unrestricted():FormAdmission.decode(e.get("admission"))));}
        return new FormSetDocument(new ContentId(string(root.get("id"))),string(root.get("initial")),forms,edges,string(root.get("pools")),string(root.get("vitals")));
    }
    public byte[] encode(){
        int version=edges.stream().anyMatch(e->!e.admission().all().isEmpty())?3:edges.stream().anyMatch(e->e.clockAdvancesPerStep()!=1)?2:1;
        var root=new JsonObject();root.addProperty("format","combat-form-set");root.addProperty("version",version);root.addProperty("id",id.value());root.addProperty("initial",initial);var references=new JsonObject();new TreeMap<>(forms).forEach((name,assembly)->references.addProperty(name,assembly.value()));root.add("forms",references);var rows=new JsonArray();
        for(var e:edges){var r=new JsonObject();r.addProperty("id",e.id());r.addProperty("from",e.from());r.addProperty("to",e.to());r.addProperty("trigger",e.trigger());r.addProperty("visual",e.visual());r.addProperty("pose",e.pose());r.addProperty("clock",e.clock().value());r.addProperty("commit",e.commit().name());r.addProperty("initialRate",e.initialRate());r.addProperty("coastingRetention",e.coastingRetention());if(version>=2)r.addProperty("clockAdvancesPerStep",e.clockAdvancesPerStep());if(version==3)r.add("admission",e.admission().encode());rows.add(r);}
        root.add("edges",rows);root.addProperty("pools",pools);root.addProperty("vitals",vitals);return ProtocolJson.encode(root);
    }
}
