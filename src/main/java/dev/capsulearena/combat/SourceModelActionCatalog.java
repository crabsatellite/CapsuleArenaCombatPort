package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import dev.capsulearena.data.SourceAssetNamespace;
import dev.capsulearena.data.UnitRegistry;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Successful MC Common/ANI load with the C5BCD0 -> BF0EA0 action-index rules.
 * This does NOT discover a live original CModel or certify its later writers.
 * Packaged bindings are issued from one ordered parsed Common table and
 * fixed-root ANI bytes. The package-local supplied-data analysis lane is
 * explicitly noncanonical and cannot sign binding/Profile ownership.
 * Current battle-unit loading is explicitly unfiltered. */
public final class SourceModelActionCatalog {
    // Fixed class-loader assets, not the reloadable client resource-pack view.
    // Active bindings retain their immutable catalog even after LRU eviction.
    private static final Map<String,SourceModelActionCatalog> PACKAGED_CACHE =
            new LinkedHashMap<>(64,.75f,true);
    private static final int PACKAGED_CACHE_LIMIT=64;
    private static final Set<String> PREPARING = new HashSet<>();
    private static final Set<String> PREFETCH_FAILURES = new LinkedHashSet<>();
    private static final Executor PRELOADER = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "capsulearena-unit-model-preloader");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    public static SourceModelActionCatalog packagedUnitModel(String model) {
        synchronized (PACKAGED_CACHE) {
            var found = PACKAGED_CACHE.get(model);
            if (found != null) return found;
        }
        var loaded = loadPackagedUnitModel(model);
        synchronized (PACKAGED_CACHE) {
            var found = PACKAGED_CACHE.get(model);
            if (found != null) return found;
            PACKAGED_CACHE.put(model,loaded);
            while(PACKAGED_CACHE.size()>PACKAGED_CACHE_LIMIT)PACKAGED_CACHE.remove(PACKAGED_CACHE.keySet().iterator().next());
            return loaded;
        }
    }

    /** A selection hint warms the same catalogue and declared transform model used at deployment. */
    public static void preloadUnit(String unitId) {
        var definition = UnitRegistry.getUnit(unitId);
        if (definition == null) return;
        preloadModel(definition.getModelId());
        var edge = definition.getTransformation();
        if (edge != null && !edge.getTargetUnitId().isEmpty()) {
            var next = UnitRegistry.getUnit(edge.getTargetUnitId());
            if (next != null) preloadModel(next.getModelId());
        }
    }

    private static void preloadModel(String model) {
        if (model == null || model.isBlank() || Boolean.getBoolean("neoforge.gameTestServer")) return;
        synchronized (PACKAGED_CACHE) {
            if (PACKAGED_CACHE.get(model) != null || PREFETCH_FAILURES.contains(model)
                    || PREPARING.size() >= PACKAGED_CACHE_LIMIT || !PREPARING.add(model)) return;
        }
        PRELOADER.execute(() -> {
            try {
                packagedUnitModel(model);
            } catch (RuntimeException failure) {
                synchronized (PACKAGED_CACHE) {
                    PREFETCH_FAILURES.add(model);
                    while (PREFETCH_FAILURES.size() > PACKAGED_CACHE_LIMIT)
                        PREFETCH_FAILURES.remove(PREFETCH_FAILURES.iterator().next());
                }
                dev.capsulearena.CapsuleArena.LOGGER.warn("Model preload failed for {}", model, failure);
            } finally {
                synchronized (PACKAGED_CACHE) { PREPARING.remove(model); }
            }
        });
    }
    @FunctionalInterface interface AniBytes {
        byte[] load(String sourceFilename) throws Exception;
    }
    public enum Provenance { SUPPLIED_COMMON, PACKAGED_MODEL }
    public static final class Binding {
        private final SourceModelActionCatalog catalog;
        private final String action,filename,animation,sha256;
        private final int index,frames;
        private final SourceActionTiming.Profile profile;
        private Binding(SourceModelActionCatalog catalog,String action,String filename,String animation,
                        int index,int frames,String sha256,SourceActionTiming.Profile profile) {
            this.catalog=catalog;this.action=action;this.filename=filename;this.animation=animation;
            this.index=index;this.frames=frames;this.sha256=sha256;this.profile=profile;
        }
        public String model() { return catalog.model; }
        public String modelSha256() { return catalog.modelSha256; }
        public String action() { return action; }
        public String sourceFilename() { return filename; }
        public String animation() { return animation; }
        public String animationSha256() { return sha256; }
        public String animationResourcePath() { return catalog.provenance==Provenance.PACKAGED_MODEL
                ?("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/")+SourceAssetNamespace.animationPath(catalog.model,filename):""; }
        public int rawIndex() { return index; }
        public int inclusiveFrames() { return frames; }
        /** Parsed controls,not an authorization by itself. Supplied-data
         * profiles are noncanonical; duplicate-name ownership returns null. */
        public SourceActionTiming.Profile profile() { return profile; }
        public boolean hasStopDelays() { return profile != null && profile.hasStopDelays(); }
        public boolean belongsTo(SourceModelActionCatalog owner) { return catalog.hasPackagedSourceProvenance()&&catalog==owner; }
        public boolean ownsProfile(SourceActionTiming.Profile candidate) {
            return catalog.hasPackagedSourceProvenance()&&profile!=null&&profile==candidate;
        }
    }
    public record Load(int ordinal,String action,String filename,String animationSha256,
                       boolean duplicate,int admittedRawIndex) { }
    private final String model;
    private final Provenance provenance;
    private final String modelResourcePath,modelSha256;
    private Map<String,Binding> actions;
    private List<Binding> indices;
    private List<Load> loads;
    private java.util.Set<String> sourceNodes = java.util.Set.of();
    private boolean globalRootClockNeutral;
    public boolean globalRootClockNeutral(){return hasPackagedSourceProvenance()&&globalRootClockNeutral;}
    private SourceModelActionCatalog(String model,Provenance provenance,String modelResourcePath,String modelSha256) {
        this.model=model;this.provenance=provenance;this.modelResourcePath=modelResourcePath;this.modelSha256=modelSha256;
    }
    public Provenance provenance() { return provenance; }
    public boolean hasPackagedSourceProvenance() { return provenance==Provenance.PACKAGED_MODEL; }
    public String modelResourcePath() { return modelResourcePath; }
    public String modelSha256() { return modelSha256; }
    public boolean hasSourceNodeExact(String name) {
        return hasPackagedSourceProvenance() && sourceNodes.contains(name);
    }
    public Binding action(String action) { return actions.get(action); }
    public Binding rawIndex(int index) { return index<0||index>=indices.size()?null:indices.get(index); }
    public List<Binding> bindings() { return indices; }
    public List<Load> loads() { return loads; }

    /** Supplied-data analysis/fixture lane,never packaged canonical authority.
     * No optional native load filter is inferred. A filtered model needs its
     * actual filtered Common vectors, not this battle-unit entry point. Every
     * filename loads BEFORE name deduplication; any failure aborts admission. */
    static SourceModelActionCatalog loadUnfiltered(String model,ObsDataStore common,AniBytes loader) {
        return loadUnfiltered(model,common,loader,Provenance.SUPPLIED_COMMON,"","");
    }
    private static SourceModelActionCatalog loadUnfiltered(String model,ObsDataStore common,AniBytes loader,
            Provenance provenance,String modelResourcePath,String modelSha256) {
        Objects.requireNonNull(model);Objects.requireNonNull(common);Objects.requireNonNull(loader);
        if(model.isBlank()||!common.hasCompleteCommonActionTable())
            throw new IllegalArgumentException("complete literal Common table/model required: "+model);
        var catalog=new SourceModelActionCatalog(model,provenance,modelResourcePath,modelSha256);
        var global=common.getGlobalScript();
        catalog.globalRootClockNeutral=global==null||global.getEvents().values().stream().flatMap(List::stream)
                .noneMatch(e->e.resourceIndex<0&&(e.resourceIndex< -1||e.rawEventType==12||e.rawEventType==17||e.rawEventType==18));
        var counts=new HashMap<String,Integer>();
        for(var entry:common.getCommonActions())
            if(!entry.filename().isEmpty()&&!entry.filename().equals("Global_is_None_Anim"))
                counts.merge(entry.action(),1,Integer::sum);
        var actions=new LinkedHashMap<String,Binding>();var indices=new ArrayList<Binding>();var loads=new ArrayList<Load>();
        for(var entry:common.getCommonActions()) {
            String filename=entry.filename();
            if(filename.isEmpty()||filename.equals("Global_is_None_Anim"))continue;
            String animation=SourceAssetNamespace.historicalModel(model)
                    ?SourceAssetNamespace.animationKey(model,filename):animationId(filename);byte[] bytes;
            try {
                bytes=Objects.requireNonNull(loader.load(filename),"ANI loader returned no bytes");
                if(bytes.length>8*1024*1024)throw new IllegalStateException("ANI exceeds admitted bound");
                var ani=provenance==Provenance.PACKAGED_MODEL
                        ?dev.capsulearena.data.SourceFixedAnimationInputs.decode("catalogue",(ContentIdentity.namespace()+":"+ContentIdentity.root()+"/")+SourceAssetNamespace.animationPath(model,filename),bytes,filename).data()
                        :ZoaAniParser.parse(bytes,filename);
                int frames=ani.getNumFrames()+1;
                if(frames<=0)throw new IllegalStateException("invalid ANI frame domain");
                String digest=sha(bytes);var existing=actions.get(entry.action());
                if(existing!=null){loads.add(new Load(entry.ordinal(),entry.action(),filename,digest,true,existing.rawIndex()));continue;}
                var controls=new ArrayList<SourceActionTiming.Control>();
                for(var control:entry.selfControls())if(control.frame()>=0)
                    controls.add(new SourceActionTiming.Control(control.frame(),control.ordinal(),control.type(),control.value()));
                controls.sort(Comparator.comparingInt(SourceActionTiming.Control::frame).thenComparingInt(SourceActionTiming.Control::ordinal));
                var profile=new SourceActionTiming.Profile(model,entry.action(),animation,controls);
                var declared=SourceActionControlRegistry.get(model,entry.action(),animation);
                if(counts.get(entry.action())==1&&declared!=null&&!declared.equals(profile))
                    throw new IllegalStateException("packaged control registry differs from the loaded Common entry");
                // Duplicate action-name event ownership needs its own native
                // common-map rule. Keep the exact raw index but never attach
                // an invented first/last canonical event Profile to it.
                if(counts.get(entry.action())>1)profile=null;
                var binding=new Binding(catalog,entry.action(),filename,animation,indices.size(),frames,digest,profile);
                actions.put(entry.action(),binding);indices.add(binding);
                loads.add(new Load(entry.ordinal(),entry.action(),filename,digest,false,binding.rawIndex()));
            } catch(Exception error) {
                throw new IllegalStateException("source action load aborted before model admission: "+model+":"+entry.action()+"/"+filename,error);
            }
        }
        catalog.actions=Map.copyOf(actions);catalog.indices=List.copyOf(indices);catalog.loads=List.copyOf(loads);
        return catalog;
    }
    public static SourceModelActionCatalog loadPackagedUnitModel(String model) {
        if(model==null||!model.matches("[A-Za-z0-9_-]+"))throw new IllegalArgumentException("literal model id required");
        try {
            var packed=dev.capsulearena.content.ModelInputs.fromPacks("models/"+model+".mod",model+".mod");
            byte[] bytes=packed!=null?null:read("models/"+model+".mod",16*1024*1024);
            var geometry=packed!=null?packed.geometry():ZoaModParser.parse(bytes,model+".mod");
            var catalog = loadUnfiltered(model,packed!=null?packed.obs():ObsDataStore.parse(bytes,geometry.getKudizOffset()),
                    filename->read(SourceAssetNamespace.animationPath(model,filename),8*1024*1024),
                    Provenance.PACKAGED_MODEL,("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+model+".mod",packed!=null?packed.sourceSha256():sha(bytes));
            catalog.sourceNodes = geometry.getBones().stream().map(dev.capsulearena.format.ZoaBone::getName)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            return catalog;
        }catch(Exception error){throw new IllegalStateException("packaged unit model action admission failed: "+model,error);}
    }
    private static String animationId(String filename) {
        String normalized=filename.replace('\\','/');int slash=normalized.lastIndexOf('/');
        String leaf=normalized.substring(slash+1);
        if(!leaf.toLowerCase(Locale.ROOT).endsWith(".ani"))throw new IllegalArgumentException("non-ANI source filename");
        String id=leaf.substring(0,leaf.length()-4);
        // The original loader takes any file name; a hyphen is a literal resource character.
        if(!id.matches("[A-Za-z0-9_-]+"))throw new IllegalArgumentException("nonliteral source ANI id");
        return id.toLowerCase(Locale.ROOT);
    }
    private static byte[] read(String path,int bound)throws Exception {
        try(InputStream input=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/")+path)) {
            if(input==null)throw new IllegalStateException("missing source asset "+path);
            byte[] bytes=input.readNBytes(bound+1);if(bytes.length>bound)throw new IllegalStateException("source asset exceeds bound");return bytes;
        }
    }
    private static String sha(byte[] bytes)throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
}
