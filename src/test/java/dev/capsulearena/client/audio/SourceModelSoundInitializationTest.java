package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.animation.obs.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelSoundInitializationTest {
    @Test void allDescriptorsAreLoadedInSourceOrderBeforeAnyActionThenReused() throws Exception {
        var model = ObsDataStore.parse(Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod"))));
        var resources = new SourceSoundResources();
        var first = resources.loadModelSoundTable(1, "unit-form:11126", model);
        var second = resources.loadModelSoundTable(1, "unit-form:11127", model);
        var expected = model.getSourceResources().resources().stream().filter(ObsResourceTable.Resource::isSound).toList();
        assertFalse(first.isEmpty()); assertEquals(expected.size(), first.size());
        for (int index = 0; index < expected.size(); index++) {
            assertEquals(expected.get(index).index(), first.get(index).commonIndex());
            assertEquals(expected.get(index).path(), first.get(index).path());
            assertEquals(index + 1L, first.get(index).allocationId());
            assertEquals(first.size() + index + 1L, second.get(index).allocationId());
        }
        var unit = resources.loadOwned(1, "unit-owner", 0xE50, "sdrs\\0019.zsd");
        assertTrue(unit.identity().allocationId() > second.getLast().allocationId());
        for (var action : model.getAnimations().values()) for (int local = 0; local < action.getResourceTable().size(); local++) {
            var descriptor = model.getSourceResource(action, local);
            if (!descriptor.isSound()) continue;
            var reused = resources.resolve(1, "unit-form:11126", model, action, local);
            assertEquals(first.stream().filter(id -> id.commonIndex() == descriptor.index()).findFirst().orElseThrow(), reused.identity());
        }
        assertEquals(first, resources.loadModelSoundTable(1, "unit-form:11126", model));
    }
    @Test void firstRendererEntryMustNotDestroyPreloadedSourceTables() throws Exception {
        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("else if (!firstModel) ObsEventProcessor.clearSoundTelemetry"));
        String initialization = Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/SourceModelSoundInitialization.java"));
        var formInit=renderer.substring(renderer.indexOf("public static void initializeSourceFormModel("),
                renderer.indexOf("/** Actual renderer history for one synchronized action"));
        assertTrue(formInit.indexOf("entry.initialize(() ->")<formInit.indexOf("SourceModelSoundInitialization.prepareResources("));
        assertTrue(formInit.indexOf("SourceModelSoundInitialization.prepareResources(")<formInit.indexOf("processGlobalScript("));
        assertTrue(initialization.contains("for (var resource : store.getSourceResources().resources())"));
        assertTrue(initialization.indexOf("UnitMeshRenderer.initializeSourceFormModel(unit, definition, model)")
                < initialization.indexOf("result.addAll(SourceObsSoundInstance.loadedModelSoundTable("));
        assertTrue(initialization.contains("finally {"));
        assertTrue(initialization.contains("UnitMeshRenderer.restoreReadySourceFormModel(unit,definition.getUnitId())"));
        var restore=renderer.substring(renderer.indexOf("public static void restoreReadySourceFormModel("),
                renderer.indexOf("/** Actual renderer history for one synchronized action"));
        assertTrue(restore.contains("if(!form.equals(entity.getUnitId()))return"));
        assertTrue(restore.contains("entry.initialized()"));assertFalse(restore.contains(".resolve("));
        assertTrue(renderer.contains("state.formAppearance.resolve(definition.getUnitId(), model"));
        assertTrue(renderer.contains("state.materials = previousMaterials; state.materialsModel = previousModel"));
    }
    @Test void failedFormSoundReleasePreservesPairedSameAssetOtherStoreAndUnitOwnedAllocations() throws Exception {
        var bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod")));
        var store=ObsDataStore.parse(bytes);var otherStore=ObsDataStore.parse(bytes);var resources=new SourceSoundResources();
        var failed=resources.loadModelSoundTable(1,"unit-form:a",store);
        var paired=resources.loadModelSoundTable(1,"unit-form:b",store);
        var replacement=resources.loadModelSoundTable(1,"unit-form:a",otherStore);
        var otherActor=resources.loadModelSoundTable(2,"unit-form:a",store);
        var unit=resources.loadOwned(1,"unit-owner",0xE50,"sdrs\\0019.zsd").identity();
        var released=new java.util.ArrayList<SourceSoundResources.Identity>();
        resources.releaseModel(1,"unit-form:a",store,released::add);
        assertEquals(new java.util.HashSet<>(failed),new java.util.HashSet<>(released));
        assertEquals(paired,resources.modelTableSnapshot(1,"unit-form:b",store));
        assertEquals(replacement,resources.modelTableSnapshot(1,"unit-form:a",otherStore));
        assertEquals(otherActor,resources.modelTableSnapshot(2,"unit-form:a",store));
        assertEquals(unit,resources.loadOwned(1,"unit-owner",0xE50,"sdrs\\0019.zsd").identity());
        resources.releaseModel(1,"unit-form:a",store,released::add);
        assertEquals(failed.size(),released.size(),"repeat cleanup cannot release replacement IDs");
    }
}
