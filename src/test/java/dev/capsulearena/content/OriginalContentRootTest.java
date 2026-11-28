package dev.capsulearena.content;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The folder input of step 3b: pack layout required, exact bytes, missing is null, no escapes. */
class OriginalContentRootTest {
    @TempDir Path folder;

    @Test void aFolderWithoutPackMetadataIsRefused() {
        assertNull(OriginalContentRoot.resolve(""));
        assertThrows(IllegalStateException.class, () -> OriginalContentRoot.resolve(folder.toString()));
        assertThrows(IllegalStateException.class, () -> OriginalContentRoot.resolve(folder.resolve("absent").toString()));
    }

    @Test void readsExactBytesAndKeepsTheMissingFileDisposition() throws IOException {
        Files.writeString(folder.resolve("pack.mcmeta"), "{}");
        Path root = OriginalContentRoot.resolve(folder.toString());
        Path file = folder.resolve(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json"));
        Files.createDirectories(file.getParent());
        byte[] bytes = {0, 1, 2, (byte) 0xff, '\r', '\n'};
        Files.write(file, bytes);
        try (var input = OriginalContentRoot.open(root, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json"))) {
            assertArrayEquals(bytes, input.readAllBytes());
        }
        assertNull(OriginalContentRoot.open(root, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10002.json")));
        assertNull(OriginalContentRoot.open(root, ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")));
    }

    @Test void pathsOutsideTheRootAreRefused() throws IOException {
        Files.writeString(folder.resolve("pack.mcmeta"), "{}");
        Path root = OriginalContentRoot.resolve(folder.toString());
        assertThrows(IOException.class, () -> OriginalContentRoot.open(root, "../outside.json"));
    }
}
