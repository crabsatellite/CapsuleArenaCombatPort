package dev.combatcontent.bridge;

import dev.combatcontent.protocol.*;
import dev.combatcontent.kernel.ReactionTimeline;
import java.util.function.Function;

/** Typed data bridge; payloads can retain adapter identities without exposing
 * source opcodes/labels to the shared lifecycle implementation. */
public final class ReactionDocuments {
    public static ReactionTimeline.Definition<ActionDocument.Control> definition(ReactionDocument reaction,ActionDocument action){return definition(reaction,action,Function.identity());}
    public static <P> ReactionTimeline.Definition<P> definition(ReactionDocument reaction,ActionDocument action,Function<ActionDocument.Control,P> payload){
        if(!reaction.action().equals(action.id()))throw new IllegalArgumentException("reaction/action identity differs");
        var clock=ActionClockDocuments.definition(action,c->new ReactionTimeline.Event<>(payload.apply(c),c instanceof ActionDocument.Signal signal&&signal.event().equals(reaction.pauseSignal())));
        return new ReactionTimeline.Definition<>(clock,reaction.holdSteps(),reaction.tailSteps(),reaction.resumeRate());
    }
    private ReactionDocuments(){}
}
