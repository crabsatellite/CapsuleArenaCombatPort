package dev.capsulearena.vfx;

/** Current original client CEffect queue clock (0x00BFE7C0), distinct from logical updates. */
public final class SourceEffectRenderClock {
    public static final float MAXIMUM_STEP_SECONDS=0.2f;
    private SourceEffectRenderClock(){}
    @FunctionalInterface public interface SimulationStep { boolean advance(float seconds); }

    /** Preserves the final zero remainder call and source early-termination rule. */
    public static int advance(float renderSeconds,float sourceOpacity,SimulationStep simulation){
        if(!Float.isFinite(renderSeconds)||renderSeconds<0||!Float.isFinite(sourceOpacity))
            throw new IllegalArgumentException("finite nonnegative render time and finite source opacity required");
        if(sourceOpacity<=0)return 0;
        int calls=0;boolean alive=true;float remaining=renderSeconds;
        while(remaining>=MAXIMUM_STEP_SECONDS&&alive){
            alive=simulation.advance(MAXIMUM_STEP_SECONDS);calls++;
            remaining-=MAXIMUM_STEP_SECONDS;
        }
        if(alive){simulation.advance(remaining);calls++;}
        return calls;
    }
}
