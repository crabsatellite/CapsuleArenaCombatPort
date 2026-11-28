package dev.capsulearena.client.audio;

import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import java.util.concurrent.CompletableFuture;

/** Source2D loads before touching the four-sample bank. Exact MC buffer decoder,
 * one weighted choice and its same RandomSource survive into the real voice.
 * Canonical907 SFX are static files. A resource-pack streaming replacement is
 * explicitly unqualified here, never silently reopened or called native parity. */
public final class Source2DSoundPreparation {
    public interface Voice { Prepared preparedSource(); }
    public record Observation(String event,String file,String disposition,String failure,
                              long startedNanos,long completedNanos,
                              int selectedSoundIdentity,int bufferFutureIdentity,int decodedBufferIdentity) { }
    public record HostObservation(String file,boolean sameFuture,boolean sameDecodedBuffer,
                                  int resolvedCalls,long observedAtNanos) { }
    private static volatile Observation lastObservation;
    private Source2DSoundPreparation() { }
    public static final class Prepared {
        private final SourceSoundLoadTransaction.Loaded<WeighedSoundEvents,Sound,RandomSource,SoundBuffer> loaded;
        private final Observation observation;
        private int resolvedCalls;
        private volatile HostObservation hostObservation;
        private Prepared(SourceSoundLoadTransaction.Loaded<WeighedSoundEvents,Sound,RandomSource,SoundBuffer> loaded,Observation observation) {
            this.loaded=loaded;this.observation=observation;
        }
        public Sound sound(){return loaded.sound();}
        public RandomSource random(){return loaded.random();}
        public WeighedSoundEvents resolve(){resolvedCalls++;return loaded.events();}
        public Observation observation(){return observation;}
        public HostObservation hostObservation(){return hostObservation;}
        private void observe(ResourceLocation path,CompletableFuture<SoundBuffer> future) {
            boolean same=future==loaded.future();
            boolean decoded=same&&future.isDone()&&!future.isCompletedExceptionally()
                    &&future.getNow(null)==loaded.buffer();
            if(!path.equals(sound().getPath())||!same||!decoded||resolvedCalls<1)
                throw new IllegalStateException("source 2D prepared choice/buffer changed before actual host play");
            hostObservation=new HostObservation(path.toString(),same,decoded,resolvedCalls,System.nanoTime());
        }
    }
    public static Prepared prepare(SoundEvent event) {
        var mc=Minecraft.getInstance();SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        var manager=(SourceAudioBufferWarmup.ManagerAccess)(Object)mc.getSoundManager();
        var engine=(SourceAudioBufferWarmup.EngineAccess)(Object)manager.capsulearena$warmupEngine();
        var result=SourceSoundLoadTransaction.prepare(mc.getSoundManager().getSoundEvent(event.getLocation()),RandomSource.create(),
                WeighedSoundEvents::getSound,Source2DSoundPreparation::unsupported,
                sound->engine.capsulearena$warmupBuffers().getCompleteBuffer(sound.getPath()));
        var loaded=result.loaded();
        // An unsuccessful selection can have no usable file; never invent one.
        var observation=new Observation(event.getLocation().toString(),result.selected()==null?"":result.selected().getPath().toString(),
                result.disposition(),result.failure(),result.startedNanos(),result.completedNanos(),
                result.selected()==null?0:System.identityHashCode(result.selected()),result.future()==null?0:System.identityHashCode(result.future()),
                loaded==null?0:System.identityHashCode(loaded.buffer()));
        lastObservation=observation;
        return loaded==null?null:new Prepared(loaded,observation);
    }
    private static String unsupported(Sound sound) {
        if(sound==null||sound==SoundManager.EMPTY_SOUND||sound==SoundManager.INTENTIONALLY_EMPTY_SOUND)return "source-empty-sound";
        return sound.shouldStream()?"source-stream-unqualified":"";
    }
    public static Observation lastObservation(){return lastObservation;}
    public static void clearObservation(){lastObservation=null;}
    public static void observeHostBuffer(SourceSoundHostVoice voice,ResourceLocation path,CompletableFuture<SoundBuffer> future) {
        if(voice instanceof Voice prepared)prepared.preparedSource().observe(path,future);
    }
}
