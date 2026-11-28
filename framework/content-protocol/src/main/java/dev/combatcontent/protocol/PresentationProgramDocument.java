package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Compiled presentation inputs. Logical handlers/data do not execute a clock or acquire live resources. */
public record PresentationProgramDocument(ContentId id,ContentId model,int materialCount,List<Material> materials,
        List<List<ContentId>> materialStages,List<ContentId> aggregateResources,List<Resource> resources,
        List<Action> actions,List<Selection> catalog,boolean catalogComplete) {
    public record Material(int slot,List<String> channels,ContentId texture){
        public Material{if(slot<0||slot>4095)throw bad("presentation material slot");channels=words(channels,17);}
    }
    public record Resource(String id,ContentId kind,ContentId asset,boolean initializationReserved){
        public Resource{ModelDocument.name(id);Objects.requireNonNull(kind);Objects.requireNonNull(asset);}
    }
    public record LocalResource(ContentId asset,String binding){
        public LocalResource{Objects.requireNonNull(asset);if(binding!=null)ModelDocument.name(binding);}
    }
    public record Event(String id,int targetSlot,ContentId handler,ContentId node,List<String> arguments){
        public Event{ModelDocument.name(id);Objects.requireNonNull(handler);arguments=words(arguments,8);}
    }
    public record Group(int frame,List<Event> events){
        public Group{events=List.copyOf(events);if(events.size()>4096)throw bad("presentation event group budget");}
    }
    public record Action(ContentId id,ContentId animation,int frameCount,boolean initialization,
                         List<LocalResource> resources,List<Group> groups){
        public Action{Objects.requireNonNull(id);resources=List.copyOf(resources);groups=List.copyOf(groups);if(frameCount<0||frameCount>10_000_000||resources.size()>4096||groups.size()>65536)throw bad("presentation action budget");Integer previous=null;for(var g:groups){if(previous!=null&&g.frame()<=previous)throw bad("compiled presentation group order");previous=g.frame();}}
    }
    public record Control(int frame,int ordinal,ContentId handler,String value){
        public Control{if(ordinal<0)throw bad("presentation control ordinal");Objects.requireNonNull(handler);words(List.of(value),1);}
    }
    public record Selection(int ordinal,ContentId action,ContentId animation,List<Control> controls){
        public Selection{if(ordinal<0)throw bad("presentation selection ordinal");Objects.requireNonNull(action);controls=List.copyOf(controls);if(controls.size()>100_000)throw bad("presentation control budget");}
    }
    public PresentationProgramDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(model);materials=List.copyOf(materials);materialStages=materialStages.stream().map(List::copyOf).toList();aggregateResources=List.copyOf(aggregateResources);resources=List.copyOf(resources);actions=List.copyOf(actions);catalog=List.copyOf(catalog);
        if(materialCount<0||materialCount>4096||materials.size()>4096||materialStages.size()>4096||aggregateResources.size()>65536||resources.size()>65536||actions.size()>4096||catalog.size()>4096)throw bad("presentation table budget");
        for(var s:materialStages)if(s.size()>16)throw bad("presentation material-stage budget");var resourceIds=new HashSet<String>();for(var r:resources)if(!resourceIds.add(r.id()))throw bad("duplicate presentation resource");var actionIds=new HashSet<ContentId>();var eventIds=new HashSet<String>();long events=0,controls=0;
        var resourceAssets=new HashMap<String,ContentId>();for(var r:resources)resourceAssets.put(r.id(),r.asset());
        for(var a:actions){if(!actionIds.add(a.id()))throw bad("duplicate compiled presentation action");for(var r:a.resources())if(r.binding()!=null){if(!resourceIds.contains(r.binding()))throw bad("presentation local binding absent");if(!r.asset().equals(resourceAssets.get(r.binding())))throw bad("presentation local binding asset differs");}for(var g:a.groups())for(var e:g.events()){if(!eventIds.add(e.id()))throw bad("duplicate presentation event identity");if(++events>100_000)throw bad("presentation event budget");}}
        for(var c:catalog){controls+=c.controls().size();if(controls>100_000)throw bad("presentation control budget");}
    }
    private static List<String> words(List<String> values,int width){values=List.copyOf(values);if(values.size()!=width||values.stream().anyMatch(w->!ProtocolPatterns.HEX_WORD.matcher(w).matches()))throw bad("presentation raw binary32 words required");return values;}
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-presentation-program");root.addProperty("version",1);root.addProperty("id",id.value());root.addProperty("model",model.value());root.addProperty("materialCount",materialCount);root.addProperty("catalogComplete",catalogComplete);var gson=new GsonBuilder().serializeNulls().create();
        var mats=new JsonArray();for(var m:materials){var row=new JsonObject();row.addProperty("slot",m.slot());row.add("channels",gson.toJsonTree(m.channels()));put(row,"texture",m.texture());mats.add(row);}root.add("materials",mats);var stages=new JsonArray();for(var s:materialStages)stages.add(ids(s));root.add("materialStages",stages);root.add("aggregateResources",ids(aggregateResources));
        var rs=new JsonArray();for(var r:resources){var row=new JsonObject();row.addProperty("id",r.id());put(row,"kind",r.kind());put(row,"asset",r.asset());row.addProperty("initializationReserved",r.initializationReserved());rs.add(row);}root.add("resources",rs);
        var as=new JsonArray();for(var a:actions){var row=new JsonObject();put(row,"id",a.id());put(row,"animation",a.animation());row.addProperty("frameCount",a.frameCount());row.addProperty("initialization",a.initialization());var local=new JsonArray();for(var l:a.resources()){var v=new JsonObject();put(v,"asset",l.asset());v.add("binding",l.binding()==null?JsonNull.INSTANCE:new JsonPrimitive(l.binding()));local.add(v);}row.add("resources",local);var groups=new JsonArray();for(var g:a.groups()){var v=new JsonObject();v.addProperty("frame",g.frame());var es=new JsonArray();for(var e:g.events()){var z=new JsonObject();z.addProperty("id",e.id());z.addProperty("targetSlot",e.targetSlot());put(z,"handler",e.handler());put(z,"node",e.node());z.add("arguments",gson.toJsonTree(e.arguments()));es.add(z);}v.add("events",es);groups.add(v);}row.add("groups",groups);as.add(row);}root.add("actions",as);
        var cs=new JsonArray();for(var c:catalog){var row=new JsonObject();row.addProperty("ordinal",c.ordinal());put(row,"action",c.action());put(row,"animation",c.animation());var controls=new JsonArray();for(var v:c.controls()){var z=new JsonObject();z.addProperty("frame",v.frame());z.addProperty("ordinal",v.ordinal());put(z,"handler",v.handler());z.addProperty("value",v.value());controls.add(z);}row.add("controls",controls);cs.add(row);}root.add("catalog",cs);return ProtocolJson.encode(root);
    }
    public static PresentationProgramDocument decode(byte[] bytes){
        var r=parse(bytes);fields(r,"format","version","id","model","materialCount","catalogComplete","materials","materialStages","aggregateResources","resources","actions","catalog");if(!string(r.get("format")).equals("combat-presentation-program")||integer(r.get("version"))!=1)throw bad("presentation program format/version");
        var materials=new ArrayList<Material>();for(var item:limited(r.get("materials"),4096)){var v=object(item);fields(v,"slot","channels","texture");materials.add(new Material(integer(v.get("slot")),strings(v.get("channels"),17),id(v.get("texture"))));}
        var stages=new ArrayList<List<ContentId>>();for(var s:limited(r.get("materialStages"),4096))stages.add(idList(s,16));var resources=new ArrayList<Resource>();for(var item:limited(r.get("resources"),65536)){var v=object(item);fields(v,"id","kind","asset","initializationReserved");resources.add(new Resource(string(v.get("id")),id(v.get("kind")),id(v.get("asset")),bool(v.get("initializationReserved"))));}
        var actions=new ArrayList<Action>();long total=0;for(var item:limited(r.get("actions"),4096)){var v=object(item);fields(v,"id","animation","frameCount","initialization","resources","groups");var local=new ArrayList<LocalResource>();for(var x:limited(v.get("resources"),4096)){var l=object(x);fields(l,"asset","binding");local.add(new LocalResource(id(l.get("asset")),l.get("binding").isJsonNull()?null:string(l.get("binding"))));}var groups=new ArrayList<Group>();for(var x:limited(v.get("groups"),65536)){var g=object(x);fields(g,"frame","events");var events=new ArrayList<Event>();for(var y:limited(g.get("events"),4096)){if(++total>100_000)throw bad("presentation event budget");var e=object(y);fields(e,"id","targetSlot","handler","node","arguments");events.add(new Event(string(e.get("id")),integer(e.get("targetSlot")),id(e.get("handler")),id(e.get("node")),strings(e.get("arguments"),8)));}groups.add(new Group(integer(g.get("frame")),events));}actions.add(new Action(id(v.get("id")),id(v.get("animation")),integer(v.get("frameCount")),bool(v.get("initialization")),local,groups));}
        var catalog=new ArrayList<Selection>();for(var item:limited(r.get("catalog"),4096)){var v=object(item);fields(v,"ordinal","action","animation","controls");var controls=new ArrayList<Control>();for(var x:limited(v.get("controls"),100_000)){var c=object(x);fields(c,"frame","ordinal","handler","value");controls.add(new Control(integer(c.get("frame")),integer(c.get("ordinal")),id(c.get("handler")),string(c.get("value"))));}catalog.add(new Selection(integer(v.get("ordinal")),id(v.get("action")),id(v.get("animation")),controls));}
        return new PresentationProgramDocument(id(r.get("id")),id(r.get("model")),integer(r.get("materialCount")),materials,stages,idList(r.get("aggregateResources"),65536),resources,actions,catalog,bool(r.get("catalogComplete")));
    }
    private static JsonArray limited(JsonElement e,int max){var a=array(e);if(a.size()>max)throw bad("presentation table budget");return a;}
    private static List<String> strings(JsonElement e,int count){var a=limited(e,count);if(a.size()!=count)throw bad("presentation word width");var v=new ArrayList<String>();for(var x:a)v.add(string(x));return v;}
    private static ContentId id(JsonElement e){return e.isJsonNull()?null:new ContentId(string(e));}
    private static void put(JsonObject o,String key,ContentId id){o.add(key,id==null?JsonNull.INSTANCE:new JsonPrimitive(id.value()));}
    private static JsonArray ids(List<ContentId> values){var a=new JsonArray();values.forEach(v->a.add(v.value()));return a;}
    private static List<ContentId> idList(JsonElement e,int max){var v=new ArrayList<ContentId>();for(var x:limited(e,max))v.add(Objects.requireNonNull(id(x)));return v;}
    private static boolean bool(JsonElement e){if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isBoolean())throw bad("presentation boolean required");return e.getAsBoolean();}
}
