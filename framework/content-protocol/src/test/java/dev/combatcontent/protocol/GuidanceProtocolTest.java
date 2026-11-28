package dev.combatcontent.protocol;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuidanceProtocolTest {
    @Test void guidedAssemblyRequiresExplicitParametersAndOldV1EncodingStaysExact()throws Exception{
        var source=FolderPack.load(Path.of("examples/workshop"));var plain=source.assemblies().get(new ContentId("example:workshop_scout"));assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/scout.cassembly.json")),plain.encode());
        var guided=source.assemblies().get(new ContentId("example:workshop_guided"));assertNotNull(guided);assertEquals(guided,AssemblyDocument.decode(guided.encode()));assertEquals(3,guided.weapons().getFirst().guidance().substeps());
        String json=new String(guided.encode(),java.nio.charset.StandardCharsets.UTF_8);assertThrows(IllegalArgumentException.class,()->AssemblyDocument.decode(json.replace("nearest_visible_living","unknown_target").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->new Guidance.Release("keep_range",1));assertThrows(IllegalArgumentException.class,()->new Guidance.Geometry(1e-12,-1,.9));
    }
}
