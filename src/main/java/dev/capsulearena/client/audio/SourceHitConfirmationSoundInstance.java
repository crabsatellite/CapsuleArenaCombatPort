package dev.capsulearena.client.audio;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.HitConfirmationSoundPayload;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Literal C4B500 hit-confirm producer. Gain=2/pan=.5 are native call arguments,
 * not a .5 second delay. MC/OpenAL gain clipping remains an explicit host adapter;
 * this is not Miles waveform parity or native client-predicted collision timing. */
public final class SourceHitConfirmationSoundInstance extends AbstractTickableSoundInstance implements SourceSharedSound2D.Voice,SourceSoundHostVoice.Buffered,Source2DSoundPreparation.Voice {
    public static final float NATIVE_GAIN = 2.0f, NATIVE_PAN = 0.5f;
    private static final SourceHitSoundPool<SourceSharedSound2D.Voice> POOL = SourceSharedSound2D.pool();
    private static final Map<SourceHitSoundCaller, Long> CALLER_HANDLES = new HashMap<>();
    private static final Map<UUID, Long> OWNER_SEQUENCES = new HashMap<>();
    private static final dev.capsulearena.combat.SourceCinematicContactSound.Cursor CINEMATIC_CURSOR=new dev.capsulearena.combat.SourceCinematicContactSound.Cursor();
    private static final Map<Channel, java.lang.ref.WeakReference<SourceHitConfirmationSoundInstance>> CHANNEL_OWNERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    public record SourceEvent(dev.capsulearena.combat.SourceHitSoundContact contact, String producer, String formId,
                              long dispatchGameTick, long dispatchNanos) { }
    public record ChannelStartObservation(boolean retiredAtCallback, boolean playbackRunningAfterFence,
                                          boolean predecessorPlaying, long observedAtNanos) { }
    private final SourceEvent sourceEvent;
    private final long handle;
    private final long requestedHandle;
    private final int sampleSlotIndex;
    private final Source2DSoundPreparation.Prepared prepared;
    @Override public Source2DSoundPreparation.Prepared preparedSource(){return prepared;}
    @Override public net.minecraft.client.sounds.WeighedSoundEvents resolve(net.minecraft.client.sounds.SoundManager manager){
        sound=prepared.sound();return prepared.resolve();
    }
    private volatile boolean samplePlaying = true, retired;
    private volatile Channel channel;
    private SourceSharedSound2D.Voice predecessor;
    private volatile ChannelStartObservation channelStartObservation;
    private final SourceSoundStartFence startFence = new SourceSoundStartFence();
    @Override public SourceSoundStartFence startFence() { return startFence; }
    public record HostRejectionObservation(String reason, long observedAtNanos) { }
    private volatile HostRejectionObservation hostRejectionObservation;
    public HostRejectionObservation hostRejectionObservation() { return hostRejectionObservation; }

    private SourceHitConfirmationSoundInstance(SoundEvent sound, SourceEvent event,
            SourceHitSoundPool.Slot<SourceSharedSound2D.Voice> slot,
            SourceSharedSound2D.Voice previous,long requested,Source2DSoundPreparation.Prepared prepared) {
        super(sound, SoundSource.NEUTRAL, prepared.random());
        this.prepared=prepared;this.sound=prepared.sound();
        sourceEvent = event; handle = slot.handle(); sampleSlotIndex = slot.index(); predecessor = previous;
        requestedHandle = requested;
        relative = true; attenuation = Attenuation.NONE; looping = false; pitch = 1; volume = NATIVE_GAIN;
        x = y = z = 0; // centered 2D sample, independent of muzzle/victim/camera distance
    }
    public SourceEvent sourceEvent() { return sourceEvent; }
    public long handle() { return handle; }
    public long requestedHandle() { return requestedHandle; }
    public int sampleSlotIndex() { return sampleSlotIndex; }
    public boolean retired() { return retired; }
    public boolean channelStarted() { return channelStartObservation != null; }
    public ChannelStartObservation channelStartObservation() { return channelStartObservation; }
    /** Only call on the audio executor, where OpenAL has its current context. */
    public boolean channelPlayingOnAudioThread() { return channel != null && channel.playing(); }
    @Override public boolean samplePendingOrPlaying() { return samplePlaying; }
    @Override public void retireSource() { retire(); }

