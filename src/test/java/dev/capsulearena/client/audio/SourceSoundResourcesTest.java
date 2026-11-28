package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import dev.capsulearena.animation.obs.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class SourceSoundResourcesTest {
    @Test void exactPreparedSlotNeverAllocatesOrBorrowsAStoreOrOwner() throws Exception {
        var store=model();var action=store.getAnimation("atk02_stay");int local=soundSlot(action);
        var resources=new SourceSoundResources();String owner="unit-form:15017";
        assertThrows(IllegalStateException.class,()->resources.requirePrepared(7,owner,store,action,local));assertEquals(0,resources.size());
        var prepared=resources.resolve(7,owner,store,action,local);
        assertSame(prepared,resources.requirePrepared(7,owner,store,action,local));
        assertThrows(IllegalStateException.class,()->resources.requirePrepared(7,"other",store,action,local));
        var foreign=model();var foreignAction=foreign.getAnimation("atk02_stay");
        assertThrows(IllegalStateException.class,()->resources.requirePrepared(7,owner,foreign,foreignAction,local));
        assertThrows(IllegalStateException.class,()->resources.requirePrepared(7,owner,store,foreignAction,local));
        assertEquals(1,resources.size());
    }
    @Test void pureInspectionNeverAllocatesAndResolvesOnlyExactActionStoreAndOccurrence() throws Exception {
        var model=model();var action=model.getAnimation("atk02_stay");int index=soundSlot(action);
        var resources=new SourceSoundResources();String owner="unit-form:15017";
        assertEquals(SourceSoundResources.LookupStatus.NOT_ALLOCATED,resources.inspectModelSound(1,owner,model,action,index).status());
        assertEquals(0,resources.size());
        var allocated=resources.resolve(1,owner,model,action,index).identity();
        var result=resources.inspectModelSound(1,owner,model,action,index);
        assertEquals(SourceSoundResources.LookupStatus.READY,result.status());assertSame(allocated,result.identity());
        for(int i=0;i<10;i++)assertEquals(result,resources.inspectModelSound(1,owner,model,action,index));
        assertEquals(1,resources.size());
        var other=model();var otherAction=other.getAnimation("atk02_stay");
        assertEquals(SourceSoundResources.LookupStatus.FOREIGN_ACTION,resources.inspectModelSound(1,owner,model,otherAction,index).status());
        var missing=resources.inspectModelSound(1,owner,other,otherAction,index);
        assertEquals(SourceSoundResources.LookupStatus.OTHER_STORE_ONLY,missing.status());assertTrue(missing.otherStorePresent());assertNull(missing.identity());
        assertEquals(SourceSoundResources.LookupStatus.NOT_ALLOCATED,resources.inspectModelSound(2,owner,model,action,index).status());
        assertEquals(SourceSoundResources.LookupStatus.NOT_ALLOCATED,resources.inspectModelSound(1,"unit-form:other",model,action,index).status());
        assertEquals(1,resources.size());
        assertEquals(allocated.allocationId()+1,resources.resolve(2,owner,model,action,index).identity().allocationId(),"inspection did not advance allocator");
    }
    @Test void foreignDescriptorAndWrongKindCannotBecomePreparedSoundIdentity() throws Exception {
        var model=model();var action=model.getAnimation("atk02_stay");int index=soundSlot(action);
        var resources=new SourceSoundResources();var d=model.getSourceResource(action,index);
        var clone=new ObsResourceTable.Resource(d.index(),d.type(),d.path(),d.global());
        assertEquals(SourceSoundResources.LookupStatus.FOREIGN_DESCRIPTOR,resources.inspectModelDescriptor(1,"owner",model,clone).status());
        assertEquals(SourceSoundResources.LookupStatus.MISSING_DESCRIPTOR,resources.inspectModelSound(1,"owner",model,action,-1).status());
        for(var resource:model.getSourceResources().resources())if(!resource.isSound())
            assertEquals(SourceSoundResources.LookupStatus.WRONG_KIND,resources.inspectModelDescriptor(1,"owner",model,resource).status());
        assertEquals(0,resources.size());
    }
    @Test void unitOwnedFieldsShareAllocatorButNotModelClearOrFilenameAliases() throws Exception {
        var resources = new SourceSoundResources();
        var first = resources.loadOwned(1, "unit-owned:one", 0xE50, "sdrs\\0019.zsd");
        var alternate = resources.loadOwned(1, "unit-owned:one", 0xE54, "sdrs\\0548.zsd");
        var sameFilePeer = resources.loadOwned(2, "unit-owned:two", 0xE50, "sdrs\\0019.zsd");
        var model = model(); var action = model.getAnimation("atk02_stay");
        var obs = resources.resolve(1, "unit-form:15017", model, action, soundSlot(action));
        assertEquals(4, java.util.Set.of(first.identity().allocationId(), alternate.identity().allocationId(),
                sameFilePeer.identity().allocationId(), obs.identity().allocationId()).size());
        assertSame(first, resources.loadOwned(1, "unit-owned:one", 0xE50, "sdrs\\0019.zsd"));
        assertEquals(1, resources.modelSize(1));
        var released = new ArrayList<SourceSoundResources.Identity>(); resources.releaseModels(1, released::add);
        assertEquals(java.util.List.of(obs.identity()), released); assertEquals(0, resources.modelSize(1));
        assertSame(first, resources.loadOwned(1, "unit-owned:one", 0xE50, "sdrs\\0019.zsd"));
        resources.releaseOwned(1, "unit-owned:one", released::add);
        assertEquals(3, released.size()); assertEquals(1, resources.size());
        assertSame(sameFilePeer, resources.loadOwned(2, "unit-owned:two", 0xE50, "sdrs\\0019.zsd"));
        assertThrows(IllegalStateException.class, () -> resources.loadOwned(2, "unit-owned:two", 0xE50, "other"));
    }
    @Test void sameAssetFormsAreIndependentModelsAndRoundTripReusesTheParkedIdentity() throws Exception {
        var bytes = Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod")));
        var store = ObsDataStore.parse(bytes);
        var action = store.getAnimations().values().stream().filter(a -> a.getEvents().values().stream()
                .flatMap(java.util.List::stream).anyMatch(e -> e.resolvedType() == AnimEventType.SOUND))
                .findFirst().orElseThrow();
        int index = soundSlot(action);
        var resources = new SourceSoundResources();
        var ms = resources.resolve(1, SourceSoundResources.unitFormKey("11126"), store, action, index);
        var ma = resources.resolve(1, SourceSoundResources.unitFormKey("11127"), store, action, index);
        assertNotEquals(ms.identity().allocationId(), ma.identity().allocationId());
        assertEquals(ms.identity().commonIndex(), ma.identity().commonIndex());
        assertEquals(ms.identity().path(), ma.identity().path());
        assertSame(ms, resources.resolve(1, SourceSoundResources.unitFormKey("11126"), store, action, index));
        assertNotEquals(ms.identity().allocationId(), resources.resolve(2,
                SourceSoundResources.unitFormKey("11126"), store, action, index).identity().allocationId());
        assertEquals(2, resources.size(1));
        var released = new ArrayList<SourceSoundResources.Identity>(); resources.releaseEntity(1, released::add);
        assertEquals(2, released.size()); assertEquals(0, resources.size(1)); assertEquals(1, resources.size(2));
    }
    @Test void rendererParkingDoesNotReleaseSourceSoundIdsButEntityRemovalDoes() throws Exception {
        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("if (parkedBankSwap) ObsEventProcessor.resetSoundTelemetry(entity.getId())"));
        assertTrue(renderer.contains("before.alternateFormId().equals(current)"));
        String source = Files.readString(Path.of("src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));
        int reset = source.indexOf("public static void resetSoundTelemetry");
        String resetBody = source.substring(reset, source.indexOf("// ===", reset));
        assertFalse(resetBody.contains("SourceObsSoundInstance.clearEntity"));
        assertTrue(Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"))
                .contains("SourceLiveUnitModelRegistry.entityLeft(unit)"));
        assertTrue(Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/SourceLiveUnitModelRegistry.java"))
                .contains("ObsEventProcessor.clearSoundTelemetry(entityId)"));
    }
    private ObsDataStore model() throws Exception {
        return ObsDataStore.parse(Files.readAllBytes(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/2215.mod"))));
    }
    private int soundSlot(ObsAnimationData action) {
        return action.getEvents().values().stream().flatMap(java.util.List::stream)
                .filter(e -> e.resolvedType() == AnimEventType.SOUND).findFirst().orElseThrow().resourceSlotIndex();
    }

    @Test void replayIsPerLoadedModelAndEntityNotFilename() throws Exception {
        var model = model(); var action = model.getAnimation("atk02_stay"); int index = soundSlot(action);
        var r = new SourceSoundResources();
        var first = r.resolve(1, model, action, index);
        assertSame(first, r.resolve(1, model, action, index));
        assertNotSame(first, r.resolve(2, model, action, index));
        var reloaded = model();
        assertNotEquals(first.identity().allocationId(), r.resolve(1, reloaded,
                reloaded.getAnimation("atk02_stay"), index).identity().allocationId());
        assertEquals(3, r.size());
    }

    @Test void resourceReleaseIsOwnerScoped() throws Exception {
        var model = model(); var action = model.getAnimation("atk02_stay"); int index = soundSlot(action);
        var r = new SourceSoundResources();
        var first = r.resolve(1, model, action, index);
        var peer = r.resolve(2, model, action, index);
        var stopped = new ArrayList<SourceSoundResources.Identity>(); r.releaseEntity(1, stopped::add);
        assertEquals(java.util.List.of(first.identity()), stopped);
        assertEquals(1, r.size()); assertEquals(0, r.size(1));
        assertSame(peer, r.resolve(2, model, action, index));
        r.releaseAll(stopped::add);
        assertEquals(java.util.List.of(first.identity(), peer.identity()), stopped); assertEquals(0, r.size());
    }

    @Test void wrongTypeAndInvalidLocalSlotCannotAcquireSoundResource() throws Exception {
        var model = model(); var action = model.getAnimation("atk02_stay");
        var r = new SourceSoundResources();
        assertNull(r.resolve(1, model, action, -1)); assertNull(r.resolve(1, model, action, 500));
        assertNull(r.resolve(1, model, null, 0));
        for (int i = 0; i < action.getResourceTable().size(); i++) {
            if (!model.getSourceResource(action, i).isSound()) assertNull(r.resolve(1, model, action, i));
        }
        assertEquals(0, r.size());
    }
}
