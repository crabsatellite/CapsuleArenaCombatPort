package dev.capsulearena.client.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsAnimationData;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;

/** Native default OBS Sound3D bounds, with an explicit host-engine gain adapter.
 * zoa_sound 100050E0 creates min=1000/max=3000; 10003700 rejects distance > max.
 * The packaged OBS corpus currently contains no VOLUME/VOLUME_DIST overrides.
 * Linear host gain is an adaptation, not original Miles DSP/waveform parity. */
public final class SourceObsSoundInstance extends AbstractTickableSoundInstance implements SourceSoundHostVoice.Buffered {
    public static final float MIN_RAW = 1000.0f, MAX_RAW = 3000.0f;
    public static final float MIN_BLOCKS = MIN_RAW / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    public static final float MAX_BLOCKS = MAX_RAW / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private volatile float nearBlocks;
    private volatile float farBlocks;
    private volatile float sourceVolume = 1.0f;
    private static final SourceSoundResources RESOURCES = new SourceSoundResources();
    private static final SourceSoundPool<SourceObsSoundInstance> POOL = new SourceSoundPool<>(SourceSoundPool.NATIVE_MAX_SLOTS);
    private static final java.util.Map<com.mojang.blaze3d.audio.Channel, java.lang.ref.WeakReference<SourceObsSoundInstance>> CHANNEL_OWNERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final SourceEvent sourceEvent;
    private SourceSoundResources.Identity resourceIdentity;
    private volatile SourceObsSoundInstance replacedVoice;
    private volatile boolean retired;
    private volatile String retireReason = "";
    private volatile com.mojang.blaze3d.audio.Channel channel;
    private volatile boolean started;
    private volatile boolean previousVoicePlayingAtStart;
    private volatile boolean samplePlaying;
    private int sampleSlotIndex = -1;
    public record ChannelStartObservation(boolean retiredAtCallback, boolean playbackRunningAfterFence,
                                          boolean predecessorPlaying, long observedAtNanos) {}
    private volatile ChannelStartObservation channelStartObservation;
    public record HostRejectionObservation(String reason, long observedAtNanos) { }
    private volatile HostRejectionObservation hostRejectionObservation;
    public HostRejectionObservation hostRejectionObservation() { return hostRejectionObservation; }
    public ChannelStartObservation channelStartObservation() { return channelStartObservation; }
    public int sampleSlotIndex() { return sampleSlotIndex; }
    public SourceSoundResources.Identity resourceIdentity() { return resourceIdentity; }
    public boolean retired() { return retired; }
    public String retireReason() { return retireReason; }
    public boolean channelStarted() { return started; }
    public boolean previousVoicePlayingAtStart() { return previousVoicePlayingAtStart; }
    public boolean samplePendingOrPlaying() { return samplePlaying; }
    /** Query only from the sound executor, where the OpenAL context is current. */
    public boolean channelPlayingOnAudioThread() { return channel != null && channel.playing(); }

    /** Immutable producer identity on the actual channel; never inferred from sound ID. */
    public record SourceEvent(int entityId, String modelOwner, String producer, String action, String animationPath,
                              int sourceFrame, int eventOrdinal, float previousFrame, float currentFrame,
                              long dispatchGameTick, long dispatchNanos, int actionSequence,
                              int reactionSequence, double x, double y, double z,
                              dev.capsulearena.combat.OrdinaryContactKey ordinaryContact) {
        public SourceEvent(int entityId,String modelOwner,String producer,String action,String animationPath,
                int sourceFrame,int eventOrdinal,float previousFrame,float currentFrame,long dispatchGameTick,long dispatchNanos,
                int actionSequence,int reactionSequence,double x,double y,double z) {
            this(entityId,modelOwner,producer,action,animationPath,sourceFrame,eventOrdinal,previousFrame,currentFrame,
                    dispatchGameTick,dispatchNanos,actionSequence,reactionSequence,x,y,z,null);
        }
    }
    public SourceEvent sourceEvent() { return sourceEvent; }

