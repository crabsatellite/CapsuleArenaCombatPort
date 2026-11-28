package dev.capsulearena.client.render;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SourceLiveModelOwnersTest {
    private static SourceLiveModelOwners.Key key(Object world,Object actor,int id,UUID uuid){return new SourceLiveModelOwners.Key(world,actor,id,uuid);}
    @Test void peekNeverCreatesOrBindsAWorldAndSameIdentityBorrowsActualMutableState(){
        var owners=new SourceLiveModelOwners<StringBuilder>(old->fail("unexpected retirement"));
        var key=key(new Object(),new Object(),4,UUID.randomUUID());
        assertNull(owners.peek(key,1));assertNull(owners.world());assertEquals(0,owners.size());
        var first=owners.borrow(key,1,g->new StringBuilder("live"));first.state().append("-node-history");
        assertSame(first,owners.borrow(key,1,g->{throw new AssertionError("duplicate factory");}));
        assertSame(first.state(),owners.peek(key,1).state());assertEquals("live-node-history",first.state().toString());
    }
    @Test void sameIdAndUuidNewEntityObjectGetsNewOwnerAndStaleLeaveCannotEraseIt(){
        var retired=new ArrayList<Long>();var owners=new SourceLiveModelOwners<Object>(old->retired.add(old.generation()));
        Object world=new Object();UUID uuid=UUID.randomUUID();var a=key(world,new Object(),7,uuid);var b=key(world,new Object(),7,uuid);
        var old=owners.borrow(a,1,g->new Object());var current=owners.borrow(b,1,g->new Object());
        assertNotSame(old.state(),current.state());assertTrue(current.generation()>old.generation());assertEquals(List.of(old.generation()),retired);
        assertEquals(SourceLiveModelOwners.Removal.STALE,owners.remove(a));assertSame(current,owners.peek(b,1));assertEquals(1,owners.size());
    }
    @Test void worldIdentityIsNotValueEqualityAndWorldReplacementRetiresBeforeAllocation(){
        record World(int value){}
        var events=new ArrayList<String>();var owners=new SourceLiveModelOwners<Object>(old->events.add("retire"));
        var a=key(new World(1),new Object(),1,UUID.randomUUID());var b=key(new World(1),new Object(),1,a.uuid());
        owners.borrow(a,1,g->new Object());long before=owners.worldGeneration();
        owners.borrow(b,1,g->{events.add("create");return new Object();});
        assertEquals(List.of("retire","create"),events);assertTrue(owners.worldGeneration()>before);
        assertEquals(SourceLiveModelOwners.Removal.STALE,owners.remove(a));assertNotNull(owners.peek(b,1));
    }
    @Test void rendererOrNetworkRouteDoesNotExistInTheOwnershipKey(){
        var owners=new SourceLiveModelOwners<Object>(old->fail("same world/entity must survive unrelated host changes"));
        var key=key(new Object(),new Object(),8,UUID.randomUUID());var owner=owners.borrow(key,1,g->new Object());
        owners.synchronizeWorld(key.world());
        assertSame(owner,owners.borrow(key,1,g->new Object()));assertEquals(1,owners.size());
    }
    @Test void epochReplacementRetiresBeforeConstructingItsResourcesAndReadOnlyPeekRejectsOldEpoch(){
        var events=new ArrayList<String>();var owners=new SourceLiveModelOwners<Object>(old->events.add("retire"));
        var key=key(new Object(),new Object(),8,UUID.randomUUID());var a=owners.borrow(key,1,g->new Object());
        assertNull(owners.peek(key,2));assertEquals(1,owners.size());
        var b=owners.borrow(key,2,g->{assertEquals(List.of("retire"),events);return new Object();});
        assertTrue(b.generation()>a.generation());assertSame(b,owners.peek(key,2));assertNull(owners.peek(key,1));
    }
    @Test void uuidReuseAtAnotherIntegerIdCannotRetainTheOldOwner(){
        var count=new AtomicInteger();var owners=new SourceLiveModelOwners<Object>(old->count.incrementAndGet());
        Object world=new Object();UUID uuid=UUID.randomUUID();var a=key(world,new Object(),4,uuid);var b=key(world,new Object(),5,uuid);
        owners.borrow(a,1,g->new Object());owners.borrow(b,1,g->new Object());
        assertEquals(1,count.get());assertEquals(1,owners.size());assertEquals(SourceLiveModelOwners.Removal.STALE,owners.remove(a));
    }
    @Test void removeAndDisconnectRetireExactlyOnceAndGenerationsNeverRewind(){
        var count=new AtomicInteger();var owners=new SourceLiveModelOwners<Object>(old->count.incrementAndGet());
        var key=key(new Object(),new Object(),1,UUID.randomUUID());long before=owners.borrow(key,1,g->new Object()).generation();
        assertEquals(SourceLiveModelOwners.Removal.RETIRED,owners.remove(key));assertEquals(SourceLiveModelOwners.Removal.ABSENT,owners.remove(key));
        owners.synchronizeWorld(null);assertEquals(1,count.get());assertEquals(0,owners.size());
        assertTrue(owners.borrow(key,1,g->new Object()).generation()>before);
    }
    @Test void failedCleanupCannotPublishAFreshInitializedOwner(){
        var count=new AtomicInteger();var created=new AtomicInteger();
        var owners=new SourceLiveModelOwners<Object>(old->{if(count.incrementAndGet()==1)throw new IllegalStateException("controlled cleanup failure");});
        var key=key(new Object(),new Object(),1,UUID.randomUUID());owners.borrow(key,1,g->new Object());
        assertThrows(IllegalStateException.class,()->owners.borrow(key,2,g->{created.incrementAndGet();return new Object();}));
        assertEquals(0,created.get());assertNull(owners.peek(key,1));assertNull(owners.peek(key,2));
        owners.borrow(key,2,g->{created.incrementAndGet();return new Object();});assertEquals(1,created.get());assertEquals(2,count.get());
    }
    @Test void completedBorrowIsInstalledBeforeReentrantGlobalCallbacks(){
        var owners=new SourceLiveModelOwners<Object>(old->{});var key=key(new Object(),new Object(),1,UUID.randomUUID());
        var first=owners.borrow(key,1,g->new Object());
        Runnable global=()->assertSame(first,owners.borrow(key,1,g->{throw new AssertionError("Global created second owner");}));global.run();
    }
    @Test void existingDestroyedTombstoneCanBeForgottenWithoutASecondCleanup(){
        var owners=new SourceLiveModelOwners<Object>(old->fail("legacy tombstone already performed its own FX cleanup"));
        var key=key(new Object(),new Object(),1,UUID.randomUUID());var before=owners.borrow(key,1,g->new Object());
        assertEquals(SourceLiveModelOwners.Removal.RETIRED,owners.forgetDestroyed(key));
        assertTrue(owners.borrow(key,1,g->new Object()).generation()>before.generation());
    }
    @Test void idReuseWithADifferentUuidKeepsSeparateUnitAudioRetirementAddressable(){
        var owners=new SourceLiveModelOwners<Object>(old->{});Object world=new Object();
        var a=key(world,new Object(),1,UUID.randomUUID());var b=key(world,new Object(),1,UUID.randomUUID());
        owners.borrow(a,1,g->new Object());owners.borrow(b,1,g->new Object());
        assertNull(owners.actorForUuid(a.uuid()));assertSame(b.actor(),owners.actorForUuid(b.uuid()));
        assertEquals(SourceLiveModelOwners.Removal.STALE,owners.remove(a));assertNotNull(owners.peek(b,1));
    }
    @Test void joinedReplacementIsFencedBeforeItsFirstModelBorrow(){
        var owners=new SourceLiveModelOwners<Object>(old->{});Object world=new Object();UUID uuid=UUID.randomUUID();
        var a=key(world,new Object(),1,uuid);var b=key(world,new Object(),1,uuid);
        owners.entityJoined(a);owners.borrow(a,1,g->new Object());owners.entityJoined(b);
        assertNull(owners.peek(a,1));assertNull(owners.peek(b,1));assertSame(b.actor(),owners.actorForUuid(uuid));
        owners.remove(a);assertSame(b.actor(),owners.actorForUuid(uuid));assertEquals(0,owners.size());
        assertThrows(IllegalStateException.class,()->owners.borrow(a,1,g->new Object()));
        assertNotNull(owners.borrow(b,1,g->new Object()));
    }
    @Test void unreadyJoinAndStaleLeaveAllocateNoPoseOrModelState(){
        var owners=new SourceLiveModelOwners<Object>(old->fail("unready actor owns no model resources"));Object world=new Object();UUID uuid=UUID.randomUUID();
        var a=key(world,new Object(),1,uuid);var b=key(world,new Object(),1,uuid);
        owners.entityJoined(a);owners.entityJoined(b);
        assertEquals(SourceLiveModelOwners.Removal.STALE,owners.remove(a));
        assertEquals(0,owners.size());assertSame(b.actor(),owners.actorForUuid(uuid));assertNull(owners.peek(b,1));
    }
    @Test void normalRecoveryPassCompletesModelAndAuthorizedUnitLeaveAfterOneCleanupFailure(){
        var attempts=new AtomicInteger();var unitLeaves=new AtomicInteger();
        var owners=new SourceLiveModelOwners<Object>(old->{if(attempts.incrementAndGet()==1)throw new IllegalStateException("controlled transient failure");});
        var key=key(new Object(),new Object(),1,UUID.randomUUID());owners.entityJoined(key);owners.borrow(key,1,g->new Object());
        owners.deferRetirement(key);
        var first=owners.retryPendingRetirements(k->{owners.remove(k);if(owners.actorForUuid(k.uuid())==null)unitLeaves.incrementAndGet();});
        assertEquals(1,first.size());assertEquals(1,owners.pendingRetirementCount());assertNull(owners.peek(key,1));assertEquals(0,unitLeaves.get());
        var second=owners.retryPendingRetirements(k->{owners.remove(k);if(owners.actorForUuid(k.uuid())==null)unitLeaves.incrementAndGet();});
        assertTrue(second.isEmpty());assertEquals(0,owners.size());assertEquals(0,owners.pendingRetirementCount());assertEquals(1,unitLeaves.get());
        owners.retryPendingRetirements(k->fail("completed leave must not run again"));assertEquals(2,attempts.get());
    }
    @Test void immediateRetirementCompletionRemovesItsOwnDeferredEventOnly(){
        var owners=new SourceLiveModelOwners<Object>(old->{});var key=key(new Object(),new Object(),1,UUID.randomUUID());
        owners.entityJoined(key);owners.borrow(key,1,g->new Object());owners.deferRetirement(key);owners.remove(key);owners.completeRetirement(key);
        assertEquals(0,owners.pendingRetirementCount());assertNull(owners.actorForUuid(key.uuid()));
    }
    @Test void actorsWithMinecraftLikeIdEqualityStillHaveDifferentLifetimes(){
        record Actor(int id){}
        var owners=new SourceLiveModelOwners<Object>(old->{});Object world=new Object();UUID uuid=UUID.randomUUID();
        var a=key(world,new Actor(1),1,uuid);var b=key(world,new Actor(1),1,uuid);
        assertEquals(a.actor(),b.actor());assertNotSame(a.actor(),b.actor());
        owners.entityJoined(a);owners.borrow(a,1,g->new Object());owners.entityJoined(b);owners.remove(a);
        assertSame(b.actor(),owners.actorForUuid(uuid));var live=owners.borrow(b,1,g->new Object());
        owners.remove(a);assertSame(live,owners.peek(b,1));
    }
}
