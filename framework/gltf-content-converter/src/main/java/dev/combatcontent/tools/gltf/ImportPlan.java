package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.util.*;
import static dev.combatcontent.tools.gltf.Json.*;

/** Caller-authored mappings and basis; source names and gameplay bindings are never guessed. */
public record ImportPlan(ContentId pack,String license,ContentId model,ContentId presentation,int scene,List<Float> sourceToTarget,
                         String defaultFilter,Map<Integer,String> nodes,Map<String,String> meshes,List<Socket> sockets,Map<String,String> roles,List<Clip> animations,List<Action> actions,List<MorphTrack> morphWeights){
    public record Socket(String id,int node,List<Float> localMatrix){}
    public record Clip(int source,ContentId id){}
    public record Action(String id,int animation,boolean loop,List<String> hiddenMeshes){}
    public record MorphKey(float phase,float weight){
        public MorphKey{if(!Float.isFinite(phase)||phase<0||phase>1||!Float.isFinite(weight)||weight<0||weight>1)throw bad("morph weight key domain");}
    }
    public record MorphTrack(int target,List<MorphKey> keys){
        public MorphTrack{if(target<0||keys.isEmpty()||keys.size()>4096)throw bad("morph weight track domain");keys=List.copyOf(keys);float previous=-1;for(var key:keys){if(key.phase()<=previous)throw bad("morph weight key order");previous=key.phase();}}
    }
    public ImportPlan(ContentId pack,String license,ContentId model,ContentId presentation,int scene,List<Float> sourceToTarget,
                      String defaultFilter,Map<Integer,String> nodes,Map<String,String> meshes,List<Socket> sockets,Map<String,String> roles,List<Clip> animations,List<Action> actions){
        this(pack,license,model,presentation,scene,sourceToTarget,defaultFilter,nodes,meshes,sockets,roles,animations,actions,List.of());
    }
    public ImportPlan{
        Objects.requireNonNull(pack);Objects.requireNonNull(model);Objects.requireNonNull(presentation);new PackManifest(pack,license,List.of(new PackManifest.Entry(model,"model","model.json","0".repeat(64))));
        new ModelDocument.Node("import_basis",null,sourceToTarget);sourceToTarget=List.copyOf(sourceToTarget);if(scene<0||!Set.of("nearest","linear").contains(defaultFilter))throw bad("import scene/default sampler policy");
        nodes=Map.copyOf(nodes);meshes=Map.copyOf(meshes);sockets=List.copyOf(sockets);roles=Map.copyOf(roles);animations=List.copyOf(animations);actions=List.copyOf(actions);morphWeights=List.copyOf(morphWeights);
        for(var e:nodes.entrySet()){if(e.getKey()<0||e.getValue().equals("import_basis"))throw bad("node mapping/basis identity");localName(e.getValue());}meshes.values().forEach(Json::localName);if(actions.isEmpty()||animations.isEmpty())throw bad("explicit source animation/action bindings required");
        var sourceIds=new HashSet<Integer>();var clipIds=new HashSet<ContentId>();for(var c:animations)if(c.source()<0||!sourceIds.add(c.source())||!clipIds.add(c.id()))throw bad("duplicate imported animation identity");for(var a:actions){localName(a.id());if(!sourceIds.contains(a.animation()))throw bad("action source animation unselected");}
        var morphIds=new HashSet<Integer>();for(var track:morphWeights)if(!morphIds.add(track.target()))throw bad("duplicate morph weight track");
    }
    public static ImportPlan decode(byte[] bytes){
        var r=ContentJson.object(bytes);int version=integer(r.get("version"));if(version==1)fields(r,"format","version","pack","license","model","presentation","scene","sourceToTarget","defaultFilter","nodes","meshes","sockets","roles","animations","actions");else if(version==2)fields(r,"format","version","pack","license","model","presentation","scene","sourceToTarget","defaultFilter","nodes","meshes","sockets","roles","animations","actions","morphWeights");else throw bad("import plan format/version");if(!str(r.get("format")).equals("combat-gltf-import-plan"))throw bad("import plan format/version");
        var nodes=new TreeMap<Integer,String>();obj(r.get("nodes")).entrySet().forEach(e->{if(!e.getKey().matches("0|[1-9][0-9]*"))throw bad("source node index mapping");nodes.put(Integer.parseInt(e.getKey()),str(e.getValue()));});var meshes=new TreeMap<String,String>();obj(r.get("meshes")).entrySet().forEach(e->meshes.put(e.getKey(),str(e.getValue())));var roles=new TreeMap<String,String>();obj(r.get("roles")).entrySet().forEach(e->roles.put(e.getKey(),str(e.getValue())));
        var sockets=new ArrayList<Socket>();for(var e:arr(r.get("sockets"))){var o=obj(e);fields(o,"id","node","localMatrix");sockets.add(new Socket(str(o.get("id")),integer(o.get("node")),vector(o.get("localMatrix"),16)));}
        var clips=new ArrayList<Clip>();for(var e:arr(r.get("animations"))){var o=obj(e);fields(o,"source","id");clips.add(new Clip(integer(o.get("source")),new ContentId(str(o.get("id")))));}
        var actions=new ArrayList<Action>();for(var e:arr(r.get("actions"))){var o=obj(e);fields(o,"id","animation","loop","hiddenMeshes");var hidden=new ArrayList<String>();for(var m:arr(o.get("hiddenMeshes")))hidden.add(str(m));actions.add(new Action(str(o.get("id")),integer(o.get("animation")),bool(o,"loop",false),List.copyOf(hidden)));}
        var morphWeights=new ArrayList<MorphTrack>();if(version==2)for(var value:arr(r.get("morphWeights"))){var row=obj(value);fields(row,"target","keys");var keys=new ArrayList<MorphKey>();for(var keyValue:arr(row.get("keys"))){var key=obj(keyValue);fields(key,"phase","weight");keys.add(new MorphKey(number(key.get("phase")),number(key.get("weight"))));}morphWeights.add(new MorphTrack(integer(row.get("target")),keys));}
        return new ImportPlan(new ContentId(str(r.get("pack"))),str(r.get("license")),new ContentId(str(r.get("model"))),new ContentId(str(r.get("presentation"))),integer(r.get("scene")),vector(r.get("sourceToTarget"),16),str(r.get("defaultFilter")),nodes,meshes,sockets,roles,clips,actions,morphWeights);
    }
}
