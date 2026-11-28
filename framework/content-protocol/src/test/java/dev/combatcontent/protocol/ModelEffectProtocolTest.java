package dev.combatcontent.protocol;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelEffectProtocolTest {
    private final Path folder=Path.of("examples/workshop");
    private FolderPack replace(String name,byte[] bytes)throws Exception{
        var source=PackInput.directory(folder);var entries=source.manifest().entries().stream().map(e->e.path().equals(name)?new PackManifest.Entry(e.id(),e.kind(),e.path(),FolderPack.sha256(bytes)):e).toList();
        return PackInput.of(new PackManifest(source.manifest().id(),source.manifest().license(),entries),(e,limit)->e.path().equals(name)?bytes:source.read(e)).load();
    }
    @Test void externalEffectsBindCanonicalRoundtripAndOnlyFeedbackAssemblyUsesV5()throws Exception{
        var pack=FolderPack.load(folder);assertTrue(pack.effects().keySet().containsAll(Set.of(new ContentId("example:workshop_release_pulse"),new ContentId("example:workshop_impact_pulse"))));var copy=PackInput.canonical(pack).load();assertEquals(pack.effects(),copy.effects());
        for(var effect:pack.effects().values())assertArrayEquals(effect.encode(),ModelEffectDocument.decode(effect.encode()).encode());
        assertNotNull(pack.effects().get(new ContentId("example:workshop_impact_pulse")).particle());assertEquals(12,pack.effects().get(new ContentId("example:workshop_impact_pulse")).particle().count());assertEquals("example:workshop_surface_atlas",pack.effects().get(new ContentId("example:workshop_impact_pulse")).particle().texture().value());assertEquals("primary.muzzle",pack.effects().get(new ContentId("example:workshop_impact_pulse")).attachment());assertEquals(3,JsonParser.parseString(new String(pack.effects().get(new ContentId("example:workshop_impact_pulse")).encode())).getAsJsonObject().get("version").getAsInt());
        for(var entry:pack.assemblies().entrySet()){
            var bytes=entry.getValue().encode();var json=JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();assertEquals(entry.getValue().weapons().stream().anyMatch(w->w.feedback()!=null),json.get("version").getAsInt()==5);
            assertArrayEquals(bytes,AssemblyDocument.decode(bytes).encode());
        }
        var repeated=new WeaponFeedback(List.of(new ContentId("example:workshop_release_pulse"),new ContentId("example:workshop_release_pulse")),List.of());assertEquals(2,repeated.release().size());
    }
    @Test void unsupportedOrUnboundEffectsRefuseBeforePackPublication()throws Exception{
        byte[] original=Files.readAllBytes(folder.resolve("release.ceffect.json"));var json=JsonParser.parseString(new String(original,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();json.addProperty("particleScript","guess");assertThrows(IllegalArgumentException.class,()->replace("release.ceffect.json",json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        json.remove("particleScript");json.addProperty("presentation","example:absent");assertThrows(IllegalArgumentException.class,()->replace("release.ceffect.json",json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->new ModelEffectDocument(new ContentId("example:a"),new ContentId("example:b"),"pulse",.05,0,ModelDocument.IDENTITY));
        var assembly=JsonParser.parseString(Files.readString(folder.resolve("feedback.cassembly.json"))).getAsJsonObject();assembly.getAsJsonArray("weapons").get(0).getAsJsonObject().getAsJsonObject("feedback").getAsJsonArray("release").set(0,new JsonPrimitive("example:absent"));
        assertThrows(IllegalArgumentException.class,()->replace("feedback.cassembly.json",assembly.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