    /** Parameters on this actual channel, not inferred from creator or sound id. */
    public record SpatialParameters(float nearRaw, float farRaw, float sourceVolume) {}
    public SpatialParameters spatialParameters() {
        float worldScale = ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return new SpatialParameters(nearBlocks * worldScale, farBlocks * worldScale, sourceVolume);
    }

    private SourceObsSoundInstance(SoundEvent event, double x, double y, double z) {
        this(event, x, y, z, MIN_RAW, MAX_RAW);
    }

    private SourceObsSoundInstance(SoundEvent event, double x, double y, double z,
                                   float nearRaw, float farRaw) {
        this(event, x, y, z, nearRaw, farRaw, null);
    }

    private SourceObsSoundInstance(SoundEvent event, double x, double y, double z,
                                   float nearRaw, float farRaw, SourceEvent sourceEvent) {
        super(event, SoundSource.NEUTRAL, RandomSource.create());
        this.sourceEvent = sourceEvent;
        if (!Float.isFinite(nearRaw) || !Float.isFinite(farRaw)
                || nearRaw < 0.0f || farRaw <= nearRaw) {
            throw new IllegalArgumentException("invalid source sound distance bounds");
        }
        nearBlocks = nearRaw / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        farBlocks = farRaw / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        this.x=x;this.y=y;this.z=z;volume=1;pitch=1;looping=false;relative=false;
        attenuation=Attenuation.NONE; // avoid applying Minecraft's unrelated 16-block attenuation again
    }