    public static void receive(HitConfirmationSoundPayload contact) {
        var mc = Minecraft.getInstance();
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        if(contact.contactKey() instanceof dev.capsulearena.combat.OrdinaryContactKey key
                &&dev.capsulearena.combat.SourceCombatEventObservation.watches(key.targetUuid()))
            dev.capsulearena.combat.SourceCombatEventObservation.entity("client","confirmation-main-received",key.targetUuid(),key,null,
                    mc.level==null?-1:mc.level.getGameTime(),-1,0,java.util.Map.of("serverTick",contact.serverTick(),
                            "serverDispatchNanos",contact.serverDispatchNanos(),"sequence",contact.sequence(),"path",contact.sourcePath()));
        if (mc.level == null || mc.player == null
                || !(mc.player.getVehicle() instanceof UnitEntity owner)
                || owner.getId() != contact.ownerId() || !owner.getUUID().equals(contact.ownerUuid())) return;
        // Packet re-delivery is not another contact. Do not filename-dedup real multi-hit contacts.
        if(contact.contactKey()!=null){
            if(!dev.capsulearena.client.ActorContactPresentation.admit(contact.contactKey(),dev.capsulearena.combat.ActorContactPresentationLedger.Channel.SOUND))return;
        } else {
            if (contact.sequence() <= OWNER_SEQUENCES.getOrDefault(contact.ownerUuid(), 0L)) return;
            OWNER_SEQUENCES.put(contact.ownerUuid(), contact.sequence());
        }
        boolean terrain = contact.targetId() == HitConfirmationSoundPayload.TERRAIN_TARGET;
        var event = new SourceEvent(contact, terrain ? "missile-terrain-MSG2-2d-C4B500" : "weapon-contact-2d-C4B500",
                owner.getUnitId(), mc.level.getGameTime(), System.nanoTime());
        play(event, new SourceHitSoundCaller(contact.ownerUuid(), contact.callerUuid()), !terrain);
    }

    public record CinematicSubmission(boolean sourceAdmitted,String disposition,SourceHitConfirmationSoundInstance voice){}
    /** Real local OBS contact producer. No fake server payload or server-sequence
     * mutation, timer, queued retry, spatial sample, damage, or hurt event. */
    public static CinematicSubmission submitCinematic(UnitEntity owner,net.minecraft.world.entity.LivingEntity target,
            int weaponId,String path,dev.capsulearena.combat.SourceCinematicContactSound.Marker marker){
        var mc=Minecraft.getInstance();SourceSharedSound2D.requireSourceThread(mc.isSameThread());boolean local=owner!=null&&mc.player!=null&&mc.player.getVehicle()==owner;
        int kind=target instanceof UnitEntity?7:0;boolean extension=target!=null&&kind==0;
        if(mc.level==null||owner==null||target==null||owner.level()!=mc.level
                ||!dev.capsulearena.combat.SourceCinematicContactSound.admission(local,path,kind,extension))
            return new CinematicSubmission(false,"source-not-admitted",null);
        long sequence=CINEMATIC_CURSOR.admit(owner.getUUID(),marker,target.getId());
        if(sequence==0)return new CinematicSubmission(false,"duplicate-or-stale-cinematic-marker",null);
        var contact=new dev.capsulearena.combat.SourceCinematicContactSound.LocalContact(owner.getId(),owner.getUUID(),target.getId(),weaponId,sequence,path,extension,owner.getUUID(),kind,marker);
        var event=new SourceEvent(contact,"cinematic-OBS-contact-2d-C4B500",owner.getUnitId(),mc.level.getGameTime(),System.nanoTime());
        var voice=play(event,new SourceHitSoundCaller(owner.getUUID(),owner.getUUID()));
        return new CinematicSubmission(true,voice==null?"native-load-or-four-slot-admission-rejected":"source-request-dispatched",voice);
    }

    private static SourceHitConfirmationSoundInstance play(SourceEvent event,SourceHitSoundCaller caller){
        return play(event,caller,true);
    }
    public static CinematicSubmission submitCinematicDelivery(UnitEntity owner,java.util.UUID objectUuid,int objectId,
            int weaponId,String path,long sequence,long epoch,int releaseUpdate,int expiryUpdate){
        var mc=Minecraft.getInstance();SourceSharedSound2D.requireSourceThread(mc.isSameThread());boolean local=owner!=null&&mc.player!=null&&mc.player.getVehicle()==owner;
        if(mc.level==null||owner==null||owner.level()!=mc.level||!dev.capsulearena.combat.SourceCinematicDeliverySound.admission(local,path))
            return new CinematicSubmission(false,"source-type22-terminal-not-admitted",null);
        var contact=new dev.capsulearena.combat.SourceCinematicDeliverySound.Contact(owner.getId(),owner.getUUID(),weaponId,sequence,path,objectUuid,objectId,epoch,releaseUpdate,expiryUpdate);
        var event=new SourceEvent(contact,"cinematic-type22-MSG2-2d-C4B500",owner.getUnitId(),mc.level.getGameTime(),System.nanoTime());
        var voice=play(event,new SourceHitSoundCaller(owner.getUUID(),objectUuid),false);
        return new CinematicSubmission(true,voice==null?"native-load-or-four-slot-admission-rejected":"source-type22-terminal-request-dispatched",voice);
    }
    private static SourceHitConfirmationSoundInstance play(SourceEvent event,SourceHitSoundCaller caller,boolean retainedHandle){
        var mc=Minecraft.getInstance();var contact=event.contact();
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        String soundId = ObsEventProcessor.soundEventIdFromPath(contact.sourcePath());
        var sound = ModSounds.SOURCE_SOUNDS.get(soundId);
        if (sound == null) {if(retainedHandle)CALLER_HANDLES.put(caller,0L);return null;}
        var prepared=Source2DSoundPreparation.prepare(sound.get());
        if(prepared==null){if(retainedHandle)CALLER_HANDLES.put(caller,0L);return null;}
        long requested = retainedHandle?CALLER_HANDLES.getOrDefault(caller, 0L):0;
        var previousSlot = POOL.find(requested);
        SourceSharedSound2D.Voice previous = previousSlot == null ? null : previousSlot.voice();
        var slot = POOL.select(requested, contact.sourcePath(), SourceSharedSound2D.Voice::samplePendingOrPlaying, SourceSharedSound2D.Voice::retireSource);
        if (slot == null) { if(retainedHandle)CALLER_HANDLES.put(caller, 0L); return null; }
        var instance = new SourceHitConfirmationSoundInstance(sound.get(), event, slot, previous,requested,prepared);
        slot.bind(instance); if(retainedHandle)CALLER_HANDLES.put(caller, slot.handle());
        SourceSharedSound2D.playNow(instance, () -> mc.getSoundManager().play(instance));
        return instance;
    }

