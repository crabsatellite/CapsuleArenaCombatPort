package dev.combatcontent.protocol;

import java.util.*;

/** Version-one rigid-model contract. No original-format flags or gameplay state. */
public record ModelDocument(ContentId id, List<Node> nodes, List<Material> materials,
                            List<Mesh> meshes, List<Socket> sockets) {
    public static final List<Float> IDENTITY = List.of(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0f,1f);
    public ModelDocument {
        Objects.requireNonNull(id);
        nodes = List.copyOf(nodes); materials = List.copyOf(materials);
        meshes = List.copyOf(meshes); sockets = List.copyOf(sockets);
        if (nodes.isEmpty() || nodes.size() > 4096 || materials.isEmpty() || materials.size() > 4096
                || meshes.isEmpty() || meshes.size() > 4096 || sockets.size() > 4096)
            throw ProtocolJson.bad("model collection bounds");
        var parents = new HashMap<String,String>();
        for (var node : nodes) {
            if (parents.containsKey(node.id())) throw ProtocolJson.bad("duplicate node: " + node.id());
            parents.put(node.id(), node.parent());
        }
        // Iterative walk: no stack recursion for adversarial deep hierarchies.
        var complete = new HashSet<String>();
        for (var node : nodes) {
            var chain = new HashSet<String>(); String at = node.id();
            while (at != null && !complete.contains(at)) {
                if (!parents.containsKey(at)) throw ProtocolJson.bad("unknown parent: " + at);
                if (!chain.add(at)) throw ProtocolJson.bad("node hierarchy cycle");
                at = parents.get(at);
            }
            complete.addAll(chain);
        }
        var materialIds = new HashSet<String>();
        for (var material : materials) if (!materialIds.add(material.id())) throw ProtocolJson.bad("duplicate material");
        var meshIds = new HashSet<String>(); int totalVertices = 0;
        for (var mesh : meshes) {
            if (!meshIds.add(mesh.id()) || !parents.containsKey(mesh.node()) || !materialIds.contains(mesh.material()))
                throw ProtocolJson.bad("mesh identity/node/material binding");
            totalVertices += mesh.vertices().size();
            if (totalVertices > 100_000) throw ProtocolJson.bad("model vertex budget");
        }
        var socketIds = new HashSet<String>();
        for (var socket : sockets) if (!socketIds.add(socket.id()) || !parents.containsKey(socket.node()))
            throw ProtocolJson.bad("socket identity/node binding");
    }
    public record Node(String id, String parent, List<Float> localMatrix) {
        public Node { name(id); if (parent != null) name(parent); localMatrix = matrix(localMatrix); }
    }
    public record Material(String id, ContentId texture, List<Float> color, List<Float> emissive,
                           String alphaMode, float alphaCutoff, boolean doubleSided) {
        public Material {
            name(id); color = components(color,4); emissive = components(emissive,3);
            if (!Set.of("opaque","mask","blend","additive").contains(alphaMode)) throw ProtocolJson.bad("unknown alpha mode");
            for (float component : color) if (component < 0 || component > 1) throw ProtocolJson.bad("color outside [0,1]");
            for (float component : emissive) if (component < 0) throw ProtocolJson.bad("negative emissive");
            if (!Float.isFinite(alphaCutoff) || alphaCutoff < 0 || alphaCutoff > 1) throw ProtocolJson.bad("alpha cutoff");
        }
    }
    /** Position XYZ, unit normal XYZ and UV. Expanded vertices allow UV seams. */
    public record Vertex(List<Float> position, List<Float> normal, List<Float> uv) {
        public Vertex {
            position = components(position,3); normal = components(normal,3); uv = components(uv,2);
            double length = 0; for (float n : normal) length += (double)n*n;
            if (Math.abs(length - 1) > .001) throw ProtocolJson.bad("unit normal required");
        }
    }
    public record Mesh(String id, String node, String material, List<Vertex> vertices, List<Integer> indices) {
        public Mesh {
            name(id); name(node); name(material);
            vertices = List.copyOf(vertices); indices = List.copyOf(indices);
            if (vertices.isEmpty() || vertices.size() > 100_000 || indices.isEmpty()
                    || indices.size() > 300_000 || indices.size() % 3 != 0) throw ProtocolJson.bad("triangle geometry bounds");
            for (int index : indices) if (index < 0 || index >= vertices.size()) throw ProtocolJson.bad("vertex index outside mesh");
        }
    }
    public record Socket(String id, String node, List<Float> localMatrix) {
        public Socket { name(id); name(node); localMatrix = matrix(localMatrix); }
    }
    static void name(String name) {
        if (name == null || !ProtocolPatterns.LOCAL_NAME.matcher(name).matches()) throw ProtocolJson.bad("local name required");
    }
    static List<Float> components(List<Float> values, int width) {
        var copy = List.copyOf(values);
        if (copy.size() != width || copy.stream().anyMatch(v -> !Float.isFinite(v))) throw ProtocolJson.bad("finite vector width " + width);
        return copy;
    }
    /** Finite affine data may describe a collapsed animated pose; bind matrices remain invertible. */
    static List<Float> affine(List<Float> values) {
        var m = components(values,16);
        if (m.get(3) != 0 || m.get(7) != 0 || m.get(11) != 0 || m.get(15) != 1)
            throw ProtocolJson.bad("affine column-major matrix required");
        return m;
    }
    static double determinant(List<Float> m) {
        return (double)m.get(0)*(m.get(5)*(double)m.get(10)-m.get(9)*(double)m.get(6))
                -(double)m.get(4)*(m.get(1)*(double)m.get(10)-m.get(9)*(double)m.get(2))
                +(double)m.get(8)*(m.get(1)*(double)m.get(6)-m.get(5)*(double)m.get(2));
    }
    static List<Float> matrix(List<Float> values) {
        var m = affine(values);
        double determinant = determinant(m);
        if (determinant == 0 || !Double.isFinite(determinant)) throw ProtocolJson.bad("singular transform");
        return m;
    }
}
