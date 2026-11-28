package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit immutable static pose; no implied default, time, TRS decomposition or gameplay. */
public record PoseDocument(ContentId id,ContentId model,String space,List<NodePose> nodes) {
    public PoseDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(model);nodes=List.copyOf(nodes);
        if(!Set.of("local","model").contains(space)||nodes.isEmpty()||nodes.size()>4096)throw bad("pose space/node bounds");
        var names=new HashSet<String>();for(var node:nodes)if(!names.add(node.node()))throw bad("duplicate posed node");
    }
    public record NodePose(String node,List<Float> matrix){
        public NodePose{ModelDocument.name(node);matrix=ModelDocument.matrix(matrix);}
    }
    public void bind(ModelDocument document){
        if(!model.equals(document.id())||nodes.size()!=document.nodes().size())throw bad("pose/model identity or complete node count differs");
        var names=new HashSet<String>();document.nodes().forEach(n->names.add(n.id()));
        for(var node:nodes)if(!names.contains(node.node()))throw bad("posed node absent: "+node.node());
    }
    public static PoseDocument decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","id","model","space","nodes");
        if(!string(root.get("format")).equals("combat-pose")||integer(root.get("version"))!=1)throw bad("unsupported pose format/version");
        var nodes=new ArrayList<NodePose>();
        for(var element:array(root.get("nodes"))){var row=object(element);fields(row,"node","matrix");nodes.add(new NodePose(string(row.get("node")),vector(row.get("matrix"),16)));}
        return new PoseDocument(new ContentId(string(root.get("id"))),new ContentId(string(root.get("model"))),string(root.get("space")),nodes);
    }
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-pose");root.addProperty("version",1);
        root.addProperty("id",id.value());root.addProperty("model",model.value());root.addProperty("space",space);var rows=new JsonArray();
        for(var node:nodes){var row=new JsonObject();row.addProperty("node",node.node());var values=new JsonArray();node.matrix().forEach(values::add);row.add("matrix",values);rows.add(row);}
        root.add("nodes",rows);return ProtocolJson.encode(root);
    }
}
