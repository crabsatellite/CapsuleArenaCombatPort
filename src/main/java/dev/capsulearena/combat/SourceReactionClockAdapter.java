package dev.capsulearena.combat;

import dev.combatcontent.protocol.*;
import dev.combatcontent.bridge.ReactionDocuments;
import dev.combatcontent.kernel.ReactionTimeline;
import java.util.*;

/** Private recovered-data mapping: native event numbers/defaults never become
 * shared lifecycle vocabulary. Existing original profile remains provenance. */
final class SourceReactionClockAdapter {
    private static final ContentId PAUSE=new ContentId("compat:reaction_pause");
    private record Key(SourceActionTiming.Profile controls,int frames){}
    private static final Map<Key,ReactionTimeline.Definition<SourceActionTiming.Control>> CACHE=new LinkedHashMap<>(256,.75f,true);
    static ReactionTimeline.Definition<SourceActionTiming.Control> definition(SourceReactionTimeline.Profile profile){
        // Immutable semantic key: never key the cache by the mutable Gson lists
        // in the recovered library. Eviction cannot reset a live clock.
        var key=new Key(profile.sourceControls(),profile.frames());synchronized(CACHE){var found=CACHE.get(key);if(found!=null)return found;}
        var source=key.controls().controls();var controls=new ArrayList<ActionDocument.Control>();var payloads=new HashMap<String,SourceActionTiming.Control>();
        for(var c:source){
            if(c.type()==17)controls.add(new ActionDocument.Rate(c.frame(),c.ordinal(),c.value()));
            else controls.add(new ActionDocument.Signal(c.frame(),c.ordinal(),pause(c)?PAUSE:new ContentId("compat:reaction_observation"),Map.of()));
            payloads.put(c.frame()+"/"+c.ordinal(),c);
        }
        String digest=FolderPack.sha256(key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var action=new ActionDocument(new ContentId("compat:reaction_action/"+digest),profile.frames()-1,new ActionDocument.Timing(SourceActionClockAdapter.TIMING.secondsPerStep(),SourceActionClockAdapter.TIMING.framesPerSecond(),SourceActionClockAdapter.TIMING.counterPeriod()),controls);
        var reaction=new ReactionDocument(new ContentId("compat:reaction/"+digest),action.id(),PAUSE,SourceReactionTimeline.HOLD_UPDATES,SourceReactionTimeline.TAIL_UPDATES,1);
        var definition=ReactionDocuments.definition(reaction,action,c->Objects.requireNonNull(payloads.get(c.frame()+"/"+c.ordinal())));
        synchronized(CACHE){var found=CACHE.get(key);if(found!=null)return found;CACHE.put(key,definition);while(CACHE.size()>256)CACHE.remove(CACHE.keySet().iterator().next());}
        return definition;
    }
    static boolean pause(SourceActionTiming.Control c){return c.type()==12&&c.message()==4;}
    static SourceReactionTimeline.Stage stage(ReactionTimeline.Stage stage){return SourceReactionTimeline.Stage.valueOf(stage.name());}
    static SourceReactionTimeline.MoveRequest request(ReactionTimeline.Request request){return switch(request){case NONE->SourceReactionTimeline.MoveRequest.NONE;case COMPLETE->SourceReactionTimeline.MoveRequest.WAIT;case RESUME->SourceReactionTimeline.MoveRequest.GETUP;};}
    static SourceReactionTimeline.Sample sample(ReactionTimeline.Sample sample){return new SourceReactionTimeline.Sample(stage(sample.stage()),sample.updates(),sample.frame(),sample.rate(),sample.holdUpdates(),sample.resumeUpdate(),sample.tailUpdates(),sample.statusCounter());}
    private SourceReactionClockAdapter(){}
}
