package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrictionModelSpaceTerrainContractTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path SOURCE = ROOT.resolve(
            "src/main/java/dev/capsulearena/movement/FrictionModel.java");
    private static final Path FLAGS = ROOT.resolve(
            "src/main/java/dev/capsulearena/movement/SourceTerrainFlags.java");

    @Test
    void spaceTerrainDrivesRaw400WithoutInventingLowByte80Friction() throws IOException {
        String source = Files.readString(SOURCE);
        String flags = Files.readString(FLAGS);

        assertFalse(source.contains("TO" + "DO:"), "FrictionModel should not leave space terrain as pending text");
        assertTrue(flags.contains("FLIGHT = 0x0400"), "missing current TRN flight flag");
        assertTrue(flags.contains("prefix + \"_terrain\""), "missing block-tag adapter");
        assertTrue(flags.contains("dimensionTypeRegistration().is(types)"),
                "dimension type tags must route to raw terrain flags");
        assertTrue(flags.contains("registry(Registries.DIMENSION)"),
                "dimension key tags must route to SPACE terrain");
        assertFalse(source.contains("result = TerrainType.SOURCE_LOW_BYTE_80"),
                "current raw 0x400 space cells must not synthesize absent low-byte 0x80 friction");
    }

    @Test
    void spaceTerrainTagResourcesAreDeclared() {
        assertTagDeclared("src/main/resources/data/capsulearena/tags/block/space_terrain.json");
        assertTagDeclared("src/main/resources/data/capsulearena/tags/dimension/space_maps.json");
        assertTagDeclared("src/main/resources/data/capsulearena/tags/dimension_type/space_maps.json");
        assertTagDeclared("src/main/resources/data/capsulearena/tags/block/low_gravity_terrain.json");
        assertTagDeclared("src/main/resources/data/capsulearena/tags/block/falling_space_terrain.json");
        assertTagDeclared("src/main/resources/data/capsulearena/tags/block/reentry_terrain.json");
    }

    private static void assertTagDeclared(String relativePath) {
        Path tagPath = ROOT.resolve(relativePath);
        assertTrue(Files.isRegularFile(tagPath), "missing tag file " + relativePath);

        try {
            String json = Files.readString(tagPath);
            assertTrue(json.contains("\"replace\": false"), "tag must extend datapack truth");
            assertTrue(json.contains("\"values\""), "tag must declare values array");
        } catch (IOException e) {
            throw new AssertionError("failed to read " + relativePath, e);
        }
    }
}
