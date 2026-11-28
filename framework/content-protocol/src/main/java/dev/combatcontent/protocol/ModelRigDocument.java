package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Ordered model references. Raw binary32 words are stored data, not an implicit pose evaluation. */
public record ModelRigDocument(ContentId id,ContentId model,List<Node> nodes) {
    public record Node(String id,String parent,List<String> localReference,List<String> modelReference,
                       List<String> inverseBindReference,List<String> scaleReference,
                       List<String> rotationReference,List<String> translationReference) {
        public Node {
            ModelDocument.name(id);if(parent!=null)ModelDocument.name(parent);
            localReference=raw(localReference,16);modelReference=raw(modelReference,16);inverseBindReference=raw(inverseBindReference,16);
            scaleReference=raw(scaleReference,3);rotationReference=raw(rotationReference,4);translationReference=raw(translationReference,3);
        }
    }
    public ModelRigDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(model);nodes=List.copyOf(nodes);if(nodes.size()>4096)throw bad("model rig node budget");
        var indexed=new LinkedHashMap<String,Node>();for(var n:nodes)if(indexed.putIfAbsent(n.id(),n)!=null)throw bad("duplicate model rig node");
        for(var n:nodes)if(n.parent()!=null&&!indexed.containsKey(n.parent()))throw bad("model rig parent absent");
        var done=new HashSet<String>();for(var n:nodes){var path=new HashSet<String>();String at=n.id();while(at!=null&&!done.contains(at)){if(!path.add(at))throw bad("cyclic model rig parent");at=indexed.get(at).parent();}done.addAll(path);}
    }
    private static List<String> raw(List<String> values,int width){
        values=List.copyOf(values);if(values.size()!=width||values.stream().anyMatch(v->v==null||!ProtocolPatterns.HEX_WORD.matcher(v).matches()))throw bad("exact binary32 hex words required: "+width);return values;
    }
    public static List<String> words(float[] values){var result=new ArrayList<String>(values.length);for(float v:values)result.add(HexFormat.of().toHexDigits(Float.floatToRawIntBits(v)));return List.copyOf(result);}
    public static float[] floats(List<String> values){
        raw(values,values.size());var result=new float[values.size()];for(int i=0;i<result.length;i++)result[i]=Float.intBitsToFloat(Integer.parseUnsignedInt(values.get(i),16));return result;
    }
    /** Optional neutral geometry binding. Stored model/inverse references are not recomputed. */
    public void bind(ModelDocument geometry){
        if(!model.equals(geometry.id())||nodes.size()!=geometry.nodes().size())throw bad("model rig geometry identity/node domain differs");
        var byId=new HashMap<String,ModelDocument.Node>();geometry.nodes().forEach(n->byId.put(n.id(),n));
        for(var n:nodes){var g=byId.get(n.id());if(g==null||!Objects.equals(n.parent(),g.parent()))throw bad("model rig geometry hierarchy differs");float[] local=new float[16];for(int i=0;i<16;i++)local[i]=g.localMatrix().get(i);if(!words(local).equals(n.localReference()))throw bad("model rig local geometry reference differs");}
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-model-rig");root.addProperty("version",1);root.addProperty("id",id.value());root.addProperty("model",model.value());
        root.addProperty("evaluation","declared_order");root.addProperty("initialization","stored_model_reference");root.add("nodes",new GsonBuilder().serializeNulls().create().toJsonTree(nodes));return ProtocolJson.encode(root);
    }
    public static ModelRigDocument decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","id","model","evaluation","initialization","nodes");
        if(!string(root.get("format")).equals("combat-model-rig")||integer(root.get("version"))!=1||!string(root.get("evaluation")).equals("declared_order")||!string(root.get("initialization")).equals("stored_model_reference"))throw bad("model rig format/profile");
        var rows=array(root.get("nodes"));if(rows.size()>4096)throw bad("model rig node budget");var nodes=new ArrayList<Node>();for(var item:rows){var n=object(item);fields(n,"id","parent","localReference","modelReference","inverseBindReference","scaleReference","rotationReference","translationReference");
            nodes.add(new Node(string(n.get("id")),n.get("parent").isJsonNull()?null:string(n.get("parent")),words(n.get("localReference"),16),words(n.get("modelReference"),16),words(n.get("inverseBindReference"),16),words(n.get("scaleReference"),3),words(n.get("rotationReference"),4),words(n.get("translationReference"),3)));}
        return new ModelRigDocument(new ContentId(string(root.get("id"))),new ContentId(string(root.get("model"))),nodes);
    }
    private static List<String> words(JsonElement value,int width){var rows=array(value);if(rows.size()!=width)throw bad("model rig reference width");var result=new ArrayList<String>(width);for(var word:rows)result.add(string(word));return result;}
}
