package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** The interchange codec, independent of any renderer or source-game parser. */
public final class ModelCodec {
    private ModelCodec() { }
    public static ModelDocument decode(byte[] bytes) {
        var root = parse(bytes);
        fields(root,"format","version","id","requiredFeatures","nodes","materials","meshes","sockets");
        if (!string(root.get("format")).equals("combat-model") || integer(root.get("version")) != 1)
            throw bad("unsupported model format/version");
        var features = array(root.get("requiredFeatures"));
        if (features.size() != 1 || !string(features.get(0)).equals("rigid_mesh")) throw bad("unsupported required model features");
        var nodes = new ArrayList<ModelDocument.Node>();
        for (var element : array(root.get("nodes"))) {
            var node = object(element); fields(node,"id","parent","localMatrix");
            nodes.add(new ModelDocument.Node(string(node.get("id")), nullableString(node.get("parent")), vector(node.get("localMatrix"),16)));
        }
        var materials = new ArrayList<ModelDocument.Material>();
        for (var element : array(root.get("materials"))) {
            var m = object(element); fields(m,"id","texture","color","emissive","alphaMode","alphaCutoff","doubleSided");
            String texture = nullableString(m.get("texture"));
            materials.add(new ModelDocument.Material(string(m.get("id")), texture == null ? null : new ContentId(texture),
                    vector(m.get("color"),4),vector(m.get("emissive"),3),string(m.get("alphaMode")),number(m.get("alphaCutoff")),bool(m.get("doubleSided"))));
        }
        var meshes = new ArrayList<ModelDocument.Mesh>();
        for (var element : array(root.get("meshes"))) {
            var mesh = object(element); fields(mesh,"id","node","material","vertices","indices");
            var vertices = new ArrayList<ModelDocument.Vertex>();
            for (var item : array(mesh.get("vertices"))) {
                var vertex = vector(item,8);
                vertices.add(new ModelDocument.Vertex(vertex.subList(0,3),vertex.subList(3,6),vertex.subList(6,8)));
            }
            var indices = new ArrayList<Integer>();
            for (var item : array(mesh.get("indices"))) indices.add(integer(item));
            meshes.add(new ModelDocument.Mesh(string(mesh.get("id")),string(mesh.get("node")),string(mesh.get("material")),vertices,indices));
        }
        var sockets = new ArrayList<ModelDocument.Socket>();
        for (var element : array(root.get("sockets"))) {
            var socket = object(element); fields(socket,"id","node","localMatrix");
            sockets.add(new ModelDocument.Socket(string(socket.get("id")),string(socket.get("node")),vector(socket.get("localMatrix"),16)));
        }
        return new ModelDocument(new ContentId(string(root.get("id"))),nodes,materials,meshes,sockets);
    }
    public static byte[] encode(ModelDocument model) {
        var root = new JsonObject(); root.addProperty("format","combat-model"); root.addProperty("version",1);
        root.addProperty("id",model.id().value()); root.add("requiredFeatures",arrayOf(List.of("rigid_mesh")));
        var nodes = new JsonArray();
        for (var n : model.nodes()) {
            var row = new JsonObject(); row.addProperty("id",n.id()); row.addProperty("parent",n.parent());
            row.add("localMatrix",arrayOf(n.localMatrix())); nodes.add(row);
        }
        root.add("nodes",nodes);
        var materials = new JsonArray();
        for (var m : model.materials()) {
            var row = new JsonObject(); row.addProperty("id",m.id()); row.addProperty("texture",m.texture() == null ? null : m.texture().value());
            row.add("color",arrayOf(m.color())); row.add("emissive",arrayOf(m.emissive())); row.addProperty("alphaMode",m.alphaMode());
            row.addProperty("alphaCutoff",m.alphaCutoff()); row.addProperty("doubleSided",m.doubleSided()); materials.add(row);
        }
        root.add("materials",materials);
        var meshes = new JsonArray();
        for (var m : model.meshes()) {
            var row = new JsonObject(); row.addProperty("id",m.id()); row.addProperty("node",m.node()); row.addProperty("material",m.material());
            var vertices = new JsonArray();
            for (var v : m.vertices()) {
                var data = new ArrayList<Float>(v.position()); data.addAll(v.normal()); data.addAll(v.uv()); vertices.add(arrayOf(data));
            }
            row.add("vertices",vertices); row.add("indices",arrayOf(m.indices())); meshes.add(row);
        }
        root.add("meshes",meshes);
        var sockets = new JsonArray();
        for (var s : model.sockets()) {
            var row = new JsonObject(); row.addProperty("id",s.id()); row.addProperty("node",s.node()); row.add("localMatrix",arrayOf(s.localMatrix())); sockets.add(row);
        }
        root.add("sockets",sockets);
        return ProtocolJson.encode(root);
    }
    private static String nullableString(JsonElement value) { return value.isJsonNull() ? null : string(value); }
    private static JsonArray arrayOf(List<?> values) {
        var array = new JsonArray();
        for (var value : values) {
            if (value instanceof Number number) array.add(number);
            else if (value instanceof String string) array.add(string);
            else throw bad("unsupported vector component");
        }
        return array;
    }
}
