package dev.capsulearena.client.renderer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.client.render.SourceLiveModelOwners;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.vfx.ArenaEffectManager;

/** Client world/entity owner of the real legacy model state. No extra clock,
 * no pose evaluation and no reaction-journal dispatch occur in this service. */
public final class SourceLiveUnitModelRegistry {
    private static final org.slf4j.Logger LOGGER=com.mojang.logging.LogUtils.getLogger();
    private static long cleanupFailures;
    private static final SourceLiveModelOwners<SourceLiveUnitModelState> OWNERS=
            new SourceLiveModelOwners<>(owner->cleanup(owner.key().id()));
    private SourceLiveUnitModelRegistry(){}
    private static SourceLiveModelOwners.Key key(UnitEntity actor){return new SourceLiveModelOwners.Key(
            actor.level(),actor,actor.getId(),actor.getUUID());}
    static boolean canRender(UnitEntity actor) {
        requireMain();
        var current = Minecraft.getInstance().level;
        return current != null && actor.level() == current && !actor.isRemoved()
                && current.getEntity(actor.getId()) == actor
                && (OWNERS.world() != current || !OWNERS.hasJoinedReplacement(key(actor)));
    }
    static SourceLiveUnitModelState borrow(UnitEntity actor){
        requireMain();var current=Minecraft.getInstance().level;
        if(current==null||actor.level()!=current)throw new IllegalStateException("live model actor is not in the current client world");
        synchronizeWorld(current);var epoch=SourceLiveModelAssetEpoch.current();
        return OWNERS.borrow(key(actor),epoch,generation->{var state=new SourceLiveUnitModelState(generation,epoch);
            state.entityUuid=actor.getUUID();state.lastShieldCrashSequence=actor.getSourceShieldCrashSequence();return state;}).state();
    }
    static SourceLiveUnitModelState peek(UnitEntity actor){
        requireMain();if(actor==null||actor.level()!=Minecraft.getInstance().level)return null;
        var owner=OWNERS.peek(key(actor),SourceLiveModelAssetEpoch.current());return owner==null?null:owner.state();
    }
    public static void entityJoined(UnitEntity actor){requireMain();if(actor.level()==Minecraft.getInstance().level){
        synchronizeWorld(Minecraft.getInstance().level);OWNERS.entityJoined(key(actor));}}
    public static void entityLeft(UnitEntity actor){
        requireMain();var identity=key(actor);
        OWNERS.deferRetirement(identity);
        try{retireAndFinalize(identity);OWNERS.completeRetirement(identity);}catch(RuntimeException failure){recordFailure(identity,failure);}
    }
    private static void retireAndFinalize(SourceLiveModelOwners.Key identity){
        var actor=(UnitEntity)identity.actor();var result=OWNERS.remove(identity);
        if(result==SourceLiveModelOwners.Removal.STALE){
            // A different old UUID may still release its own unit-audio lease;
            // a reused UUID must not retire the replacement's live audio bank.
            if(OWNERS.world()!=actor.level()||OWNERS.actorForUuid(actor.getUUID())!=null)return;
        }
        if(result==SourceLiveModelOwners.Removal.ABSENT)cleanup(actor.getId());
        // Joined identity protects an unready replacement before its first
        // borrow, even when this call actually retired the old model owner.
        if(OWNERS.actorForUuid(actor.getUUID())!=null)return;
        dev.capsulearena.client.SourceReactionClientRuntime.entityLeft(actor);
        SourceUnitAudio.onRemoved(actor);
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.forgetOwner(actor.getUUID());
    }
    static void retireDestroyedOwner(UnitEntity actor){
        requireMain();var state=peek(actor);
        if(state==null||!state.destroyed)throw new IllegalStateException("only the existing destroyed model tombstone may be forgotten");
        OWNERS.forgetDestroyed(key(actor));
    }
    public static void tick(){requireMain();retryRetirements();synchronizeWorld(Minecraft.getInstance().level);}
    private static void retryRetirements(){for(var failed:OWNERS.retryPendingRetirements(SourceLiveUnitModelRegistry::retireAndFinalize))
        recordFailure(failed.key(),failed.failure());}
    private static void recordFailure(SourceLiveModelOwners.Key identity,RuntimeException failure){
        cleanupFailures++;LOGGER.error("Live model retirement failed; retained for next client recovery pass actor={} id={}",identity.uuid(),identity.id(),failure);
    }
    public static void synchronizeWorld(ClientLevel level){
        requireMain();Object previous=OWNERS.world();if(previous==level)return;
        OWNERS.synchronizeWorld(level);
        if(previous!=null)SourceUnitAudio.clearAll();
    }
    public static void close(){requireMain();retryRetirements();synchronizeWorld(null);}
    private static void cleanup(int entityId){
        ObsEventProcessor.clearSoundTelemetry(entityId);
        MechVfx.clearCache(entityId);ArenaEffectManager.getInstance().cleanup(entityId);
        UnitMeshRenderer.clearModelTelemetry(entityId);
    }
    public record Probe(long worldGeneration,long ownerGeneration,long models,long animations,long definitions,
            int formBanks,boolean poseAllocated,boolean bindingAllocated){}
    public static Probe inspect(UnitEntity actor){
        var state=peek(actor);return state==null?null:new Probe(OWNERS.worldGeneration(),state.ownerGeneration,
                state.assetEpoch.models(),state.assetEpoch.animations(),state.assetEpoch.definitions(),
                state.formAppearance.size(),state.pose!=null,state.binding!=null);
    }
    public static int size(){requireMain();return OWNERS.size();}
    public static int pendingRetirements(){requireMain();return OWNERS.pendingRetirementCount();}
    public static long cleanupFailures(){requireMain();return cleanupFailures;}
    private static void requireMain(){if(!Minecraft.getInstance().isSameThread())throw new IllegalStateException("live model lifetime is client-main owned");}
}
