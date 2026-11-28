package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;

/** Ordinary6D6490 -> 6D4CC0 -> 6D5BB0 vertical writes in the existing
 * three-source-update adapter. Contexts are sampled after their own MOVE update,
 * not reconstructed from the MC tick's final movement state. World collision and
 * the original variable caller remain separate. */
public final class SourceReleasedJumpMotion {
    private SourceReleasedJumpMotion() {}
    public record Step(int sourceUpdateInMinecraftTick,
                       SourceJumpCurve.ReleasedContext context,
                       float previousSourceStep, float sourceStep,
                       float requestedDisplacementRaw) {}
    public record Tick(float initialSourceStep, float finalSourceStep,
                       double minecraftDelta, List<Step> steps) {
        public Tick { steps=List.copyOf(steps); }
    }

    public static Tick resolve(float initialStep, List<SourceJumpCurve.ReleasedContext> contexts) {
        if(!Float.isFinite(initialStep)||contexts==null||contexts.size()!=3)
            throw new IllegalArgumentException("three actual source contexts and finite vertical carrier required");
        float step=initialStep;double raw=0;var receipts=new ArrayList<Step>(3);
        for(int i=0;i<3;i++) {
            var context=contexts.get(i);
            if(context==null||!Float.isFinite(context.gravityScale())||!Float.isFinite(context.diveScale()))
                throw new IllegalArgumentException("missing/nonfinite source gravity context");
            float before=step;step=SourceJumpCurve.sourceReleasedVerticalStep(step,context);
            // In water, 6D5BB0 scales a falling step while the unit is wholly under the surface.
            float displacement=SourceJumpCurve.waterStep(step,context,true);
            // Unlike JUMP STOP/6D5240, ordinary6D5BB0 suppresses the terrain
            // C0/C4 projection while Dive+C8 is latched.
            if(!context.diveLatched()&&(context.terrainFlags()&0x500)!=0&&step<0)displacement*=.2f;
            // MOVE+14C is TagWait. Acceleration has already run, but this
            // integration routine returns without its model position write.
            if(context.movementState()==0x10)displacement=0;
            raw+=displacement;receipts.add(new Step(i+1,context,before,step,displacement));
        }
        return new Tick(initialStep,step,raw/SourceJumpCurve.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK,receipts);
    }
}
