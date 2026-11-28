package dev.capsulearena.combat;

/** Independent CUnit EA0/EA4, not active E90 or custom E98. Fresh ordinary-MC
 * creation owns the source ctor's zero bank and admits no external writers.
 * Same-life persistence/import must provide knowledge explicitly. Future
 * persistent writers must enter through this owner, never a parallel mask. */
public final class SourcePersistentFeatureBank {
    public record Snapshot(long value,long knownMask){
        public Snapshot{
            if((value&~knownMask)!=0)throw new IllegalArgumentException("unobserved feature bits cannot carry a value");
        }
    }
    private long value,knownMask;
    private SourcePersistentFeatureBank(long value,long knownMask){restore(new Snapshot(value,knownMask));}
    public static SourcePersistentFeatureBank freshOrdinaryMc(){return new SourcePersistentFeatureBank(0,-1L);}
    public static SourcePersistentFeatureBank unobserved(){return new SourcePersistentFeatureBank(0,0);}
    public Snapshot snapshot(){return new Snapshot(value,knownMask);}
    public void restore(Snapshot snapshot){value=snapshot.value();knownMask=snapshot.knownMask();}
    public Boolean query(int feature){long bit=bit(feature);return (knownMask&bit)==0?null:(value&bit)!=0;}
    /** Native OR writer: observing one true bit does not invent other bits. */
    public void orKnown(int feature){long bit=bit(feature);value|=bit;knownMask|=bit;}
    /** Admission of an unobserved writer invalidates just its possible bits. */
    public void invalidate(long possiblyAffectedBits){knownMask&=~possiblyAffectedBits;value&=knownMask;}
    private static long bit(int feature){
        if(feature<1||feature>64)throw new IllegalArgumentException("native feature1..64 required");
        return 1L<<(feature-1);
    }
}
