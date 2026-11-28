package dev.capsulearena.client.audio;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import dev.capsulearena.ModSounds;
import java.util.Map;

/** No-retained-handle C4B500 voice, shared by acquisition and funnel init.
 * The historical acquisition API remains stable; both producers use the same
 * four samples, host preparation, start fence and channel lifecycle. */
public final class SourceAcquiredSoundInstance extends AbstractTickableSoundInstance implements SourceSharedSound2D.Voice,SourceSoundHostVoice.Buffered,Source2DSoundPreparation.Voice {
    /** The acquisition voice (engine resource sound {@code acquired}). */
    public static String path(){return dev.capsulearena.content.SourceEngineResources.get().sound("acquired");}
    /** The funnel initialization voice (engine resource sound {@code funnelAcquired}). */
    public static String funnelPath(){return dev.capsulearena.content.SourceEngineResources.get().sound("funnelAcquired");}
    private static final Map<java.util.UUID,Long> FUNNEL_SEQUENCES=new java.util.HashMap<>();
    private static final com.google.gson.Gson PROVENANCE_JSON=new com.google.gson.Gson();
    private static final Map<Channel,java.lang.ref.WeakReference<SourceAcquiredSoundInstance>> CHANNELS=java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    public record Event(int ownerId,long gameTick,long dispatchNanos,long requestedHandle,float gain,float pan,int bus,
            String producer,String sourcePath,dev.capsulearena.network.FunnelInitializationSoundPayload funnelInitialization) {}
    public record Start(boolean retiredAtCallback,boolean playingAfterFence,long observedAtNanos) {}
    private final Event event;
    private final long handle;
    private final int slot;
    private final Source2DSoundPreparation.Prepared prepared;
    @Override public Source2DSoundPreparation.Prepared preparedSource(){return prepared;}
    @Override public net.minecraft.client.sounds.WeighedSoundEvents resolve(net.minecraft.client.sounds.SoundManager manager){sound=prepared.sound();return prepared.resolve();}
    private volatile boolean pendingOrPlaying=true,retired;
    private volatile Channel channel;
    private volatile Start start;
    private volatile String rejection="";
    private final SourceSoundStartFence startFence=new SourceSoundStartFence();
    @Override public SourceSoundStartFence startFence(){return startFence;}
    private SourceAcquiredSoundInstance(SoundEvent sound,Event event,SourceHitSoundPool.Slot<SourceSharedSound2D.Voice> selected,Source2DSoundPreparation.Prepared prepared){
        super(sound,SoundSource.NEUTRAL,prepared.random());this.prepared=prepared;this.sound=prepared.sound();this.event=event;handle=selected.handle();slot=selected.index();
        relative=true;attenuation=Attenuation.NONE;volume=event.gain();pitch=1;looping=false;x=y=z=0;
    }
    public static SourceAcquiredSoundInstance play(int ownerId){
        return playCue(ownerId,"source-acquired-2D",path(),null);
    }
    /** C4B500(path, 0, 1, .5, 0) for another producer, e.g. a charge cue. */
    public static SourceAcquiredSoundInstance playCue(int ownerId,String producer,String path){
        return playCue(ownerId,producer,path,null);
    }
    /** 0x00C4A3C0 for an attack refusal: restarts the sample still holding {@code previousPlayId}
     * (0: any free sample, none when all four are busy) at {@code gain}, pan 0.5. Returns the new
     * play id (0 when nothing played). */
    public static long playRefusal(int ownerId,String path,float gain,long previousPlayId){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return 0;
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        var sound=ModSounds.SOURCE_SOUNDS.get(dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(path));
        if(sound==null)return 0;
        var prepared=Source2DSoundPreparation.prepare(sound.get());
        if(prepared==null)return 0;
        var event=new Event(ownerId,mc.level.getGameTime(),System.nanoTime(),previousPlayId,gain,.5f,0,"source-attack-refusal-2D",path,null);
        var selected=SourceSharedSound2D.pool().select(previousPlayId,path,SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);
        if(selected==null)return 0;
        var voice=new SourceAcquiredSoundInstance(sound.get(),event,selected,prepared);
        selected.bind(voice);SourceSharedSound2D.playNow(voice,()->mc.getSoundManager().play(voice));
        return selected.handle();
    }
    /** 641460: local request-emitting owner, or replicated actor's controlled
     * target. Never a bystander broadcast, contact sound or filename dedup. */
    public static void receiveFunnelInitialization(dev.capsulearena.network.FunnelInitializationSoundPayload payload){
        var mc=Minecraft.getInstance();SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        if(mc.level==null||mc.player==null)return;
        if(payload.sequence()<=FUNNEL_SEQUENCES.getOrDefault(payload.actorUuid(),0L)){
            dev.capsulearena.CapsuleArena.LOGGER.info("[Arena funnel audio] duplicate-notification actor={} uuid={} sequence={}",payload.actorId(),payload.actorUuid(),payload.sequence());
            return;
        }
        FUNNEL_SEQUENCES.put(payload.actorUuid(),payload.sequence());
        if(!(mc.player.getVehicle() instanceof dev.capsulearena.entity.UnitEntity controlled)
                ||!payload.addresses(controlled.getId(),controlled.getUUID()))return;
        var voice=playCue(payload.ownerId(),"source-funnel-initialization-2D",funnelPath(),payload);
        dev.capsulearena.CapsuleArena.LOGGER.info("[Arena funnel audio] initialization-cue actor={} uuid={} sequence={} owner={} target={} controlled={} source=0117 submitted={} started={}",
                payload.actorId(),payload.actorUuid(),payload.sequence(),payload.ownerId(),payload.targetId(),controlled.getId(),voice!=null,
                voice!=null&&voice.channelStartObservation()!=null&&voice.channelStartObservation().playingAfterFence());
    }
    public static void clearFunnelScene(){FUNNEL_SEQUENCES.clear();}
    private static SourceAcquiredSoundInstance playCue(int ownerId,String producer,String path,
            dev.capsulearena.network.FunnelInitializationSoundPayload origin){
        var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return null;
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        var sound=ModSounds.SOURCE_SOUNDS.get(dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(path));
        if(sound==null){observeFunnelAttempt(origin,"missing-sound-event");return null;}
        var event=new Event(ownerId,mc.level.getGameTime(),System.nanoTime(),0,1,.5f,0,producer,path,origin);
        var prepared=Source2DSoundPreparation.prepare(sound.get());
        if(prepared==null){observeFunnelAttempt(origin,"source-load-rejected");return null;}
        var selected=SourceSharedSound2D.pool().select(0,path,SourceSharedSound2D.Voice::samplePendingOrPlaying,SourceSharedSound2D.Voice::retireSource);
        if(selected==null){observeFunnelAttempt(origin,"native-four-slot-full");return null;} // no eventual retry
        var voice=new SourceAcquiredSoundInstance(sound.get(),event,selected,prepared);
        selected.bind(voice);SourceSharedSound2D.playNow(voice,()->mc.getSoundManager().play(voice));
        observeFunnelAttempt(origin,voice.start!=null&&voice.start.playingAfterFence()?"host-channel-started":"host-channel-not-playing");
        return voice;
    }
    /** Read-only provenance: the native operation/return above is unchanged. */
    private static void observeFunnelAttempt(dev.capsulearena.network.FunnelInitializationSoundPayload origin,String disposition){
        if(origin==null)return;
        var observation=new java.util.LinkedHashMap<String,Object>();
        observation.put("origin",origin);observation.put("disposition",disposition);
        observation.put("observedNanos",System.nanoTime());observation.put("pool",SourceSharedSound2D.snapshot());
        dev.capsulearena.CapsuleArena.LOGGER.info("[Arena funnel audio attempt] {}",PROVENANCE_JSON.toJson(observation));
    }
    public Event sourceEvent(){return event;}
    public long handle(){return handle;}
    public int sampleSlotIndex(){return slot;}
    public Start channelStartObservation(){return start;}
    public String hostRejection(){return rejection;}
    @Override public boolean samplePendingOrPlaying(){return pendingOrPlaying;}
    @Override public boolean channelPlayingOnAudioThread(){return channel!=null&&channel.playing();}
    @Override public void retireSource(){
        retired=true;pendingOrPlaying=false;stop();var mc=Minecraft.getInstance();
        if(mc.isSameThread())mc.getSoundManager().stop(this);else mc.execute(()->mc.getSoundManager().stop(this));
    }
    @Override public void onHostPlaybackRejected(String reason){if(rejection.isEmpty())rejection=reason;retireSource();startFence.hostRejected();}
    public static void observeChannelStart(net.minecraft.client.resources.sounds.SoundInstance sound,Channel channel){
        if(!(sound instanceof SourceAcquiredSoundInstance voice))return;
        voice.channel=channel;CHANNELS.put(channel,new java.lang.ref.WeakReference<>(voice));
        if(voice.retired){channel.stop();voice.pendingOrPlaying=false;}
        voice.start=new Start(voice.retired,channel.playing(),System.nanoTime());
        voice.startFence.channelObserved();
    }
    public static void onChannelStopped(Channel channel,boolean destroyed){
        var reference=destroyed?CHANNELS.remove(channel):CHANNELS.get(channel);var voice=reference==null?null:reference.get();
        if(voice!=null)voice.pendingOrPlaying=false;
    }
    @Override public boolean canPlaySound(){return !retired;}
    @Override public void tick(){}
}
