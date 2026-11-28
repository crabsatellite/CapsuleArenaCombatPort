package dev.capsulearena.client.audio;

import java.util.UUID;

/** One native attack FSM's retained BB8 handle. Autonomous actor FSMs are
 * separate callers even when their creator and sound filename are identical. */
public record SourceHitSoundCaller(UUID creatorUuid, UUID callerUuid) {
    public SourceHitSoundCaller {
        if(creatorUuid==null||callerUuid==null)throw new IllegalArgumentException("missing native hit-sound caller identity");
    }
}
