package dev.capsulearena.animation.obs;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.format.ZoaMaterial;
import java.nio.*;
import java.util.*;

/** Private semantic binding; conversion compares old APIs, runtime consumes typed data without OBS parsing. */
public final class SourcePresentationProjection {
    public record Inputs(PresentationProgramDocument program,byte[] binding,String sourceApiSha256) { }
    private SourcePresentationProjection() { }
    private static final class Aliases {
        final Map<ContentId,String> strings=new LinkedHashMap<>();final Map<ContentId,Integer> operations=new LinkedHashMap<>(),kinds=new LinkedHashMap<>();final Map<ContentId,ContentId> names=new LinkedHashMap<>();final Map<String,Integer> reserved=new LinkedHashMap<>();
        ContentId string(String role,String value){var bytes=ByteBuffer.allocate(value.length()*2).order(ByteOrder.LITTLE_ENDIAN);for(int i=0;i<value.length();i++)bytes.putChar(value.charAt(i));var id=new ContentId("imported:"+role+"/"+FolderPack.sha256(bytes.array()));var old=strings.putIfAbsent(id,value);if(old!=null&&!old.equals(value))throw new IllegalArgumentException("presentation string alias collision");return id;}
        ContentId optional(String role,String value){return value.isEmpty()?null:string(role,value);}
        ContentId operation(int raw){String name=null;for(var t:AnimEventType.values())if(t.id==raw&&!t.name().startsWith("UNKNOWN"))name=t.name().toLowerCase(Locale.ROOT);var id=name==null?opaque("operation",raw):new ContentId("presentation:"+name);put(operations,id,raw);return id;}
        ContentId kind(int raw){var id=switch(raw){case ObsDataStore.RES_TYPE_EFFECT->new ContentId("visual:effect");case ObsDataStore.RES_TYPE_SOUND->new ContentId("audio:source");case ObsDataStore.RES_TYPE_MODEL->new ContentId("visual:model");default->opaque("resource-kind",raw);};put(kinds,id,raw);return id;}
    }
    private static ContentId opaque(String kind,int raw){return new ContentId("imported:"+kind+"/"+FolderPack.sha256(ByteBuffer.allocate(4).putInt(raw).array()));}
    private static void put(Map<ContentId,Integer> values,ContentId id,int raw){var old=values.putIfAbsent(id,raw);if(old!=null&&old!=raw)throw new IllegalArgumentException("presentation semantic alias collision");}
    public static Inputs capture(ObsDataStore source,ContentId id,ContentId model){
        var a=new Aliases();var materials=new ArrayList<PresentationProgramDocument.Material>();for(var m:source.getMaterialOverrides()){float[] channels=new float[17];System.arraycopy(m.diffuse(),0,channels,0,4);System.arraycopy(m.ambient(),0,channels,4,4);System.arraycopy(m.specular(),0,channels,8,4);System.arraycopy(m.emissive(),0,channels,12,4);channels[16]=m.specularPower();materials.add(new PresentationProgramDocument.Material(m.index(),ModelRigDocument.words(channels),a.string("asset",m.texturePath())));}
        var stages=source.getMaterialTextureStages().stream().map(s->s.stream().map(v->a.string("asset",v)).toList()).toList();var aggregate=source.getResourceTable().stream().map(v->a.string("asset",v)).toList();var resources=new ArrayList<PresentationProgramDocument.Resource>();for(var r:source.getSourceResources().resources())resources.add(new PresentationProgramDocument.Resource("resource_"+r.index(),a.kind(r.type()),a.string("asset",r.path()),r.global()));
        var actions=new ArrayList<PresentationProgramDocument.Action>();int eventNumber=0;
        for(var entry:source.getAnimations().entrySet()){
            var action=entry.getValue();var actionId=a.string("action",entry.getKey());a.names.put(actionId,a.string("name",action.getAnimationName()));var local=new ArrayList<PresentationProgramDocument.LocalResource>();for(int i=0;i<action.getResourceTable().size();i++){var r=source.getSourceResource(action,i);local.add(new PresentationProgramDocument.LocalResource(a.string("asset",action.getResourceTable().get(i)),r==null?null:"resource_"+r.index()));}
            var groups=new ArrayList<PresentationProgramDocument.Group>();for(var group:action.getEvents().entrySet()){var events=new ArrayList<PresentationProgramDocument.Event>();for(var e:group.getValue()){
                String eventId="event_"+eventNumber++;a.reserved.put(eventId,e.reserved);float[] parameters={e.paramX,e.paramY,e.paramZ,e.paramW,e.extraFloats[0],e.extraFloats[1],e.extraFloats[2],e.extraFloats[3]};events.add(new PresentationProgramDocument.Event(eventId,e.resourceIndex,a.operation(e.rawEventType),a.optional("node",e.boneName),ModelRigDocument.words(parameters)));
            }groups.add(new PresentationProgramDocument.Group(group.getKey(),events));}
            actions.add(new PresentationProgramDocument.Action(actionId,a.optional("asset",action.getAnimationPath()),action.getFrameCount(),action.isGlobalScript(),local,groups));
        }
        var catalog=new ArrayList<PresentationProgramDocument.Selection>();for(var c:source.getCommonActions()){var controls=c.selfControls().stream().map(v->new PresentationProgramDocument.Control(v.frame(),v.ordinal(),a.operation(v.type()),ModelRigDocument.words(new float[]{v.value()}).getFirst())).toList();catalog.add(new PresentationProgramDocument.Selection(c.ordinal(),a.string("action",c.action()),a.optional("asset",c.filename()),controls));}
        var boundaries=new JsonArray();for(var b:source.getCommonEntryBoundaries()){var v=new JsonObject();v.addProperty("ordinal",b.ordinal());v.addProperty("action",a.string("action",b.action()).value());v.addProperty("declaredEnd",b.declaredEnd());v.addProperty("decodedEnd",b.decodedEnd());v.addProperty("globalSeek",b.globalSeek());boundaries.add(v);}
        var program=new PresentationProgramDocument(id,model,source.getMaterialCount(),materials,stages,aggregate,resources,actions,catalog,source.hasCompleteCommonActionTable());String api=identity(source);var binding=new JsonObject();binding.addProperty("format","source-presentation-binding");binding.addProperty("version",1);binding.addProperty("sourceApiSha256",api);
        var strings=new JsonArray();for(var e:a.strings.entrySet()){var v=new JsonObject();v.addProperty("id",e.getKey().value());var bytes=ByteBuffer.allocate(e.getValue().length()*2).order(ByteOrder.LITTLE_ENDIAN);for(int i=0;i<e.getValue().length();i++)bytes.putChar(e.getValue().charAt(i));v.addProperty("utf16",Base64.getEncoder().encodeToString(bytes.array()));strings.add(v);}binding.add("strings",strings);binding.add("operations",integers(a.operations));binding.add("kinds",integers(a.kinds));var names=new JsonArray();a.names.forEach((key,value)->{var v=new JsonObject();v.addProperty("id",key.value());v.addProperty("name",value.value());names.add(v);});binding.add("names",names);binding.add("reserved",new Gson().toJsonTree(a.reserved));binding.add("boundaries",boundaries);
        byte[] bytes=(new GsonBuilder().setPrettyPrinting().create().toJson(binding)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);var restored=materialize(program,bytes);if(!identity(restored).equals(api))throw new IllegalArgumentException("presentation conversion changed consuming APIs");return new Inputs(program,bytes,api);
    }
    public static ObsDataStore materialize(PresentationProgramDocument program,byte[] bytes){
        if(bytes.length>8*1024*1024)throw new IllegalArgumentException("presentation binding byte budget");
        return materializeParsed(program,JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
    }
    public static ObsDataStore materializeBinding(PresentationProgramDocument program,JsonObject binding){
        if(binding.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>8*1024*1024)
            throw new IllegalArgumentException("presentation binding byte budget");
        return materializeParsed(program,binding);
    }
    private static ObsDataStore materializeParsed(PresentationProgramDocument program,JsonObject b){
        fields(b,"format","version","sourceApiSha256","strings","operations","kinds","names","reserved","boundaries");
        if(!b.get("format").getAsString().equals("source-presentation-binding")||b.get("version").getAsBigDecimal().intValueExact()!=1)throw new IllegalArgumentException("presentation binding version");
        var strings=new LinkedHashMap<ContentId,String>();for(var item:b.getAsJsonArray("strings")){var v=item.getAsJsonObject();fields(v,"id","utf16");byte[] raw=Base64.getDecoder().decode(v.get("utf16").getAsString());if(raw.length%2!=0||raw.length>65536)throw new IllegalArgumentException("presentation alias width");var text=new StringBuilder();var data=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);while(data.hasRemaining())text.append(data.getChar());if(strings.putIfAbsent(new ContentId(v.get("id").getAsString()),text.toString())!=null)throw new IllegalArgumentException("duplicate presentation alias");}
        var operations=integers(b.getAsJsonArray("operations"));var kinds=integers(b.getAsJsonArray("kinds"));var names=new HashMap<ContentId,ContentId>();for(var item:b.getAsJsonArray("names")){var v=item.getAsJsonObject();fields(v,"id","name");if(names.putIfAbsent(new ContentId(v.get("id").getAsString()),new ContentId(v.get("name").getAsString()))!=null)throw new IllegalArgumentException("duplicate action name binding");}
        var materials=new ArrayList<ZoaMaterial>();for(var m:program.materials()){float[] v=ModelRigDocument.floats(m.channels());materials.add(new ZoaMaterial(m.slot(),Arrays.copyOfRange(v,0,4),Arrays.copyOfRange(v,4,8),Arrays.copyOfRange(v,8,12),Arrays.copyOfRange(v,12,16),v[16],text(strings,m.texture())));}
        var resources=new ArrayList<ObsResourceTable.Resource>();var resourceIndices=new HashMap<String,Integer>();for(var r:program.resources()){int i=resources.size();resourceIndices.put(r.id(),i);resources.add(new ObsResourceTable.Resource(i,required(kinds,r.kind()),text(strings,r.asset()),r.initializationReserved()));}
        var actions=new LinkedHashMap<String,ObsAnimationData>();var localBindings=new LinkedHashMap<String,List<Integer>>();var reserved=b.getAsJsonObject("reserved");
        for(var action:program.actions()){
            String key=text(strings,action.id()),name=text(strings,required(names,action.id()));if(action.initialization()!=name.equals("Global_Script"))throw new IllegalArgumentException("presentation initialization binding differs");var paths=action.resources().stream().map(v->text(strings,v.asset())).toList();var indices=action.resources().stream().map(v->v.binding()==null?-1:required(resourceIndices,v.binding())).toList();localBindings.put(name,indices);var events=new TreeMap<Integer,List<AnimEventDef>>();
            for(var group:action.groups()){var list=new ArrayList<AnimEventDef>();for(var e:group.events()){if(!reserved.has(e.id()))throw new IllegalArgumentException("event reserved binding absent");list.add(AnimEventDef.fromInputs(e.targetSlot(),required(operations,e.handler()),ModelRigDocument.floats(e.arguments()),reserved.get(e.id()).getAsBigDecimal().intValueExact(),text(strings,e.node())));}events.put(group.frame(),list);}
            actions.put(key,new ObsAnimationData(name,text(strings,action.animation()),action.frameCount(),events,paths));
        }
        var common=new ArrayList<ObsDataStore.CommonAction>();for(var c:program.catalog()){var controls=c.controls().stream().map(v->new ObsDataStore.RawSelfControl(v.frame(),v.ordinal(),required(operations,v.handler()),ModelRigDocument.floats(List.of(v.value()))[0])).toList();common.add(new ObsDataStore.CommonAction(c.ordinal(),text(strings,c.action()),text(strings,c.animation()),controls));}
        var boundaries=new ArrayList<ObsDataStore.CommonEntryBoundary>();for(var item:b.getAsJsonArray("boundaries")){var v=item.getAsJsonObject();fields(v,"ordinal","action","declaredEnd","decodedEnd","globalSeek");boundaries.add(new ObsDataStore.CommonEntryBoundary(v.get("ordinal").getAsBigDecimal().intValueExact(),text(strings,new ContentId(v.get("action").getAsString())),v.get("declaredEnd").getAsBigDecimal().intValueExact(),v.get("decodedEnd").getAsBigDecimal().intValueExact(),v.get("globalSeek").getAsBoolean()));}
        var result=ObsDataStore.fromInputs(program.aggregateResources().stream().map(v->text(strings,v)).toList(),actions,program.materialCount(),materials,program.materialStages().stream().map(s->s.stream().map(v->text(strings,v)).toList()).toList(),ObsResourceTable.fromInputs(resources,localBindings),common,program.catalogComplete(),boundaries);
        if(!identity(result).equals(b.get("sourceApiSha256").getAsString()))throw new IllegalArgumentException("presentation consuming API identity differs from converted certificate");return result;
    }
    public static String identity(ObsDataStore source){try{return SourceObsApiIdentity.fingerprint(source);}catch(Exception e){throw new IllegalStateException("presentation API identity failed",e);}}
    private static JsonArray integers(Map<ContentId,Integer> values){var out=new JsonArray();values.forEach((id,raw)->{var v=new JsonObject();v.addProperty("id",id.value());v.addProperty("raw",raw);out.add(v);});return out;}
    private static Map<ContentId,Integer> integers(JsonArray values){var result=new HashMap<ContentId,Integer>();for(var item:values){var v=item.getAsJsonObject();fields(v,"id","raw");if(result.putIfAbsent(new ContentId(v.get("id").getAsString()),v.get("raw").getAsBigDecimal().intValueExact())!=null)throw new IllegalArgumentException("duplicate presentation kind binding");}return result;}
    private static String text(Map<ContentId,String> values,ContentId id){return id==null?"":required(values,id);}
    private static <K,V> V required(Map<K,V> values,K key){var value=values.get(key);if(value==null)throw new IllegalArgumentException("presentation binding absent: "+key);return value;}
    private static void fields(JsonObject value,String...names){if(!value.keySet().equals(Set.of(names)))throw new IllegalArgumentException("presentation binding fields");}
}