    private void retire() {
        retired = true; samplePlaying = false; stop();
        var mc = Minecraft.getInstance();
        if (mc.isSameThread()) mc.getSoundManager().stop(this);
        else mc.execute(() -> mc.getSoundManager().stop(this));
    }
    @Override public synchronized void onHostPlaybackRejected(String reason) {
        if (hostRejectionObservation != null) return;
        var observation = new HostRejectionObservation(reason, System.nanoTime()); retire();
        hostRejectionObservation = observation;
        startFence.hostRejected();
    }
    public static void onSoundSourceStarted(PlaySoundSourceEvent event) {
        observeChannelStart(event.getSound(), event.getChannel());
        SourceAcquiredSoundInstance.observeChannelStart(event.getSound(), event.getChannel());
    }
    public static void onStreamingSourceStarted(net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent event) {
        observeChannelStart(event.getSound(), event.getChannel());
        SourceAcquiredSoundInstance.observeChannelStart(event.getSound(), event.getChannel());
    }
    private static void observeChannelStart(net.minecraft.client.resources.sounds.SoundInstance sound, Channel channel) {
        if (!(sound instanceof SourceHitConfirmationSoundInstance instance)) return;
        instance.channel = channel;
        CHANNEL_OWNERS.put(channel, new java.lang.ref.WeakReference<>(instance));
        boolean cancelled = instance.retired;
        if (cancelled) { channel.stop(); instance.samplePlaying = false; }
        boolean previousPlaying = instance.predecessor != null && instance.predecessor.channelPlayingOnAudioThread();
        instance.predecessor = null;
        instance.channelStartObservation = new ChannelStartObservation(cancelled,
                channel.playing(), previousPlaying, System.nanoTime());
        instance.startFence.channelObserved();
    }
    public static void onChannelStopped(Channel channel, boolean destroyed) {
        var reference = destroyed ? CHANNEL_OWNERS.remove(channel) : CHANNEL_OWNERS.get(channel);
        var instance = reference == null ? null : reference.get();
        if (instance != null) instance.samplePlaying = false;
    }
    public static java.util.List<SourceHitSoundPool.Snapshot> samplePoolSnapshot() {
        return SourceSharedSound2D.snapshot();
    }
    public static void forgetOwner(UUID owner) {
        CALLER_HANDLES.keySet().removeIf(key -> key.creatorUuid().equals(owner)); OWNER_SEQUENCES.remove(owner);
        CINEMATIC_CURSOR.forget(owner);
        // The one-shot may finish after its actor is removed; scene teardown owns forced stop.
    }
    public static void forgetCaller(UUID caller) {
        CALLER_HANDLES.keySet().removeIf(key -> key.callerUuid().equals(caller));
    }
    /** Scene/resource teardown only; R or weapon selection must not reset the caller's handle. */
    public static void clearScene() {
        dev.capsulearena.client.ActorContactPresentation.clearScene();
        SourceSharedSound2D.clearScene();
        Source2DSoundPreparation.clearObservation();
        CALLER_HANDLES.clear(); OWNER_SEQUENCES.clear();
        SourceAcquiredSoundInstance.clearFunnelScene();
        SourceAttackRefusalSound.clearScene();
        CINEMATIC_CURSOR.clear();
    }
    @Override public boolean canPlaySound() { return !retired; }
    @Override public void tick() { }
}
