package dev.capsulearena.combat;

import java.util.Objects;
import java.util.UUID;
import dev.capsulearena.movement.MovementState;

/** Explicit Minecraft adapter protocol; not recovered original network fields.
 * Baselines reconcile current state only and never contain MODEL history. */
public sealed interface SourceReactionWireEnvelope permits SourceReactionWireEnvelope.Baseline,
        SourceReactionWireEnvelope.Live,SourceReactionWireEnvelope.StreamFault {
    int WIRE_FORMAT=3,MAX_BYTES=32*1024;
    Header header();
    record Header(long worldRoute,int actorId,UUID actorUuid,UUID streamId,long trackingEpoch){
        public Header {
            if(worldRoute<=0||actorId<0||trackingEpoch<=0)throw new IllegalArgumentException("invalid reaction route identity");
            Objects.requireNonNull(actorUuid);Objects.requireNonNull(streamId);
        }
    }
    enum Health { HEALTHY, GENERATION_SUPPRESSED, STREAM_FAULTED }
    enum StreamFailure { UNPUBLISHABLE_MODEL, HANDOFF_DISCONTIGUOUS }
    record Baseline(Header header,long highWaterSerial,Health health,long suppressedThroughGeneration,
            SourceReactionModelJournal.FinalState current) implements SourceReactionWireEnvelope {
        public Baseline {
            Objects.requireNonNull(header);Objects.requireNonNull(health);validateFinal(current);
            if(highWaterSerial<0||suppressedThroughGeneration<0
                    ||health==Health.GENERATION_SUPPRESSED&&(suppressedThroughGeneration==0||suppressedThroughGeneration>current.generation())
                    ||health!=Health.GENERATION_SUPPRESSED&&suppressedThroughGeneration!=0)
                throw new IllegalArgumentException("invalid tracking baseline");
        }
    }
    record Live(Header header,SourceReactionModelJournal.Batch batch) implements SourceReactionWireEnvelope {
        public Live {
            Objects.requireNonNull(header);Objects.requireNonNull(batch);validateFinal(batch.finalState());
            if(!header.actorUuid().equals(batch.actorUuid())||!header.streamId().equals(batch.streamId()))
                throw new IllegalArgumentException("reaction batch route owner differs");
            for(var w:batch.windows())if(w.contact()!=null&&!header.actorUuid().equals(w.contact().targetUuid()))
                throw new IllegalArgumentException("reaction contact target differs");
            for(var command:batch.commands())if(command.contact()!=null&&!header.actorUuid().equals(command.contact().targetUuid()))
                throw new IllegalArgumentException("reaction command contact target differs");
        }
    }
    /** Whole-stream barrier. Diagnostics/exceptions and stale final scalars
     * are intentionally not serialized as if they were a safe current state. */
    record StreamFault(Header header,long lastGoodSerial,long failureGameTick,int failureEntityTick,
            StreamFailure failure) implements SourceReactionWireEnvelope {
        public StreamFault {
            Objects.requireNonNull(header);Objects.requireNonNull(failure);
            if(lastGoodSerial<0||failureEntityTick<0)throw new IllegalArgumentException("invalid stream fault identity");
        }
    }
    static void validateFinal(SourceReactionModelJournal.FinalState state){
        Objects.requireNonNull(state);
        if(java.util.Arrays.stream(MovementState.values()).noneMatch(s->s.getStateId()==state.movementStateRaw()))
            throw new IllegalArgumentException("unknown movement scalar");
        if(state.unitStatusRaw()!=null&&SourceUnitHurtState.fromSourceRaw(state.unitStatusRaw())==SourceUnitHurtState.UNKNOWN)
            throw new IllegalArgumentException("unknown status is encoded as absent");
        if(state.clockPresent()){
            var s=state.sample();
            Objects.requireNonNull(s.stage());
            if(s.updates()<0||s.frame()<0||s.frame()>state.profile().frames()-1f||s.rate()<0||s.holdUpdates()<0
                    ||s.resumeUpdate()<-1||s.tailUpdates()<-1||s.opacityCounter()<0)
                throw new IllegalArgumentException("invalid reaction final scalar domain");
        }
    }
}
