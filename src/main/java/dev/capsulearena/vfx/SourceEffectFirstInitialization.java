package dev.capsulearena.vfx;

/** Complete BFE8A0 first-init admission and common-range order.
 * The owning effect executes TruthUpdate(.001) after applying this result.
 * No source random draws occur merely by constructing this controller.
 */
public final class SourceEffectFirstInitialization {
    public static final float FIRST_TRUTH_UPDATE_SECONDS=.001f;
    private boolean initialized;
    private Initialization admitted;
    public record Initialization(SourceParticleVelocityDirection.Vector offset,float countdown,
                                 int randomBefore,int randomAfterRanges){}
    public Initialization begin(SourceCrtRandom random,float[] offsetRange,float[] timeRange){
        if(initialized)return null;
        // The native latch is written before range helpers and recursive update.
        initialized=true;
        int before=random.state();
        var offset=random.vector(offsetRange);
        float countdown=random.range(timeRange[0],timeRange[1]);
        admitted=new Initialization(offset,countdown,before,random.state());
        return admitted;
    }
    public boolean initialized(){return initialized;}
    public Initialization admitted(){return admitted;}
    /** A native oracle may explicitly supply +12D=1; never a production shortcut. */
    void restoreInitializedOracleFixture(){initialized=true;}
}
