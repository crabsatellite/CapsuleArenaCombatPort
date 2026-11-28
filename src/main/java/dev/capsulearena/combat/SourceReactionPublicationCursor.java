package dev.capsulearena.combat;

import java.util.Objects;
import java.util.UUID;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** Server handoff high-water, not a replay queue. Only the actual return from
 * producer.finish/abort may advance it. A missing unpublishable scalar has no
 * safe generation and permanently quarantines this producer stream. */
public final class SourceReactionPublicationCursor {
    public enum Result { NONE, LIVE, STREAM_FAULT }
    private final UUID actor,stream;
    private long lastSerial,suppressedThrough;
    private StreamFailure failure;
    private long failureTick;
    private int failureEntityTick;
    public SourceReactionPublicationCursor(UUID actor,UUID stream){this.actor=Objects.requireNonNull(actor);this.stream=Objects.requireNonNull(stream);}
    public long highWater(){return lastSerial;}
    public boolean faulted(){return failure!=null;}
    public Result handoff(Batch returned,Failure unpublishable){
        if(unpublishable!=null&&!faulted()){
            failure=actor.equals(unpublishable.actorUuid())&&stream.equals(unpublishable.streamId())?StreamFailure.UNPUBLISHABLE_MODEL:StreamFailure.HANDOFF_DISCONTIGUOUS;
            failureTick=unpublishable.gameTick();failureEntityTick=Math.max(0,unpublishable.entityTick());
        }
        if(faulted())return Result.STREAM_FAULT;
        if(returned==null)return Result.NONE;
        if(!actor.equals(returned.actorUuid())||!stream.equals(returned.streamId())||lastSerial==Long.MAX_VALUE||returned.publicationSerial()!=lastSerial+1){
            failure=StreamFailure.HANDOFF_DISCONTIGUOUS;failureTick=returned.gameTick();failureEntityTick=returned.entityTick();return Result.STREAM_FAULT;
        }
        lastSerial=returned.publicationSerial();if(!returned.complete())suppressedThrough=Math.max(suppressedThrough,returned.finalState().generation());return Result.LIVE;
    }
    public Baseline baseline(Header header,FinalState current){
        owner(header);return new Baseline(header,lastSerial,faulted()?Health.STREAM_FAULTED:suppressedThrough>0?Health.GENERATION_SUPPRESSED:Health.HEALTHY,faulted()?0:suppressedThrough,current);
    }
    public StreamFault barrier(Header header){owner(header);if(!faulted())throw new IllegalStateException("healthy stream has no barrier");return new StreamFault(header,lastSerial,failureTick,failureEntityTick,failure);}
    private void owner(Header header){if(!actor.equals(header.actorUuid())||!stream.equals(header.streamId()))throw new IllegalArgumentException("publication owner differs");}
}
