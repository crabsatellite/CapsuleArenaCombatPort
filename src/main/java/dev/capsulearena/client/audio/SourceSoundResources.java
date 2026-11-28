package dev.capsulearena.client.audio;

import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsResourceTable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Per-loaded-model Sound3D IDs, not per-file or per-action voice aliases. */
public final class SourceSoundResources {
    public record Identity(long allocationId, long entityId, String modelOwner, int commonIndex, String path, boolean global) {}
    private record Key(long entityId, String modelOwner, ObsDataStore model, int index) {}

    public static final class Slot {
        private final Identity identity;
        private Slot(Identity identity) { this.identity = identity; }
        public Identity identity() { return identity; }
    }

    private final Map<Key, Slot> slots = new HashMap<>();
    private long nextId;

    public enum LookupStatus { READY,INVALID_OWNER,FOREIGN_ACTION,MISSING_DESCRIPTOR,WRONG_KIND,
        FOREIGN_DESCRIPTOR,NOT_ALLOCATED,OTHER_STORE_ONLY,IDENTITY_MISMATCH }
    /** Pure identity view. READY is not a physical voice reservation or play
     * authorization; initialization and sample-slot commit remain caller-owned. */
    public record ModelSoundLookup(LookupStatus status,ObsResourceTable.Resource descriptor,
            Identity identity,boolean otherStorePresent){}
    public ModelSoundLookup inspectModelSound(long entityId,String owner,ObsDataStore model,
            ObsAnimationData action,int localIndex){
        if(model==null||owner==null||owner.isBlank())return new ModelSoundLookup(LookupStatus.INVALID_OWNER,null,null,false);
        if(action==null||model.getAnimations().get(action.getAnimationName())!=action)
            return new ModelSoundLookup(LookupStatus.FOREIGN_ACTION,null,null,false);
        var descriptor=model.getSourceResource(action,localIndex);
        if(descriptor==null)return new ModelSoundLookup(LookupStatus.MISSING_DESCRIPTOR,null,null,false);
        return inspectModelDescriptor(entityId,owner,model,descriptor);
    }
    /** Never allocates, warms buffers, registers a sample, retires a voice or
     * substitutes another store/equal filename/descriptor occurrence. */
    public ModelSoundLookup inspectModelDescriptor(long entityId,String owner,ObsDataStore model,
            ObsResourceTable.Resource descriptor){
        if(model==null||owner==null||owner.isBlank())return new ModelSoundLookup(LookupStatus.INVALID_OWNER,descriptor,null,false);
        if(descriptor==null)return new ModelSoundLookup(LookupStatus.MISSING_DESCRIPTOR,null,null,false);
        var descriptors=model.getSourceResources().resources();int index=descriptor.index();
        if(index<0||index>=descriptors.size()||descriptors.get(index)!=descriptor)
            return new ModelSoundLookup(LookupStatus.FOREIGN_DESCRIPTOR,descriptor,null,false);
        if(!descriptor.isSound())return new ModelSoundLookup(LookupStatus.WRONG_KIND,descriptor,null,false);
        boolean other=slots.keySet().stream().anyMatch(k->k.entityId()==entityId&&k.modelOwner().equals(owner)
                &&k.index()==index&&k.model()!=null&&k.model()!=model);
        var slot=slots.get(new Key(entityId,owner,model,index));
        if(slot==null)return new ModelSoundLookup(other?LookupStatus.OTHER_STORE_ONLY:LookupStatus.NOT_ALLOCATED,descriptor,null,other);
        var id=slot.identity();
        boolean matches=id.entityId()==entityId&&id.modelOwner().equals(owner)&&id.commonIndex()==index
                &&id.path().equals(descriptor.path())&&id.global()==descriptor.global();
        return new ModelSoundLookup(matches?LookupStatus.READY:LookupStatus.IDENTITY_MISMATCH,descriptor,id,other);
    }

    public Slot resolve(long entityId, ObsDataStore model, ObsAnimationData action, int localIndex) {
        return resolve(entityId, "model", model, action, localIndex);
    }
    /** Exact preallocated Common slot. No compute/allocate/rebind or equal-path
     * fallback. Voice registration by SOUND is a later, separate operation. */
    public Slot requirePrepared(long entityId,String owner,ObsDataStore model,ObsAnimationData action,int localIndex){
        var view=inspectModelSound(entityId,owner,model,action,localIndex);
        if(view.status()!=LookupStatus.READY)throw new IllegalStateException("prepared sound slot lost: "+view.status());
        return slots.get(new Key(entityId,owner,model,view.descriptor().index()));
    }

    public static String unitFormKey(String unitId) {
        if (unitId == null || unitId.isBlank()) throw new IllegalArgumentException("missing source form owner");
        return "unit-form:" + unitId;
    }

