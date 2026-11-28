package dev.capsulearena.tools.convert;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlayPackExporterTest {
    @TempDir Path temporary;

    @Test void publishesOneCollectionAfterAllExportersRun() throws Exception {
        Path source = fixture();
        Path output = temporary.resolve("candidate");
        var log = new ByteArrayOutputStream();
        assertEquals(0, export(source, output, log));
        for (String report : List.of("export-report.json", "clips-export-report.json",
                "models-export-report.json", "resources-export-report.json")) {
            assertTrue(Files.isRegularFile(output.resolve(report)), report);
        }
        assertEquals(-1, Files.mismatch(source.resolve("content-identity.json"), output.resolve("content-identity.json")));
        Path resource = Path.of(UnitPackExporter.TABLE_ROOT, "description.txt");
        assertEquals(-1, Files.mismatch(source.resolve(resource), output.resolve("resources").resolve(resource)));
        assertEquals(0, CheckInstalledPacks.run(new String[]{output.toString(), output.toString()}, new PrintStream(log)));
        assertOnlySourceAnd("candidate");
    }

    @Test void leavesNoPartialPublicationWhenALaterStageFails() throws Exception {
        Path source = fixture();
        Path output = temporary.resolve("candidate");
        Files.delete(source.resolve(ClipPackExporter.CLIP_ROOT));
        assertThrows(IOException.class, () -> export(source, output, new ByteArrayOutputStream()));
        assertOnlySourceAnd();
    }

    @Test void preservesAnExistingOutput() throws Exception {
        Path source = fixture();
        Path output = Files.createDirectory(temporary.resolve("candidate"));
        Path existing = output.resolve("existing.txt");
        Files.writeString(existing, "keep");
        assertThrows(IOException.class, () -> export(source, output, new ByteArrayOutputStream()));
        assertEquals("keep", Files.readString(existing));
        assertOnlySourceAnd("candidate");
    }

    @Test void refusesPublicationWhenAnExporterReportsAnUnconvertedModel() throws Exception {
        Path source = fixture();
        Path models = Files.createDirectory(source.resolve(UnitPackExporter.TABLE_ROOT).resolve("models"));
        Files.write(models.resolve("broken.mod"), new byte[]{0});
        var failure = assertThrows(IOException.class,
                () -> export(source, temporary.resolve("candidate"), new ByteArrayOutputStream()));
        assertTrue(failure.getMessage().contains("models/broken.mod"));
        assertOnlySourceAnd();
    }

    @Test void writesResourceMetadataForAProtocolOnlySource() throws Exception {
        Path source = fixture();
        Files.delete(source.resolve(UnitPackExporter.TABLE_ROOT).resolve("description.txt"));
        Path output = temporary.resolve("candidate");
        assertEquals(0, export(source, output, new ByteArrayOutputStream()));
        assertTrue(Files.isRegularFile(output.resolve("resources/pack.mcmeta")));
    }

    @Test void preservesSharedAssetsAndDataOutsideTheEngineNamespace() throws Exception {
        Path source = fixture();
        Path foreignIcon = Path.of("assets", "additional_content", "textures", "weapon-icon.png");
        Path hostData = Path.of("data", "additional_content", "recipe", "test.json");
        for (Path file : List.of(foreignIcon, hostData)) {
            Path original = source.resolve(file);
            Files.createDirectories(original.getParent());
            Files.write(original, new byte[]{3, 7, 42});
        }
        Path output = temporary.resolve("candidate");
        assertEquals(0, export(source, output, new ByteArrayOutputStream()));
        for (Path file : List.of(foreignIcon, hostData)) {
            assertEquals(-1, Files.mismatch(source.resolve(file), output.resolve("resources").resolve(file)));
        }
    }

    private Path fixture() throws IOException {
        Path source = Files.createDirectory(temporary.resolve("source"));
        Files.copy(Path.of(System.getProperty(ToolContentIdentity.PROPERTY)), source.resolve("content-identity.json"));
        Files.createDirectories(source.resolve(ClipPackExporter.CLIP_ROOT));
        Path engine = source.resolve(UnitPackExporter.TABLE_ROOT);
        Files.createDirectories(engine.resolve("runtime"));
        Files.createDirectories(engine.resolve("units"));
        Files.writeString(engine.resolve("units/42.json"), "{\"name\":\"Original test actor\"}");
        Files.writeString(engine.resolve("description.txt"), "original test resource");
        return source;
    }

    private static int export(Path source, Path output, ByteArrayOutputStream log) throws IOException {
        return ModelConverterCli.run(new String[]{"--play-packs", source.toString(), output.toString(), "CC0-1.0"},
                new PrintStream(log));
    }

    private void assertOnlySourceAnd(String... names) throws IOException {
        var expected = new ArrayList<>(List.of(names));
        expected.add("source");
        expected.sort(String::compareTo);
        try (var children = Files.list(temporary)) {
            assertEquals(expected, children.map(path -> path.getFileName().toString()).sorted().toList());
        }
    }
}
