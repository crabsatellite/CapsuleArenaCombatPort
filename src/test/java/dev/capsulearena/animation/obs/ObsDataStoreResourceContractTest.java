package dev.capsulearena.animation.obs;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObsDataStoreResourceContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void obsAnimationDataCarriesPerAnimationResourceTable() throws IOException {
        String source = read("src/main/java/dev/capsulearena/animation/obs/ObsAnimationData.java");

        assertTrue(source.contains("private final List<String> resourceTable"));
        assertTrue(source.contains("public ObsAnimationData(String animationName, String animationPath, int frameCount,"));
        assertTrue(source.contains("List<String> resourceTable)"));
        assertTrue(source.contains("public String getResourcePath(int index)"));
    }

    @Test
    void obsDataStoreKeepsCFrameEventSysResourcesWithOwningAnimation() throws IOException {
        String source = read("src/main/java/dev/capsulearena/animation/obs/ObsDataStore.java");

        assertFalse(source.contains("TO" + "DO:"));
        assertTrue(source.contains("GLOBAL_SCRIPT_NONE_ANIMATION"));
        assertTrue(source.contains("List<String> entryResourcePaths = Collections.emptyList()"));
        assertTrue(source.contains("entryResourcePaths = result.resourcePaths"));
        assertTrue(source.contains("appendMissingResources(sharedResourceTable, entryResourcePaths)"));
        assertTrue(source.contains("actionName, resolvedAnimationPath, frameCount, frameEvents, entryResourcePaths"));
    }

    @Test void productionModelLoaderUsesParsedKudizOffsetRatherThanSentinelOnly() throws IOException {
        // The loader now goes through the generalized model-input owner; its original-source
        // branch still parses OBS at the parsed KUDIZ offset (external inputs: P03n).
        String source=read("src/main/java/dev/capsulearena/client/model/ArenaModelManager.java");
        assertTrue(source.contains("SourceModelInputs.decode("));
        String inputs=read("src/main/java/dev/capsulearena/client/model/SourceModelInputs.java");
        assertTrue(inputs.contains("obs=ObsDataStore.parse(bytes,data.getKudizOffset())"));
    }

    @Test
    void obsEventProcessorResolvesAnimationResourcesBeforeCompatibilityStore() throws IOException {
        String source = read("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java");

        assertTrue(source.contains("dispatchEvent(entity, event, obsData, store, false)"));
        assertTrue(source.contains("dispatchEvent(entity, event.event(), obsData, store, true)"));
        assertTrue(source.contains("for (var event : obsData.initializationEvents())"));
        assertTrue(source.contains("resolveResourcePath(ObsAnimationData obsData, ObsDataStore store, int index)"));
        assertTrue(source.contains("obsData.getResourcePath(index)"));
        assertTrue(source.contains("store.getResourcePath(index)"));
    }

    @Test
    void packagedThirdPartyActionCarriersKeepRealActionsAndPerActionResources() throws IOException {
        String[][] cases = {
                {"56227", "atk07_stay", "18104", "48"},
                {"56227", "atk08_stay01", "18105", "14"},
                {"56227", "atk08_stay02", "18106", "14"},
                {"56227", "atk0_stay09", "18129", "88"},
                {"59012", "atk0_stay09", "45046", "49"}
        };
        for (String[] row : cases) {
            byte[] bytes = Files.readAllBytes(ROOT.resolve(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/obs-carriers/union-atad-")
                            + row[0] + ".mod"));
            var parsed = dev.capsulearena.format.ZoaModParser.parse(bytes, row[0] + ".mod");
            var store = ObsDataStore.parse(bytes, parsed.getKudizOffset());
            var action = store.getAnimation(row[1]);
            assertNotNull(action, java.util.Arrays.toString(row));
            assertTrue(action.getAnimationPath().endsWith("/" + row[2] + ".ani"));
            int count = action.getEvents().values().stream().mapToInt(java.util.List::size).sum();
            assertTrue(count > 0);
            assertEquals(Integer.parseInt(row[3]), count);
            assertFalse(action.getResourceTable().isEmpty());
            for (var events : action.getEvents().values()) {
                for (var event : events) {
                    if (event.resourceIndex >= 0)
                        assertNotNull(action.getResourcePath(event.resourceIndex));
                }
            }
        }
    }

    private static String read(String path) throws IOException {
        return Files.readString(ROOT.resolve(path));
    }
}
