package dev.capsulearena.client.render;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.LongFunction;

/** Identity/lifetime owner of actual mutable state, not a serialized pose or
 * native animation scheduler. The host provides its real world/entity objects. */
public final class SourceLiveModelOwners<T> {
    public record Key(Object world,Object actor,int id,UUID uuid) {
        public Key { Objects.requireNonNull(world);Objects.requireNonNull(actor);Objects.requireNonNull(uuid); }
    }
    public static final class Owner<T> {
        private final Key key;
        private final Object epoch;
        private final long generation;
        private final T state;
        private boolean retiring;
        private Owner(Key key,Object epoch,long generation,T state){this.key=key;this.epoch=epoch;this.generation=generation;this.state=state;}
        public Key key(){return key;}
        public Object epoch(){return epoch;}
        public long generation(){return generation;}
        public T state(){return state;}
    }
    public enum Removal { RETIRED, ABSENT, STALE }
    private final IdentityHashMap<Object,Owner<T>> actors=new IdentityHashMap<>();
    private final Map<Integer,Owner<T>> ids=new HashMap<>();
    private final Map<UUID,Owner<T>> uuids=new HashMap<>();
    private final IdentityHashMap<Object,Key> joinedActors=new IdentityHashMap<>();
    private final Map<Integer,Key> joinedIds=new HashMap<>();
    private final Map<UUID,Key> joinedUuids=new HashMap<>();
    private final IdentityHashMap<Object,Key> pendingRetirements=new IdentityHashMap<>();
    private final Consumer<Owner<T>> retire;
    private Object world;
    private long worldGeneration,ownerGeneration;
    private boolean changing;
    public SourceLiveModelOwners(Consumer<Owner<T>> retire){this.retire=Objects.requireNonNull(retire);}
    public Object world(){return world;}
    public long worldGeneration(){return worldGeneration;}
    public int size(){return actors.size();}
    /** Identity index only; does not expose/allocate a model pose or clock. */
    public Object actorForUuid(UUID uuid){var joined=joinedUuids.get(uuid);if(joined!=null)return joined.actor();
        var owner=uuids.get(uuid);return owner==null?null:owner.key.actor();}
    /** Presence is authenticated at the actual join, before metadata/model
     * readiness. This allocates neither a live state nor a pose/clock. */
    public void entityJoined(Key key){
        requireNotChanging();synchronizeWorld(key.world());
        for(var old:Arrays.asList(joinedActors.get(key.actor()),joinedIds.get(key.id()),joinedUuids.get(key.uuid())))
            if(old!=null)eraseJoined(old);
        joinedActors.put(key.actor(),key);joinedIds.put(key.id(),key);joinedUuids.put(key.uuid(),key);
    }
    public void deferRetirement(Key key){pendingRetirements.put(key.actor(),key);}
    public void completeRetirement(Key key){if(pendingRetirements.get(key.actor())==key)pendingRetirements.remove(key.actor());}
    public int pendingRetirementCount(){return pendingRetirements.size();}
    public record RetryFailure(Key key,RuntimeException failure){}
    /** Once per explicit host recovery pass, not an animation/effect sweep. */
    public List<RetryFailure> retryPendingRetirements(Consumer<Key> retry){
        var failures=new ArrayList<RetryFailure>();
        for(var key:List.copyOf(pendingRetirements.values()))try{retry.accept(key);completeRetirement(key);}
            catch(RuntimeException failure){failures.add(new RetryFailure(key,failure));}
        return List.copyOf(failures);
    }
    public void synchronizeWorld(Object next){
        if(world==next)return;
        requireNotChanging();
        changing=true;
        try{
            for(var owner:List.copyOf(actors.values()))retire(owner);
            joinedActors.clear();joinedIds.clear();joinedUuids.clear();pendingRetirements.clear();
            world=next;worldGeneration++;
        }finally{changing=false;}
    }
    public Owner<T> peek(Key key,Object epoch){
        var owner=actors.get(key.actor());
        return world==key.world()&&!hasJoinedReplacement(key)&&matches(owner,key)&&!owner.retiring&&owner.epoch.equals(epoch)?owner:null;
    }
    public Owner<T> borrow(Key key,Object epoch,LongFunction<T> create){
        Objects.requireNonNull(epoch);Objects.requireNonNull(create);requireNotChanging();synchronizeWorld(key.world());
        if(hasJoinedReplacement(key))throw new IllegalStateException("stale actor cannot borrow the joined replacement's model lifetime");
        var existing=peek(key,epoch);if(existing!=null)return existing;
        changing=true;
        try{
            var conflicts=new LinkedHashSet<Owner<T>>();
            conflicts.add(actors.get(key.actor()));conflicts.add(ids.get(key.id()));conflicts.add(uuids.get(key.uuid()));conflicts.remove(null);
            for(var owner:conflicts)retire(owner);
            long generation=++ownerGeneration;
            var owner=new Owner<>(key,epoch,generation,Objects.requireNonNull(create.apply(generation)));
            actors.put(key.actor(),owner);ids.put(key.id(),owner);uuids.put(key.uuid(),owner);
            return owner; // installed before the host enters any Global callback
        }finally{changing=false;}
    }
    public Removal remove(Key key){return remove(key,true);}
    /** Existing renderer tombstone policy already performed its one-time FX
     * cleanup. Forget state only; do not add another unit-audio lifetime fence. */
    public Removal forgetDestroyed(Key key){return remove(key,false);}
    private Removal remove(Key key,boolean cleanup){
        requireNotChanging();
        if(world!=null&&world!=key.world())return Removal.STALE;
        var joined=joinedActors.get(key.actor());if(joined!=null)eraseJoined(joined);
        var owner=actors.get(key.actor());
        if(!matches(owner,key))return hasJoinedReplacement(key)||ids.containsKey(key.id())||uuids.containsKey(key.uuid())?Removal.STALE:Removal.ABSENT;
        changing=true;
        try{if(cleanup)retire(owner);else erase(owner);return Removal.RETIRED;}finally{changing=false;}
    }
    private static boolean matches(Owner<?> owner,Key key){return owner!=null&&owner.key.world()==key.world()
            &&owner.key.actor()==key.actor()&&owner.key.id()==key.id()&&owner.key.uuid().equals(key.uuid());}
    public boolean hasJoinedReplacement(Key key){var id=joinedIds.get(key.id());var uuid=joinedUuids.get(key.uuid());
        return id!=null&&id.actor()!=key.actor()||uuid!=null&&uuid.actor()!=key.actor();}
    private void eraseJoined(Key key){
        // Minecraft Entity.equals compares integer ids, not object lifetime.
        // Even conditional value removals must use the exact presence receipt.
        if(joinedActors.get(key.actor())==key)joinedActors.remove(key.actor());
        if(joinedIds.get(key.id())==key)joinedIds.remove(key.id());
        if(joinedUuids.get(key.uuid())==key)joinedUuids.remove(key.uuid());
    }
    private void retire(Owner<T> owner){
        // Failed cleanup leaves an unborrowable retiring owner, not a fresh
        // initialized model. A subsequent explicit retirement may retry it.
        owner.retiring=true;retire.accept(owner);erase(owner);
    }
    private void erase(Owner<T> owner){actors.remove(owner.key.actor(),owner);ids.remove(owner.key.id(),owner);uuids.remove(owner.key.uuid(),owner);}
    private void requireNotChanging(){if(changing)throw new IllegalStateException("reentrant live model lifetime mutation");}
}
