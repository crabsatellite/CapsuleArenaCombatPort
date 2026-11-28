package dev.combatcontent.protocol;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssemblyProtocolTest {
    @Test void originalFileAndExplicitByteTransportProduceTheSameFullyLinkedAssembly()throws Exception {
        Path path=Path.of("examples/workshop");var folder=FolderPack.load(path);var members=new HashMap<String,byte[]>();
        for(var entry:folder.manifest().entries())members.put(entry.path(),Files.readAllBytes(path.resolve(entry.path())));
        var memory=FolderPack.load(Files.readAllBytes(path.resolve("pack.json")),members);assertEquals(folder,memory);
        var assembly=folder.assemblies().get(new ContentId("example:workshop_scout"));assertEquals(assembly,AssemblyDocument.decode(assembly.encode()));
        assertEquals(2,assembly.weapons().size());members.values().iterator().next()[0]=0;assertEquals(assembly,memory.assemblies().get(assembly.id()));
        assertThrows(java.io.IOException.class,()->FolderPack.load(Files.readAllBytes(path.resolve("pack.json")),members));
    }
    @Test void layeredLocalTracksResolveOneHierarchyAndOneSocketPose()throws Exception {
        var pack=FolderPack.load(Path.of("examples/workshop"));var model=pack.models().get(new ContentId("example:workshop_robot"));
        var walk=pack.animations().get(new ContentId("example:workshop_walk"));var shot=pack.animations().get(new ContentId("example:workshop_shoot"));
        Set<String> nodes=new HashSet<>();model.nodes().forEach(n->nodes.add(n.id()));var pure=PoseSampler.sample(model,walk,5);
        var combined=PoseSampler.sampleLayers(model,List.of(new PoseSampler.Layer(walk,5,nodes),new PoseSampler.Layer(shot,2,Set.of("right_arm"))));
        assertEquals(pure.nodes().get("left_leg"),combined.nodes().get("left_leg"));assertNotEquals(pure.nodes().get("right_arm"),combined.nodes().get("right_arm"));
        var socket=model.sockets().stream().filter(s->s.id().equals("gun_muzzle")).findFirst().orElseThrow();
        assertEquals(PoseSampler.multiply(combined.nodes().get(socket.node()),socket.localMatrix()),combined.sockets().get(socket.id()));
    }
}
