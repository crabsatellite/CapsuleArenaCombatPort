package dev.capsulearena.showcase;

import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Passive physical-channel observation, never a sound player or filename
 * deduplicator. Listener order is serialized with the identity ledger. */
public final class PlaybackLifecycleLedger<C,S> {
    public record Playback<C,S>(long id,C channel,S sound,long startedNanos){}
    public record Event<C,S>(String event,Playback<C,S> playback,long observedNanos,String reason){}
    private final IdentityHashMap<C,Playback<C,S>> active=new IdentityHashMap<>();
    private final CopyOnWriteArrayList<Consumer<Event<C,S>>> observers=new CopyOnWriteArrayList<>();
    private final int maximum;
    private long sequence;
    private volatile String failure="";
    public PlaybackLifecycleLedger(int maximum){if(maximum<1)throw new IllegalArgumentException("positive channel bound required");this.maximum=maximum;}
    public synchronized AutoCloseable listen(Consumer<Event<C,S>> observer){
        observers.add(java.util.Objects.requireNonNull(observer));
        return ()->{synchronized(this){observers.remove(observer);if(observers.isEmpty())active.clear();}};
    }
    public boolean observing(){return !observers.isEmpty();}
    public String failure(){return failure;}
    public synchronized int activeCount(){return active.size();}
    public synchronized void clearFailure(){if(observing())throw new IllegalStateException("cannot reset a live observation");failure="";}
    public synchronized void started(C channel,S sound,boolean playing,long nanos){
        if(!observing())return;
        var previous=active.remove(channel);
        if(previous!=null)publish(new Event<>("stop",previous,nanos,"channel-rebound"));
        if(active.size()>=maximum){failure="physical channel observation bound exceeded";return;}
        var playback=new Playback<>(++sequence,java.util.Objects.requireNonNull(channel),java.util.Objects.requireNonNull(sound),nanos);
        if(playing)active.put(channel,playback);
        publish(new Event<>("play",playback,nanos,""));
        if(!playing)publish(new Event<>("stop",playback,nanos,"not-playing-at-source-event"));
    }
    public synchronized void stopped(C channel,String reason,long nanos){
        if(!observing())return;
        var playback=active.remove(channel);
        if(playback!=null)publish(new Event<>("stop",playback,nanos,reason));
    }
    private void publish(Event<C,S> event){
        for(var observer:observers)try{observer.accept(event);}catch(RuntimeException error){failure=error.toString();}
    }
}
