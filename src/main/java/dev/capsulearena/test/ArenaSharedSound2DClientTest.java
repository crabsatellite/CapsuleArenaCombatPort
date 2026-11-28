package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.audio.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.HitConfirmationSoundPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Controlled mixed caller admission in real SoundEngine/OpenAL, not collision/PCM parity.
 * Only owned actual channels are paused to supply native non-DONE status across tick fences. */
public final class ArenaSharedSound2DClientTest {
    public static final String SCENARIO="runtime_render_shared_sound2d";
    private static final List<SourceHitConfirmationSoundInstance> HITS=new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CHANNELS=new CopyOnWriteArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final JsonArray PHASES=new JsonArray();
    private static final UUID[] CALLERS={UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID()};
    private static int stage,ticks,generation,ownerId=-1,failures;
    private static boolean done;
    private static long sequence,firstHandle;
    private static SourceAcquiredSoundInstance cue;
    private static CompletableFuture<Boolean> fence;
    private static Path output;
    private static final Consumer<PlaySoundSourceEvent> AUDIO=e->{
        if(!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        SoundInstance sound=e.getSound();
        if(sound instanceof SourceHitConfirmationSoundInstance hit && hit.sourceEvent().contact().ownerId()==ownerId && java.util.Arrays.asList(CALLERS).contains(hit.sourceEvent().contact().callerUuid())){
            HITS.add(hit);e.getChannel().pause();var row=new JsonObject();row.addProperty("kind","contact");row.addProperty("sequence",hit.sourceEvent().contact().sequence());row.addProperty("handle",hit.handle());row.addProperty("slot",hit.sampleSlotIndex());row.addProperty("actualStart",hit.channelStarted());row.addProperty("pausedOwnedFixture",true);row.add("sourceEvent",new GsonBuilder().create().toJsonTree(hit.sourceEvent()));CHANNELS.add(row);
        }else if(sound instanceof SourceAcquiredSoundInstance acquired && acquired.sourceEvent().ownerId()==ownerId){
            e.getChannel().pause();var row=new JsonObject();row.addProperty("kind","acquired");row.addProperty("handle",acquired.handle());row.addProperty("slot",acquired.sampleSlotIndex());row.addProperty("actualStart",acquired.channelStartObservation()!=null&&acquired.channelStartObservation().playingAfterFence());row.addProperty("gain",sound.getVolume());row.addProperty("relative",sound.isRelative());row.addProperty("source",sound.getSource().name());row.addProperty("attenuation",sound.getAttenuation().name());row.addProperty("pausedOwnedFixture",true);row.add("sourceEvent",new GsonBuilder().create().toJsonTree(acquired.sourceEvent()));CHANNELS.add(row);
        }
    };
    private ArenaSharedSound2DClientTest(){}
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=0;ownerId=-1;sequence=0;firstHandle=0;done=false;cue=null;fence=null;HITS.clear();CHANNELS.clear();ARTIFACTS.clear();PHASES.asList().clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/shared-sound2d-")+UUID.randomUUID()+".json");NeoForge.EVENT_BUS.addListener(AUDIO);}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>150)throw new IllegalStateException("shared2d stage timeout "+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            if(!(mc.player.getVehicle() instanceof UnitEntity owner)||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<12)return null;ownerId=owner.getId();SourceAudioBufferWarmup.prepare("sdrs\\0126.zsd");SourceAudioBufferWarmup.prepare(SourceAcquiredSoundInstance.path());
                var a=SourceAudioBufferWarmup.snapshotFor("sdrs\\0126.zsd");var b=SourceAudioBufferWarmup.snapshotFor(SourceAcquiredSoundInstance.path());if(a==null||b==null||!a.ready()||!b.ready())return null;
                SourceHitConfirmationSoundInstance.clearScene();for(UUID caller:CALLERS)dispatch(owner,caller);next(2);return null;}
            if(stage==2){if(HITS.size()!=4||HITS.stream().anyMatch(h->!h.channelStarted()))return null;
                require(SourceSharedSound2D.snapshot().stream().filter(s->s.playing()).count()==4,"four actual reserved/paused native samples");
                firstHandle=HITS.getFirst().handle();var before=SourceSharedSound2D.snapshot();cue=SourceAcquiredSoundInstance.play(ownerId);
                require(cue==null&&before.equals(SourceSharedSound2D.snapshot()),"new acquired caller must be dropped immediately without changing pool");record("full-pool-ui-dropped");dispatch(owner,CALLERS[0]);next(3);return null;}
            if(stage==3){if(HITS.size()!=5||!HITS.get(4).channelStarted())return null;var replay=HITS.get(4);
                require(replay.handle()==firstHandle&&replay.sampleSlotIndex()==0&&HITS.getFirst().retired(),"contact same caller must restart retained handle even while full");
                require(!replay.channelStartObservation().predecessorPlaying(),"restarted source sample overlaps predecessor");record("retained-contact-restarted");replay.retireSource();fence=audioFence();next(4);return null;}
            if(stage==4){if(!fence.isDone())return null;fence.join();cue=SourceAcquiredSoundInstance.play(ownerId);require(cue!=null&&cue.sampleSlotIndex()==0&&cue.handle()!=firstHandle,"new UI caller must take first DONE sample with fresh handle");next(5);return null;}
            if(stage==5){if(cue.channelStartObservation()==null)return null;
                require(cue.sourceEvent().requestedHandle()==0&&cue.sourceEvent().gain()==1&&cue.sourceEvent().pan()==.5f&&cue.sourceEvent().bus()==0,"literal ABFF00 call arguments");
                require(cue.getSource()==SoundSource.NEUTRAL&&cue.isRelative()&&cue.getAttenuation()==SoundInstance.Attenuation.NONE,"native centered SFX bus cue");record("first-done-ui-started");
                cleanup();fence=audioFence();next(6);return null;}
            if(stage==6){if(!fence.isDone())return null;fence.join();require(HITS.stream().noneMatch(SourceHitConfirmationSoundInstance::samplePendingOrPlaying)&&!cue.samplePendingOrPlaying(),"owned source audio survives cleanup");record("final-empty");return finish();}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena shared2d] failed",e);return finish();}
    }
    private static void dispatch(UnitEntity owner,UUID caller){SourceHitConfirmationSoundInstance.receive(new HitConfirmationSoundPayload(ownerId,owner.getUUID(),ownerId,41002,++sequence,owner.level().getGameTime(),System.nanoTime(),"sdrs\\0126.zsd",false,caller));}
    private static CompletableFuture<Boolean> audioFence(){var result=new CompletableFuture<Boolean>();var manager=(SourceSoundManagerTestAccess)(Object)Minecraft.getInstance().getSoundManager();((SourceSoundEngineTestAccess)(Object)manager.capsulearena$engine()).capsulearena$channels().executeOnChannels(ignored->result.complete(true));return result;}
    private static void record(String phase){var row=new JsonObject();row.addProperty("phase",phase);row.add("pool",new GsonBuilder().create().toJsonTree(SourceSharedSound2D.snapshot()));PHASES.add(row);}
    private static void next(int value){stage=value;ticks=0;}
    private static void require(boolean valid,String message){if(!valid)throw new IllegalStateException(message);}
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(output.getParent());var raw=new JsonObject();raw.addProperty("scenario",SCENARIO);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));raw.addProperty("passed",failures==0);raw.add("phases",PHASES);raw.add("channels",new GsonBuilder().create().toJsonTree(CHANNELS));raw.addProperty("scope","real controlled2D contacts and acquired voice share four native samples;owned actual channels paused as non-DONE fixtures;no packet/collision/original PCM parity");Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(raw)+"\n");var artifact=new JsonObject();artifact.addProperty("path",root().relativize(output).toString().replace('\\','/'));artifact.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));artifact.addProperty("kind","shared-sound2d-trace");ARTIFACTS.add(artifact);CapsuleArena.LOGGER.info("[Arena shared2d] passed={} phases={} channels={}",failures==0,PHASES.size(),CHANNELS.size());}catch(Exception e){failures++;CapsuleArena.LOGGER.error("shared2d evidence failed",e);}return failures;}
    public static void cleanup(){NeoForge.EVENT_BUS.unregister(AUDIO);HITS.forEach(SourceHitConfirmationSoundInstance::retireSource);if(cue!=null)cue.retireSource();SourceHitConfirmationSoundInstance.clearScene();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
