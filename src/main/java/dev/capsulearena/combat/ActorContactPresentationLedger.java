package dev.capsulearena.combat;

import java.util.EnumSet;
import java.util.LinkedHashMap;

/** Scene-owned exact-key presentation admission. Different channels of one
 * contact remain distinct. No filename, time, numeric-ID or maximum-sequence
 * heuristic; out-of-order contacts cannot swallow one another. This bounded
 * MC transport window is not a native replay/prediction timing claim. */
public final class ActorContactPresentationLedger {
    public enum Channel { SOUND, WORD, TRACE, IMPACT }
    private final int capacity;
    private final LinkedHashMap<ContactIdentity,EnumSet<Channel>> entries=new LinkedHashMap<>();
    public ActorContactPresentationLedger(int capacity){
        if(capacity<=0)throw new IllegalArgumentException("positive contact window required");this.capacity=capacity;
    }
    public boolean admit(ContactIdentity key,Channel channel){
        if(key==null)return true; // explicitly unkeyed legacy/other-family producer
        if(channel==null)throw new IllegalArgumentException("presentation channel required");
        var channels=entries.get(key);
        if(channels==null){
            if(entries.size()==capacity)entries.remove(entries.keySet().iterator().next());
            channels=EnumSet.noneOf(Channel.class);entries.put(key,channels);
        }
        return channels.add(channel);
    }
    public void clear(){entries.clear();}
    public int size(){return entries.size();}
}
