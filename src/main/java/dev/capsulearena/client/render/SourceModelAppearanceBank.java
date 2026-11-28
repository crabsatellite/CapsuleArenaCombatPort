package dev.capsulearena.client.render;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Live CModelObs original/draw tables, retained when CUnit swaps active/parked pointers. */
public final class SourceModelAppearanceBank {
    public static final class Entry {
        public record LowerObsIdentity(boolean active,String action,String animation,long epoch){}
        private LowerObsIdentity lowerObs=new LowerObsIdentity(false,"","",0);
        /** Minecraft adapter publication state, not a recovered native enum. */
        public enum Initialization { NEW, LOADING, READY, FAILED }
        private final long id;
        private final Object asset;
        private final SourceModelMaterialState materials;
        private final SourceModelFadeState fade=new SourceModelFadeState();
        private final SourceModelPlaybackState playback=new SourceModelPlaybackState();
        private final SourceModelNodeHistory nodes=new SourceModelNodeHistory();
        private SourcePreparedModelBank ordinaryBank;
        private final dev.capsulearena.client.animation.SourceModelFrameClock.Cursor frameClock=
                new dev.capsulearena.client.animation.SourceModelFrameClock.Cursor();
        private boolean initialized;
        private Initialization initialization=Initialization.NEW;
        private String initializationFailure;
        private int globalInitializations;
        private Entry(long id, Object asset, List<SourceModelMaterialState.Material> initial) {
            this.id = id; this.asset = asset; materials = new SourceModelMaterialState(initial);
        }
        public long id() { return id; }
        public Object asset() { return asset; }
        public SourceModelMaterialState materials() { return materials; }
        public SourceModelFadeState fade() { return fade; }
        public SourceModelPlaybackState playback() { return playback; }
        public SourceModelNodeHistory nodes() { return nodes; }
        public LowerObsIdentity lowerObs(){return lowerObs;}
        public void commitLowerObs(LowerObsIdentity value){lowerObs=java.util.Objects.requireNonNull(value);}
        public SourcePreparedModelBank ordinaryBank(){return ordinaryBank;}
        public void prepareOrdinaryBank(dev.capsulearena.client.audio.SourceModelSoundInitialization.PreparedResources resources,
                                       dev.capsulearena.data.UnitDefinition definition){
            if(ordinaryBank!=null)throw new IllegalStateException("model Common certificate cannot be replaced");
            ordinaryBank=new SourcePreparedModelBank(resources,definition,this);
        }
        public dev.capsulearena.client.animation.SourceModelFrameClock.Cursor frameClock() { return frameClock; }
        public boolean initialized() { return initialized; }
        public Initialization initialization() { return initialization; }
        public String initializationFailure() { return initializationFailure; }
        /** Publish READY only after the complete supported load/Global path.
         * A partial generation is a diagnostic tombstone, never retried by
         * replaying Global; a genuinely new asset gets a new Entry. */
        public void initialize(Runnable loadAndGlobal, Runnable retireFailedGeneration) {
            if (initialization==Initialization.READY) return;
            if (initialization!=Initialization.NEW)
                throw new IllegalStateException("model generation cannot reenter/retry initialization: "+initialization);
            java.util.Objects.requireNonNull(loadAndGlobal);
            java.util.Objects.requireNonNull(retireFailedGeneration);
            initialization=Initialization.LOADING;
            try {
                loadAndGlobal.run();
                initializedSuccessfully();
            } catch (RuntimeException | Error failure) {
                initialization=Initialization.FAILED;
                initializationFailure=failure.getClass().getName()+": "+failure.getMessage();
                try { retireFailedGeneration.run(); }
                catch (RuntimeException | Error cleanup) { if (cleanup!=failure) failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
        private void initializedSuccessfully() {
            if (initialization!=Initialization.LOADING)
                throw new IllegalStateException("Global_Script commit requires the loading generation");
            initialized = true; initialization=Initialization.READY; globalInitializations++;
        }
    }
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private long nextId;
    public Entry resolve(String form, Object asset, Supplier<List<SourceModelMaterialState.Material>> initial) {
        Entry entry = entries.get(form);
        if (entry == null || entry.asset != asset) {
            entry = new Entry(++nextId, asset, initial.get()); entries.put(form, entry);
        }
        return entry;
    }
    public Entry get(String form) { return entries.get(form); }
    public void clear() { entries.clear(); }
    public int size() { return entries.size(); }
    public List<Entry> loadedEntries() { return List.copyOf(entries.values()); }
    public record Snapshot(String form, long modelInstance, boolean initialized, int globalInitializations,
            long materialWrites, SourceModelMaterialState.Material original, SourceModelMaterialState.Material draw,
            SourceModelMaterialState.Material baseline) {}
    public List<Snapshot> snapshot(int materialIndex) {
        return entries.entrySet().stream().map(e -> new Snapshot(e.getKey(), e.getValue().id,
                e.getValue().initialized, e.getValue().globalInitializations, e.getValue().materials.writes(),
                materialIndex >= 0 && materialIndex < e.getValue().materials.size() ? e.getValue().materials.original(materialIndex) : null,
                materialIndex >= 0 && materialIndex < e.getValue().materials.size() ? e.getValue().materials.draw(materialIndex) : null,
                materialIndex >= 0 && materialIndex < e.getValue().materials.size() ? e.getValue().materials.baseline(materialIndex) : null)).toList();
    }
}
