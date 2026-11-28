package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit action/clip, mesh visibility and semantic socket roles for one model. */
public record PresentationDocument(ContentId id,ContentId model,Map<String,String> sockets,List<Action> actions,ContentId hud,ContentId materialProgram,ContentId skin,ContentId morph){
    public PresentationDocument(ContentId id,ContentId model,Map<String,String> sockets,List<Action> actions){this(id,model,sockets,actions,null,null,null,null);}
    public PresentationDocument(ContentId id,ContentId model,Map<String,String> sockets,List<Action> actions,ContentId hud){this(id,model,sockets,actions,hud,null,null,null);}
    public PresentationDocument(ContentId id,ContentId model,Map<String,String> sockets,List<Action> actions,ContentId hud,ContentId materialProgram){this(id,model,sockets,actions,hud,materialProgram,null,null);}
    public PresentationDocument(ContentId id,ContentId model,Map<String,String> sockets,List<Action> actions,ContentId hud,ContentId materialProgram,ContentId skin){this(id,model,sockets,actions,hud,materialProgram,skin,null);}
    public PresentationDocument{
        Objects.requireNonNull(id);Objects.requireNonNull(model);sockets=Map.copyOf(sockets);actions=List.copyOf(actions);
        if(sockets.size()>4096||actions.isEmpty()||actions.size()>4096)throw bad("presentation bounds");
        sockets.forEach((role,node)->{ModelDocument.name(role);ModelDocument.name(node);});
        var names=new HashSet<String>();for(var action:actions)if(!names.add(action.id()))throw bad("duplicate presentation action");
    }
    public record Action(String id,ContentId animation,boolean loop,List<String> hiddenMeshes){
        public Action{ModelDocument.name(id);Objects.requireNonNull(animation);hiddenMeshes=List.copyOf(hiddenMeshes);
            if(hiddenMeshes.size()>4096||new HashSet<>(hiddenMeshes).size()!=hiddenMeshes.size())throw bad("duplicate/too many hidden meshes");
            hiddenMeshes.forEach(ModelDocument::name);}
    }
    public void bind(ModelDocument document,Map<ContentId,AnimationDocument> clips){bind(document,clips,Map.of(),Map.of(),Map.of(),Map.of());}
    public void bind(ModelDocument document,Map<ContentId,AnimationDocument> clips,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,TextureDocument> textures){bind(document,clips,materialPrograms,textures,Map.of(),Map.of());}
    public void bind(ModelDocument document,Map<ContentId,AnimationDocument> clips,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,TextureDocument> textures,Map<ContentId,SkinDocument> skins){bind(document,clips,materialPrograms,textures,skins,Map.of());}
    public void bind(ModelDocument document,Map<ContentId,AnimationDocument> clips,Map<ContentId,MaterialProgramDocument> materialPrograms,Map<ContentId,TextureDocument> textures,Map<ContentId,SkinDocument> skins,Map<ContentId,MorphDocument> morphs){
        if(!model.equals(document.id()))throw bad("presentation/model identity differs");
        var socketIds=new HashSet<String>();document.sockets().forEach(s->socketIds.add(s.id()));
        if(!socketIds.containsAll(sockets.values()))throw bad("unbound semantic socket");
        var meshIds=new HashSet<String>();document.meshes().forEach(m->meshIds.add(m.id()));
        for(var action:actions){
            var clip=clips.get(action.animation());if(clip==null)throw bad("presentation clip absent");clip.bind(document);
            if(!meshIds.containsAll(action.hiddenMeshes()))throw bad("hidden mesh absent");
        }
        if(materialProgram!=null){var program=materialPrograms.get(materialProgram);if(program==null)throw bad("presentation material program absent");program.bind(document,textures);}
        if(skin!=null){var value=skins.get(skin);if(value==null)throw bad("presentation skin absent");value.bind(document);}
        if(morph!=null){var value=morphs.get(morph);if(value==null)throw bad("presentation morph absent");value.bind(document);}
    }
    public Action action(String name){return actions.stream().filter(a->a.id().equals(name)).findFirst().orElseThrow(()->bad("unknown presentation action: "+name));}
    public static PresentationDocument decode(byte[] bytes){
        var root=parse(bytes);int version=integer(root.get("version"));if(version==1)fields(root,"format","version","id","model","sockets","actions");else if(version==2)fields(root,"format","version","id","model","sockets","actions","hud");else if(version==3)fields(root,"format","version","id","model","sockets","actions","hud","materialProgram");else if(version==4)fields(root,"format","version","id","model","sockets","actions","hud","materialProgram","skin");else if(version==5)fields(root,"format","version","id","model","sockets","actions","hud","materialProgram","skin","morph");else throw bad("unsupported presentation format/version");
        if(!string(root.get("format")).equals("combat-presentation")||(version<1||version>5))throw bad("unsupported presentation format/version");
        var sockets=new LinkedHashMap<String,String>();object(root.get("sockets")).entrySet().forEach(e->sockets.put(e.getKey(),string(e.getValue())));
        var actions=new ArrayList<Action>();
        for(var element:array(root.get("actions"))){var row=object(element);fields(row,"id","animation","loop","hiddenMeshes");
            var hidden=new ArrayList<String>();array(row.get("hiddenMeshes")).forEach(e->hidden.add(string(e)));
            actions.add(new Action(string(row.get("id")),new ContentId(string(row.get("animation"))),bool(row.get("loop")),hidden));}
        return new PresentationDocument(new ContentId(string(root.get("id"))),new ContentId(string(root.get("model"))),sockets,actions,version==1||root.get("hud").isJsonNull()?null:new ContentId(string(root.get("hud"))),version<3||root.get("materialProgram").isJsonNull()?null:new ContentId(string(root.get("materialProgram"))),version<4||root.get("skin").isJsonNull()?null:new ContentId(string(root.get("skin"))),version<5||root.get("morph").isJsonNull()?null:new ContentId(string(root.get("morph"))));
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-presentation");int version=morph!=null?5:skin!=null?4:materialProgram!=null?3:hud==null?1:2;root.addProperty("version",version);root.addProperty("id",id.value());root.addProperty("model",model.value());if(version>=2)root.add("hud",hud==null?JsonNull.INSTANCE:new JsonPrimitive(hud.value()));if(version>=3)root.add("materialProgram",materialProgram==null?JsonNull.INSTANCE:new JsonPrimitive(materialProgram.value()));if(version>=4)root.add("skin",skin==null?JsonNull.INSTANCE:new JsonPrimitive(skin.value()));if(version>=5)root.add("morph",morph==null?JsonNull.INSTANCE:new JsonPrimitive(morph.value()));
        var roles=new JsonObject();new TreeMap<>(sockets).forEach(roles::addProperty);root.add("sockets",roles);var rows=new JsonArray();var gson=new Gson();
        for(var action:actions){var row=new JsonObject();row.addProperty("id",action.id());row.addProperty("animation",action.animation().value());row.addProperty("loop",action.loop());row.add("hiddenMeshes",gson.toJsonTree(action.hiddenMeshes()));rows.add(row);}
        root.add("actions",rows);return ProtocolJson.encode(root);
    }
}
