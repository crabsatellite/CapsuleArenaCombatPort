package dev.capsulearena.combat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Passive optional diagnostics. No observers means no observations or owned
 * gameplay state. Observers never supply animation, contact, network or audio
 * results. The opaque resource identity is local only, never a native pointer. */
public final class SourceCombatEventObservation {
    private SourceCombatEventObservation() {}
    public record Event(long ordinal,long nanos,String thread,String side,String stage,
            UUID subject,OrdinaryContactKey contact,Object resourceIdentity,
            long gameTick,int entityTick,int sourceStep,Map<String,Object> values) {
        public Event {values=Collections.unmodifiableMap(new LinkedHashMap<>(values));}
    }
    private static final CopyOnWriteArrayList<Subscription> OBSERVERS=new CopyOnWriteArrayList<>();
    private static final AtomicLong ORDINAL=new AtomicLong();
    public static final class Subscription implements AutoCloseable {
        private final Consumer<Event> sink;
        private final Set<UUID> subjects=ConcurrentHashMap.newKeySet();
        private final Map<Integer,Object> effects=new ConcurrentHashMap<>();
        private final AtomicInteger failures=new AtomicInteger();
        private volatile boolean closed;
        private Subscription(Consumer<Event> sink){this.sink=java.util.Objects.requireNonNull(sink);}
        public void watch(UUID subject){if(closed)throw new IllegalStateException("closed observation");subjects.add(java.util.Objects.requireNonNull(subject));}
        public void watchEffect(int id,Object instance){if(closed)throw new IllegalStateException("closed observation");effects.put(id,java.util.Objects.requireNonNull(instance));}
        public int failures(){return failures.get();}
        private boolean watches(UUID subject){return !closed&&subject!=null&&subjects.contains(subject);}
        private boolean watchesEffect(int id,Object instance){return !closed&&instance!=null&&effects.get(id)==instance;}
        @Override public void close(){closed=true;OBSERVERS.remove(this);subjects.clear();effects.clear();}
    }
    public static Subscription observe(Consumer<Event> sink){var value=new Subscription(sink);OBSERVERS.add(value);return value;}
    public static boolean enabled(){return !OBSERVERS.isEmpty();}
    public static boolean watches(UUID subject){for(var observer:OBSERVERS)if(observer.watches(subject))return true;return false;}
    public static boolean watchesEffect(int id,Object instance){for(var observer:OBSERVERS)if(observer.watchesEffect(id,instance))return true;return false;}
    public static void entity(String side,String stage,UUID subject,OrdinaryContactKey contact,Object resource,
            long gameTick,int entityTick,int sourceStep,Map<String,Object> values){
        if(!watches(subject))return;
        var event=new Event(ORDINAL.incrementAndGet(),System.nanoTime(),Thread.currentThread().getName(),
                side,stage,subject,contact,resource,gameTick,entityTick,sourceStep,values);
        for(var observer:OBSERVERS)if(observer.watches(subject))deliver(observer,event);
    }
    public static void effect(String stage,int id,Object instance,long gameTick,Map<String,Object> values){
        if(!watchesEffect(id,instance))return;
        var event=new Event(ORDINAL.incrementAndGet(),System.nanoTime(),Thread.currentThread().getName(),
                "client",stage,null,null,instance,gameTick,-1,0,values);
        for(var observer:OBSERVERS)if(observer.watchesEffect(id,instance))deliver(observer,event);
    }
    private static void deliver(Subscription observer,Event event){
        try{observer.sink.accept(event);}catch(Throwable error){observer.failures.incrementAndGet();}
    }
}
