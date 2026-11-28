package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;

/** Three literal model updates, not one MC proximity hit. All self position
 * events of an update precede its message consumers, as CModelObs/ComboUpdate do. */
public final class SourceRushActionCursor {
    public record Step(int sourceUpdate,float frame,float rate,float forwardRaw,List<SourceActionTiming.Message> messages) {}
    private final SourceActionTiming.Plan plan;
    private int update,nextMotion,nextMessage;
    public SourceRushActionCursor(SourceActionTiming.Plan plan) {
        if(plan==null||plan.delayedFrames().isEmpty())throw new IllegalArgumentException("missing sampled rush source clock");
        this.plan=plan;
    }
    public List<Step> advanceMinecraftTick() {
        var result=new ArrayList<Step>();
        for(int i=0;i<3&&update<plan.terminalSourceUpdate();i++) {
            update++;float forward=0;
            while(nextMotion<plan.motions().size()&&plan.motions().get(nextMotion).sourceUpdate()<=update) {
                var motion=plan.motions().get(nextMotion++);
                if(motion.type()!=15)throw new IllegalStateException("unrecovered rush axis");
                forward+=motion.distanceRaw();
            }
            var messages=new ArrayList<SourceActionTiming.Message>();
            var consumedTypes = new java.util.HashSet<Integer>();
            while(nextMessage<plan.messages().size()&&plan.messages().get(nextMessage).sourceUpdate()<=update) {
                var message = plan.messages().get(nextMessage++);
                // 6C02C0 breaks at the first matching type1/type5 in this
                // model update. Preserve declarations in the plan, not extra queries.
                if (consumedTypes.add(message.value())) messages.add(message);
            }
            result.add(new Step(update,plan.delayedFrameAtSourceUpdates(update),plan.delayedRateAtSourceUpdates(update),forward,List.copyOf(messages)));
        }
        return List.copyOf(result);
    }
    public int sourceUpdate(){return update;}
}
