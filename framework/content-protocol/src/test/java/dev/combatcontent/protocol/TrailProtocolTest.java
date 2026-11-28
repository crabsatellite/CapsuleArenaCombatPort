package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TrailProtocolTest {
    @Test void fixtureClosesThroughCanonicalTransportAndKeepsOldAssemblyVersions()throws Exception{
        var p=FolderPack.load(Path.of("examples/workshop"));assertEquals(p,PackInput.canonical(p).load());
        var a=p.assemblies().get(new ContentId("example:workshop_swordtrail"));assertEquals(a,AssemblyDocument.decode(a.encode()));assertTrue(new String(a.encode()).contains("\"version\": 7"));
        var t=p.trails().get(a.weapons().get(1).trails().getFirst().trail());assertEquals(t,TrailDocument.decode(t.encode()));assertEquals(0xffee88ff,t.centerColor());
        assertEquals(AssemblyDocument.decode(Files.readAllBytes(Path.of("examples/workshop/scout.cassembly.json"))),p.assemblies().get(new ContentId("example:workshop_scout")));
        assertTrue(new String(p.assemblies().get(new ContentId("example:workshop_scout")).encode()).contains("\"version\": 1"));
        var oldWeapon=p.assemblies().get(new ContentId("example:workshop_scout")).weapons().getFirst();assertNull(oldWeapon.trails());assertTrue(oldWeapon.trailBindings().isEmpty());assertFalse(new com.google.gson.Gson().toJsonTree(oldWeapon).getAsJsonObject().has("trails"),"absent optional metadata must preserve old delivery JSON");
        assertThrows(IllegalArgumentException.class,()->t.bind(Map.of())); // fixture declares its own texture
        var b=a.weapons().get(1).trails().getFirst();assertThrows(IllegalArgumentException.class,()->new TrailBinding(b.id(),b.trail(),b.socket(),b.center(),b.center(),b.playSignal(),b.stopSignal(),b.exitPolicy()));
        assertThrows(IllegalArgumentException.class,()->new TrailBinding(b.id(),b.trail(),b.socket(),b.center(),b.edge(),b.playSignal(),b.playSignal(),b.exitPolicy()));
    }
}