    public Slot resolve(long entityId, String modelOwner, ObsDataStore model, ObsAnimationData action, int localIndex) {
        if (modelOwner == null || modelOwner.isBlank()) throw new IllegalArgumentException("missing model instance owner");
        ObsResourceTable.Resource resource = model == null ? null : model.getSourceResource(action, localIndex);
        if (resource == null || !resource.isSound()) return null;
        Key key = new Key(entityId, modelOwner, model, resource.index());
        return slots.computeIfAbsent(key, unused -> new Slot(new Identity(
                ++nextId, entityId, modelOwner, resource.index(), resource.path(), resource.global())));
    }

    /** Native MakeResArray visits all common descriptors before SetGlobalEvent,
     * even sounds not yet referenced by any played action. This is allocation,
     * not physical sample registration or permission to play a parked model. */
    public java.util.List<Identity> loadModelSoundTable(long entityId, String modelOwner, ObsDataStore model) {
        if (model == null || modelOwner == null || modelOwner.isBlank()) throw new IllegalArgumentException("missing live model owner");
        var loaded = new java.util.ArrayList<Identity>();
        for (var resource : model.getSourceResources().resources()) {
            if (!resource.isSound()) continue;
            loaded.add(loadModelSoundDescriptor(entityId, modelOwner, model, resource));
        }
        return java.util.List.copyOf(loaded);
    }
    public Identity loadModelSoundDescriptor(long entityId, String owner, ObsDataStore model, ObsResourceTable.Resource descriptor) {
        if (model == null || owner == null || owner.isBlank() || descriptor == null || !descriptor.isSound())
            throw new IllegalArgumentException("missing live sound descriptor");
        Key key = new Key(entityId, owner, model, descriptor.index());
        return slots.computeIfAbsent(key, unused -> new Slot(new Identity(++nextId, entityId, owner,
                descriptor.index(), descriptor.path(), descriptor.global()))).identity();
    }
    public java.util.List<Identity> modelTableSnapshot(long entityId, String owner, ObsDataStore model) {
        return slots.entrySet().stream().filter(entry -> entry.getKey().entityId() == entityId
                && entry.getKey().modelOwner().equals(owner) && entry.getKey().model() == model)
                .map(entry -> entry.getValue().identity).sorted(java.util.Comparator.comparingInt(Identity::commonIndex)).toList();
    }

    /** CUnit-owned fields are not CModelObs common descriptors. They share the
     * native Sound3D allocation namespace, never the per-filename identity. */
    public Slot loadOwned(long entityId, String owner, int fieldOffset, String path) {
        if (owner == null || owner.isBlank() || path == null || path.isBlank() || fieldOffset < 0)
            throw new IllegalArgumentException("missing unit Sound3D ownership");
        Key key = new Key(entityId, owner, null, fieldOffset);
        Slot previous = slots.get(key);
        if (previous != null && !previous.identity.path().equals(path))
            throw new IllegalStateException("owned source sound changed without a new load epoch");
        return slots.computeIfAbsent(key, unused -> new Slot(new Identity(++nextId, entityId, owner, fieldOffset, path, false)));
    }
    public void releaseOwned(long entityId, String owner, Consumer<Identity> release) {
        slots.entrySet().removeIf(entry -> {
            if (entry.getKey().entityId() != entityId || !entry.getKey().modelOwner().equals(owner) || entry.getKey().model() != null) return false;
            release.accept(entry.getValue().identity); return true;
        });
    }
    public void releaseModels(long entityId, Consumer<Identity> release) {
        slots.entrySet().removeIf(entry -> {
            if (entry.getKey().entityId() != entityId || entry.getKey().model() == null) return false;
            release.accept(entry.getValue().identity); return true;
        });
    }
    /** Failed-form retirement must not end the paired model or unit-owned IDs. */
    public void releaseModel(long entityId, String owner, ObsDataStore model, Consumer<Identity> release) {
        if (model==null || owner==null || owner.isBlank()) throw new IllegalArgumentException("exact model owner required");
        slots.entrySet().removeIf(entry -> {
            var key=entry.getKey();
            if (key.entityId()!=entityId || !key.modelOwner().equals(owner) || key.model()!=model) return false;
            release.accept(entry.getValue().identity); return true;
        });
    }
    public int modelSize() { return (int)slots.keySet().stream().filter(key -> key.model() != null).count(); }
    public int modelSize(long entityId) { return (int)slots.keySet().stream().filter(key -> key.model() != null && key.entityId() == entityId).count(); }

    public void releaseEntity(long entityId, Consumer<Identity> release) {
        slots.entrySet().removeIf(entry -> {
            if (entry.getKey().entityId() != entityId) return false;
            release.accept(entry.getValue().identity);
            return true;
        });
    }

    public void releaseAll(Consumer<Identity> release) {
        slots.values().forEach(slot -> release.accept(slot.identity));
        slots.clear();
    }

    public int size() { return slots.size(); }
    public int size(long entityId) {
        return (int) slots.keySet().stream().filter(key -> key.entityId() == entityId).count();
    }
}
