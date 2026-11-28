package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** Public sample boundary: original/private namespaces never enter the neutral pack. */
class PublicBoundaryTest {
    @Test void workshopPackUsesOnlyNeutralExampleIdentitiesAndNames() throws Exception {
        Path root=Path.of("examples/workshop");
        var manifest=PackManifest.decode(Files.readAllBytes(root.resolve("pack.json")));
        assertFalse(manifest.entries().isEmpty());
        for(var entry:manifest.entries()){
            assertTrue(entry.id().value().startsWith("example:"),"public sample identity leaked: "+entry.id());
            var text=new String(Files.readAllBytes(root.resolve(entry.path())),StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT);
            assertFalse(containsPrivateName(text),"public sample source name leaked: "+entry.path());
        }
    }

    /** SHA-256 of the private source names a public sample must not contain (4 and 6 characters, lower case);
     * the names themselves stay out of the public source. */
    private static final java.util.Map<Integer,java.util.Set<String>> PRIVATE_NAMES=java.util.Map.of(
            4,java.util.Set.of("e5e0e53997a3049a20db7450f186c99f011a3b9a12c05b3eee491223a37eaaf6"),
            6,java.util.Set.of("bcc070fa512eb7da7307b5dc52af4dc8bad1a3ca27bcdcdaffc953acf618857a"));

    private static boolean containsPrivateName(String text) throws Exception {
        var digest=java.security.MessageDigest.getInstance("SHA-256");
        for(var entry:PRIVATE_NAMES.entrySet())
            for(int i=0;i+entry.getKey()<=text.length();i++){
                var hash=java.util.HexFormat.of().formatHex(digest.digest(text.substring(i,i+entry.getKey()).getBytes(StandardCharsets.UTF_8)));
                if(entry.getValue().contains(hash))return true;
            }
        return false;
    }
}
