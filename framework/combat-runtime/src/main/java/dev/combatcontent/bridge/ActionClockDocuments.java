package dev.combatcontent.bridge;

import dev.combatcontent.protocol.ActionDocument;
import dev.combatcontent.kernel.SampledActionClock;
import java.util.*;
import java.util.function.Function;

/** Pure protocol-to-execution bridge, shared by compatibility and authored actors. */
public final class ActionClockDocuments {
    private ActionClockDocuments(){}
    public static SampledActionClock.Definition<ActionDocument.Control> definition(ActionDocument document){return definition(document,Function.identity());}
    public static <P> SampledActionClock.Definition<P> definition(ActionDocument document,Function<ActionDocument.Control,P> metadata){
        Objects.requireNonNull(document);Objects.requireNonNull(metadata);var entries=new ArrayList<SampledActionClock.Instruction<P>>();
        for(var c:document.controls()){
            SampledActionClock.Operation op;
            if(c instanceof ActionDocument.Rate r)op=new SampledActionClock.Rate(r.value());
            else if(c instanceof ActionDocument.Gate g)op=new SampledActionClock.ResumeGate(g.steps(),g.suspend());
            else op=new SampledActionClock.Mark();
            entries.add(new SampledActionClock.Instruction<>(c.frame(),c.ordinal(),op,metadata.apply(c)));
        }
        var t=document.timing();return new SampledActionClock.Definition<>(document.terminalFrame(),new SampledActionClock.Timing(t.secondsPerStep(),t.framesPerSecond(),t.counterPeriod()),entries);
    }
}
