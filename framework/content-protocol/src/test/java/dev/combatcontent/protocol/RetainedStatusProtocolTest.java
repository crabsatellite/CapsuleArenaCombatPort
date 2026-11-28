package dev.combatcontent.protocol;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetainedStatusProtocolTest {
    @Test void v4RequiresDeclaredClockAndRetainsLegacyV3Bytes()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));var retained=pack.assemblies().get(new ContentId("example:workshop_retained"));assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/retained.cassembly.json")),retained.encode());assertEquals(retained,AssemblyDocument.decode(retained.encode()));assertEquals(new StatusLifetime("host_steps32",18),retained.combat().reactions().get("tumble").retention());
        var old=pack.assemblies().get(new ContentId("example:workshop_reactive"));assertArrayEquals(Files.readAllBytes(Path.of("examples/workshop/reactive.cassembly.json")),old.encode());
        String text=new String(retained.encode(),StandardCharsets.UTF_8);assertThrows(IllegalArgumentException.class,()->AssemblyDocument.decode(text.replace("host_steps32","guessed_clock").getBytes(StandardCharsets.UTF_8)));assertThrows(IllegalArgumentException.class,()->new StatusLifetime("explicit",1));
    }
}
