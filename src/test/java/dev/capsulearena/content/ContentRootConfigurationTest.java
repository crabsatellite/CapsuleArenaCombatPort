package dev.capsulearena.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContentRootConfigurationTest {
    @TempDir Path gameDirectory;

    @Test void usesStandardRootWhenNoSelectionIsInstalled() throws Exception {
        assertEquals("", ContentPacks.localRootConfiguration(gameDirectory));
        Path standard = Files.createDirectories(gameDirectory.resolve(ContentPacks.DEFAULT_FOLDER));
        assertEquals(List.of(standard.toRealPath()),
                ContentPacks.roots(ContentPacks.localRootConfiguration(gameDirectory)));
    }

    @Test void selectsRelativeAndAbsoluteRootsInFileOrder() throws Exception {
        Path first = Files.createDirectory(gameDirectory.resolve("first collection"));
        Path second = Files.createDirectory(gameDirectory.resolve("second"));
        Path configuration = gameDirectory.resolve(ContentPacks.ROOT_LIST);
        Files.createDirectories(configuration.getParent());
        Files.write(configuration, List.of("first collection", "", second.toString()));
        assertEquals(List.of(first.toRealPath(), second.toRealPath()),
                ContentPacks.roots(ContentPacks.localRootConfiguration(gameDirectory)));
    }

    @Test void refusesEmptyOrAmbiguousSelectionEvenWithAStandardRoot() throws Exception {
        Files.createDirectories(gameDirectory.resolve(ContentPacks.DEFAULT_FOLDER));
        Path configuration = gameDirectory.resolve(ContentPacks.ROOT_LIST);
        Files.writeString(configuration, "\n");
        assertThrows(IllegalStateException.class, () -> ContentPacks.localRootConfiguration(gameDirectory));
        Files.writeString(configuration, "first" + File.pathSeparator + "second\n");
        assertThrows(IllegalStateException.class, () -> ContentPacks.localRootConfiguration(gameDirectory));
    }
}
