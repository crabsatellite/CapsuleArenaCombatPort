package dev.capsulearena.movement;

/** Unit D39/D3C/D40, not held Guard. Rebuild changes duration only. Start is an
 * explicit native game-ready/event7 boundary; no loadout change invents it. */
public final class SourceCustomGaugeLock {
    private Integer durationMilliseconds=0;
    private Integer latch=0;
    private Integer deadline=0;
    public void rebuild(Integer duration){durationMilliseconds=duration;}
    public Integer durationMilliseconds(){return durationMilliseconds;}
    public Integer latch(){return latch;}
    public Integer deadline(){return deadline;}
    /** Explicit same-life persistence/import knowledge, never a duration reset. */
    public void restoreState(Integer restoredLatch,Integer restoredDeadline){
        if(restoredLatch!=null&&(restoredLatch<0||restoredLatch>255))
            throw new IllegalArgumentException("literal D39 byte or unknown required");
        latch=restoredLatch;deadline=restoredDeadline;
    }
    public void start(int timeGetTime32){
        if(durationMilliseconds==null){latch=deadline=null;return;}
        if(durationMilliseconds!=0){deadline=timeGetTime32+durationMilliseconds;latch=1;}
    }
    public void expire(int timeGetTime32){
        // Native CMP/JAE uses ordinary unsigned DWORD order, including its
        // wraparound behavior. Equality is not expiry; no elapsed-time rewrite.
        if(latch!=null&&latch==1&&deadline!=null&&Integer.compareUnsigned(deadline,timeGetTime32)<0)latch=0;
    }
}
