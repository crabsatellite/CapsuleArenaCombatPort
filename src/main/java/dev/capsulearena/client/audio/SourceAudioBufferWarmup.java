package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.CapsuleArena;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Host decode preparation, NOT native sound admission or a physical voice.
 * Native model descriptors load their bytes at MakeResArray; previously MC
 * prepared only their IDs and deferred OGG decoding until the first SOUND.
 * Pilot contact-path warming is an explicit host latency optimization, not a
 * claim that native C4B500 itself preloads or waits for an earlier timer. */
public final class SourceAudioBufferWarmup {
    public interface ManagerAccess { SoundEngine capsulearena$warmupEngine(); }
    public interface EngineAccess { SoundBufferLibrary capsulearena$warmupBuffers(); }
    private static final Map<ResourceLocation,Entry> ENTRIES=new LinkedHashMap<>();
    private static JsonObject definitions;
    private static String definitionError="";
    private static final class Entry {
        final long requested=System.nanoTime();final ResourceLocation path;final CompletableFuture<SoundBuffer> future;
        volatile long completed;volatile String error="";
        Entry(ResourceLocation path,CompletableFuture<SoundBuffer> future){this.path=path;this.future=future;future.whenComplete((buffer,failure)->{error=failure==null?"":failure.toString();completed=System.nanoTime();});}
    }
    public record Snapshot(String file,long requestedNanos,long completedNanos,boolean ready,String error) { }
    private SourceAudioBufferWarmup() { }
    /** Exact single-file generated event carrier; no random weighted selection,
     * no silent replacement of aliases/streaming resources by a guessed file. */
    public static String singleBufferFile(JsonObject root,String event){
        var value=root.get(event);if(value==null||!value.isJsonObject())return "";
        var sounds=value.getAsJsonObject().getAsJsonArray("sounds");if(sounds==null||sounds.size()!=1||!sounds.get(0).isJsonObject())return "";
        var sound=sounds.get(0).getAsJsonObject();
        if(!sound.has("name")||sound.has("stream")&&sound.get("stream").getAsBoolean()||sound.has("type")&&!sound.get("type").getAsString().equals("file"))return "";
        var name=sound.get("name").getAsString();int colon=name.indexOf(':');String namespace=colon<0?"minecraft":name.substring(0,colon),path=colon<0?name:name.substring(colon+1);
        return namespace+":sounds/"+path+".ogg";
    }
    /** Same low-to-high append/replace rule as SoundManager; warming never selects a weighted sound. */
    public static JsonObject mergeDefinitions(List<JsonObject> layers){
        var merged=new JsonObject();
        for(var layer:layers)for(var entry:layer.entrySet()){
            var candidate=entry.getValue().getAsJsonObject().deepCopy();
            if(!merged.has(entry.getKey())||candidate.has("replace")&&candidate.get("replace").getAsBoolean())merged.add(entry.getKey(),candidate);
            else{var sounds=merged.getAsJsonObject(entry.getKey()).getAsJsonArray("sounds");var additions=candidate.getAsJsonArray("sounds");if(additions!=null)sounds.addAll(additions);}
        }
        return merged;
    }
    public static void prepare(String sourcePath){
        if(sourcePath==null||sourcePath.isBlank())return;
        try {
            if(definitions==null&&definitionError.isEmpty()){
                var resources=Minecraft.getInstance().getResourceManager().getResourceStack(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),"sounds.json"));
                if(resources.isEmpty())throw new IllegalStateException("missing source sounds.json");
                var layers=new java.util.ArrayList<JsonObject>();
                for(var resource:resources)try(var stream=resource.open()){layers.add(JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject());}
                definitions=mergeDefinitions(layers);
            }
            if(definitions==null)return;
            String file=singleBufferFile(definitions,ObsEventProcessor.soundEventIdFromPath(sourcePath));if(file.isEmpty())return;
            ResourceLocation path=ResourceLocation.parse(file);if(ENTRIES.containsKey(path))return;
            var manager=(ManagerAccess)(Object)Minecraft.getInstance().getSoundManager();var engine=(EngineAccess)(Object)manager.capsulearena$warmupEngine();
            ENTRIES.put(path,new Entry(path,engine.capsulearena$warmupBuffers().getCompleteBuffer(path)));
        }catch(Exception e){if(definitionError.isEmpty()){definitionError=e.toString();CapsuleArena.LOGGER.warn("audio buffer prepare failed; source playback remains independent",e);}}
    }
    public static List<Snapshot> snapshot(){return ENTRIES.values().stream().map(e->new Snapshot(e.path.toString(),e.requested,e.completed,e.future.isDone()&&!e.future.isCompletedExceptionally(),e.error)).toList();}
    public static Snapshot snapshotFor(String sourcePath){
        if(definitions==null)return null;String file=singleBufferFile(definitions,ObsEventProcessor.soundEventIdFromPath(sourcePath));
        return snapshot().stream().filter(e->e.file().equals(file)).findFirst().orElse(null);
    }
    public static String definitionError(){return definitionError;}
    public static void onResourceReload(){ENTRIES.clear();definitions=null;definitionError="";}
}