    public static SourceObsSoundInstance play(SoundEvent event,double x,double y,double z) {
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null)return null;
        double distance=mc.gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x,y,z));
        if(distance>MAX_BLOCKS)return null;
        SourceObsSoundInstance instance = new SourceObsSoundInstance(event,x,y,z);
        mc.getSoundManager().play(instance);
        return instance;
    }

    /** Native immediate OBS dispatch, tagged before SoundEngine asynchronously starts the channel. */
    public static SourceObsSoundInstance play(SoundEvent event, double x, double y, double z,
                                              SourceEvent sourceEvent) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        double distance = mc.gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x,y,z));
        if (distance > MAX_BLOCKS) return null;
        var instance = new SourceObsSoundInstance(event, x, y, z, MIN_RAW, MAX_RAW, sourceEvent);
        mc.getSoundManager().play(instance);
        return instance;
    }

    /** Play a source sound with the exact native near/far bounds for its producer. */
    public static SourceObsSoundInstance play(SoundEvent event, double x, double y, double z,
                            float nearRaw, float farRaw) {
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null)return null;
        double distance=mc.gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x,y,z));
        double farBlocks = farRaw / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        if(distance>farBlocks)return null;
        SourceObsSoundInstance instance = new SourceObsSoundInstance(event,x,y,z,nearRaw,farRaw);
        mc.getSoundManager().play(instance);
        return instance;
    }

    private static SourceSoundPool.Slot<SourceObsSoundInstance> register(SourceSoundResources.Slot resource) {
        return resource == null ? null : POOL.register(resource.identity().allocationId(),
                instance -> instance.samplePlaying, instance -> instance.retire("sample-rebind"));
    }

    /** Immediate native replay on the first registered physical sample slot. */
    public static SourceObsSoundInstance playResource(SoundEvent event, double x, double y, double z,
            SourceEvent sourceEvent, ObsDataStore model, ObsAnimationData action, int localIndex) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        var resource = RESOURCES.resolve(sourceEvent.entityId(), sourceEvent.modelOwner(), model, action, localIndex);
        return playRegistered(event, x, y, z, sourceEvent, resource, null, null);
    }
    public record PreparedSoundPlay(long entityId,String owner,ObsDataStore store,ObsAnimationData action,int localIndex,
            dev.capsulearena.animation.obs.ObsResourceTable.Resource descriptor,SourceSoundResources.Identity identity,String soundId,SoundEvent event){}
    public static SourceObsSoundInstance playPreparedResource(PreparedSoundPlay prepared,double x,double y,double z,SourceEvent sourceEvent){
        if(prepared.entityId()!=sourceEvent.entityId()||!prepared.owner().equals(sourceEvent.modelOwner()))throw new IllegalStateException("foreign preflighted SOUND play");
        var resource=RESOURCES.requirePrepared(prepared.entityId(),prepared.owner(),prepared.store(),prepared.action(),prepared.localIndex());
        if(resource.identity()!=prepared.identity())throw new IllegalStateException("preflighted Sound3D identity changed");
        return playRegistered(prepared.event(),x,y,z,sourceEvent,resource,null,null);
    }

    public static SourceSoundResources.Identity prepareOwnedResource(long entityId, String owner, int fieldOffset, String path) {
        SourceAudioBufferWarmup.prepare(path);
        return RESOURCES.loadOwned(entityId, owner, fieldOffset, path).identity();
    }
    public static java.util.List<SourceSoundResources.Identity> prepareModelSoundTable(long entityId, String modelOwner, ObsDataStore model) {
        return RESOURCES.loadModelSoundTable(entityId, modelOwner, model);
    }
    public static java.util.List<SourceSoundResources.Identity> loadedModelSoundTable(long entityId, String modelOwner, ObsDataStore model) {
        return RESOURCES.modelTableSnapshot(entityId, modelOwner, model);
    }
    /** Read-only action-local model sound identity. Does not register/play an
     * OpenAL sample or observe/retire any asynchronous host voice. */
    public static SourceSoundResources.ModelSoundLookup inspectPreparedModelSound(long entityId,String owner,
            ObsDataStore model,ObsAnimationData action,int localIndex){
        return RESOURCES.inspectModelSound(entityId,owner,model,action,localIndex);
    }
    public static SourceSoundResources.Identity prepareModelSoundDescriptor(long entityId, String owner, ObsDataStore model,
            dev.capsulearena.animation.obs.ObsResourceTable.Resource descriptor) {
        SourceAudioBufferWarmup.prepare(descriptor.path());
        return RESOURCES.loadModelSoundDescriptor(entityId, owner, model, descriptor);
    }
    public static SourceObsSoundInstance playOwnedResource(SoundEvent event, double x, double y, double z,
            SourceEvent sourceEvent, int fieldOffset, String path, float nearRaw, float farRaw) {
        var resource = RESOURCES.loadOwned(sourceEvent.entityId(), sourceEvent.modelOwner(), fieldOffset, path);
        return playRegistered(event, x, y, z, sourceEvent, resource, nearRaw, farRaw);
    }

    static SourceObsSoundInstance playOwnedLoop(SoundEvent event, Vec3 position,
            SourceEvent sourceEvent, int fieldOffset, String path, float nearRaw, float farRaw) {
        var resource = RESOURCES.loadOwned(sourceEvent.entityId(), sourceEvent.modelOwner(), fieldOffset, path);
        return playRegistered(event, position.x, position.y, position.z, sourceEvent, resource, nearRaw, farRaw, true);
    }

    void follow(Vec3 position) {
        x = position.x;
        y = position.y;
        z = position.z;
    }

    private static SourceObsSoundInstance playRegistered(SoundEvent event, double x, double y, double z,
            SourceEvent sourceEvent, SourceSoundResources.Slot resource, Float nearRaw, Float farRaw) {
        return playRegistered(event, x, y, z, sourceEvent, resource, nearRaw, farRaw, false);
    }

    private static SourceObsSoundInstance playRegistered(SoundEvent event, double x, double y, double z,
            SourceEvent sourceEvent, SourceSoundResources.Slot resource, Float nearRaw, Float farRaw, boolean looping) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        var slot = register(resource);
        if (slot == null) {observeVoiceDecision(sourceEvent,"resource-or-pool-rejected",resource,-1);return null;} // native ThisEvent accepts type 0x30000 only
        // Native unit message2 explicitly SetVolumeDistance, but does not set
        // volume: preserve this physical sample's inherited volume parameter.
        if (nearRaw != null && farRaw != null) slot.setDistance(nearRaw, farRaw);
        // Set3DSoundPos precedes the distance-cull/start call, including culled replays.
        if (slot.voice() != null) { slot.voice().x = x; slot.voice().y = y; slot.voice().z = z; }
        double distance = mc.gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x,y,z));
        if (distance > slot.farRaw() / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK) {
            slot.clearId(); // native out-of-range clears +0x44 without starting a new sample
            observeVoiceDecision(sourceEvent,"distance-rejected",resource,slot.index());
            return null;
        }
        var instance = new SourceObsSoundInstance(event, x, y, z, slot.nearRaw(), slot.farRaw(), sourceEvent);
        instance.looping = looping;
        instance.resourceIdentity = resource.identity();
        instance.sampleSlotIndex = slot.index();
        instance.samplePlaying = true; // reserve while the host engine binds its asynchronous buffer
        instance.sourceVolume = slot.volume();
        instance.volume = slot.volume();
        instance.replacedVoice = slot.replace(instance);
        if (instance.replacedVoice != null) instance.replacedVoice.retire("sample-restart");
        observeVoiceDecision(sourceEvent,"sound-manager-play",resource,slot.index());
        mc.getSoundManager().play(instance);
        return instance;
    }

    private static void observeVoiceDecision(SourceEvent event,String disposition,SourceSoundResources.Slot resource,int slot){
        if(event==null||event.ordinaryContact()==null
                ||!dev.capsulearena.combat.SourceCombatEventObservation.watches(event.ordinaryContact().targetUuid()))return;
        dev.capsulearena.combat.SourceCombatEventObservation.entity("client","obs-voice-decision",event.ordinaryContact().targetUuid(),event.ordinaryContact(),null,
                event.dispatchGameTick(),-1,0,java.util.Map.of("disposition",disposition,"sourceEvent",event,
                        "resourceKnown",resource!=null,"poolSlot",slot));
    }

    /** ChildEvent registers the resource even when VOLUME precedes its first SOUND. */
    public static void setSoundVolume(long entityId, ObsDataStore model, ObsAnimationData action,
                                     int resourceIndex, float value) {
        setSoundVolume(entityId, "model", model, action, resourceIndex, value);
    }

    public static void setSoundVolume(long entityId, String modelOwner, ObsDataStore model, ObsAnimationData action,
                                     int resourceIndex, float value) {
        var slot = register(RESOURCES.resolve(entityId, modelOwner, model, action, resourceIndex));
        if (slot == null) return;
        slot.setVolume(value);
        SourceObsSoundInstance instance = slot.voice();
        if (instance != null) { instance.sourceVolume = slot.volume(); instance.volume = slot.volume(); }
    }

    public static void setSoundDistance(long entityId, ObsDataStore model, ObsAnimationData action, int resourceIndex,
                                        float nearRaw, float farRaw) {
        setSoundDistance(entityId, "model", model, action, resourceIndex, nearRaw, farRaw);
    }

    public static void setSoundDistance(long entityId, String modelOwner, ObsDataStore model, ObsAnimationData action, int resourceIndex,
                                        float nearRaw, float farRaw) {
        var slot = register(RESOURCES.resolve(entityId, modelOwner, model, action, resourceIndex));
        if (slot == null) return;
        slot.setDistance(nearRaw, farRaw);
        SourceObsSoundInstance instance = slot.voice();
        if (instance != null) {
            instance.nearBlocks = slot.nearRaw() / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
            instance.farBlocks = slot.farRaw() / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        }
    }

    private void retire(String reason) {
        retireReason = reason;
        retired = true;
        samplePlaying = false;
        stop();
        var mc = Minecraft.getInstance();
        if (mc.isSameThread()) mc.getSoundManager().stop(this);
        else mc.execute(() -> mc.getSoundManager().stop(this));
    }

    @Override public synchronized void onHostPlaybackRejected(String reason) {
        if (hostRejectionObservation != null) return;
        var observation = new HostRejectionObservation(reason, System.nanoTime());
        retire(reason); // completion belongs to this voice, never to its newly rebound successor
        hostRejectionObservation = observation; // publish only after the sample reservation is retired
    }

    /** Runs on the real audio executor. A late buffer completion must not revive a retired voice. */
    public static void onSoundSourceStarted(PlaySoundSourceEvent event) {
        observeChannelStart(event.getSound(), event.getChannel());
    }
    public static void onStreamingSourceStarted(net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent event) {
        observeChannelStart(event.getSound(), event.getChannel());
    }
    private static void observeChannelStart(net.minecraft.client.resources.sounds.SoundInstance sound,
                                            com.mojang.blaze3d.audio.Channel channel) {
        if (!(sound instanceof SourceObsSoundInstance instance)) return;
        instance.channel = channel;
        CHANNEL_OWNERS.put(channel, new java.lang.ref.WeakReference<>(instance));
        boolean retiredAtCallback = instance.retired;
        if (retiredAtCallback) {
            channel.stop();
            instance.samplePlaying = false;
        } else if (instance.replacedVoice != null && instance.replacedVoice.channel != null) {
            instance.previousVoicePlayingAtStart = instance.replacedVoice.channel.playing();
        }
        instance.replacedVoice = null; // no unbounded replay-chain retention
        instance.channelStartObservation = new ChannelStartObservation(retiredAtCallback,
                channel.playing(), instance.previousVoicePlayingAtStart, System.nanoTime());
        instance.started = true; // publish only after the actual sample/replay observation fence
    }

    /** Actual ChannelAccess sample completion/destruction, not a guessed file-duration timer. */
    public static void onChannelStopped(com.mojang.blaze3d.audio.Channel channel, boolean destroyed) {
        var ref = destroyed ? CHANNEL_OWNERS.remove(channel) : CHANNEL_OWNERS.get(channel);
        var instance = ref == null ? null : ref.get();
        if (instance != null) instance.samplePlaying = false;
    }

    public static void clearEntity(long entityId) {
        // Native CModelObs::Clear -> Release3DSound stops/ends only its resource voices.
        RESOURCES.releaseModels(entityId, identity -> POOL.releaseFirst(identity.allocationId(),
                instance -> instance.retire("resource-release")));
    }
    public static void releaseModelResources(long entityId, String owner, ObsDataStore model) {
        RESOURCES.releaseModel(entityId, owner, model, identity -> POOL.releaseFirst(identity.allocationId(),
                instance -> instance.retire("failed-model-resource-release")));
    }

    public static void releaseOwnedResources(long entityId, String owner) {
        RESOURCES.releaseOwned(entityId, owner, identity -> POOL.releaseFirst(identity.allocationId(),
                instance -> instance.retire("unit-resource-release")));
    }

    public static int trackedResourceCount(long entityId) {
        return RESOURCES.modelSize(entityId);
    }

    public static int trackedResourceCount() { return RESOURCES.modelSize(); }

    public static void releaseAllResources() {
        RESOURCES.releaseAll(identity -> POOL.releaseFirst(identity.allocationId(),
                instance -> instance.retire("resource-reload")));
    }
    public static long playingResourceVoiceCount() { return POOL.playingCount(instance -> instance.samplePlaying); }
    public static java.util.List<SourceSoundPool.Snapshot> samplePoolSnapshot() {
        return POOL.snapshot(instance -> instance.samplePlaying);
    }

    @Override public boolean canPlaySound() { return !retired; }
    @Override public void tick() {}
    @Override public float getVolume() {
        var mc=Minecraft.getInstance();
        double distance=mc.gameRenderer.getMainCamera().getPosition().distanceTo(new Vec3(x,y,z));
        return resolvedGain(distance,nearBlocks,farBlocks,volume,sourceVolume);
    }
    /** Actual application-point arithmetic, exposed before shared extraction. */
    public static float resolvedGain(double distance,float near,float far,float inheritedVolume,float sourceVolume){
        return dev.combatcontent.kernel.DistanceGain.linear(distance,near,far,inheritedVolume,sourceVolume);
    }
}
