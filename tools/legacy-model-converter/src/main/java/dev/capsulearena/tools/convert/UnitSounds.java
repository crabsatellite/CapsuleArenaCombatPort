package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;

/** A new unit's sounds in the layout the original sounds use: each protocol audio document as
 * {@code assets/<namespace>/sounds/<root>/sfx/<id>.ogg} (mono Ogg Vorbis, so the game attenuates it by distance
 * like every positional unit sound) and its event {@code <root>.sfx.<id>} in {@code assets/<namespace>/sounds.json},
 * which the engine registers and an OBS {@code sdrs\<id>.zsd} resource plays.
 * <p>Spec {@code sounds}: numeric id to {@code {"audio": "<audio document id>"}}. Encoding uses ffmpeg
 * (system property {@code ffmpeg}, else environment {@code FFMPEG}, else {@code ffmpeg} on the path); it is a
 * build-time tool only. */
final class UnitSounds {
    private UnitSounds(){}

    static void write(FolderPack pack,JsonObject sounds,Path resources)throws IOException{
        Path folder=Files.createDirectories(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/sounds/"+ToolContentIdentity.root()+"/sfx")));
        var events=new JsonObject();
        for(var e:new TreeMap<>(sounds.asMap()).entrySet()){
            String id=e.getKey();if(!id.matches("\\d+"))throw new IllegalArgumentException("numeric sound id required: "+id);
            var audio=pack.audio().get(new ContentId(e.getValue().getAsJsonObject().get("audio").getAsString()));
            if(audio==null)throw new IllegalArgumentException("audio absent: "+e.getValue());
            Path wav=Files.createTempFile("unit-sound-",".wav");
            try{
                Files.write(wav,wav(audio));
                Path ogg=folder.resolve(id+".ogg");if(Files.exists(ogg))throw new IOException("sound exists: "+ogg);
                encode(wav,ogg);
            }finally{Files.deleteIfExists(wav);}
            var sound=new JsonObject();sound.addProperty("name",(ToolContentIdentity.namespace()+":"+ToolContentIdentity.root()+"/sfx/")+id);
            var list=new JsonArray();list.add(sound);var event=new JsonObject();event.add("sounds",list);events.add((ToolContentIdentity.root()+".sfx.")+id,event);
        }
        Files.writeString(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/sounds.json")),new GsonBuilder().setPrettyPrinting().create().toJson(events)+"\n",StandardOpenOption.CREATE_NEW);
    }

    private static byte[] wav(AudioDocument audio){
        byte[] pcm=audio.pcm();int rate=audio.sampleRate(),channels=audio.channels();
        return ByteBuffer.allocate(44+pcm.length).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".getBytes()).putInt(36+pcm.length).put("WAVE".getBytes())
                .put("fmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)channels).putInt(rate).putInt(rate*channels*2).putShort((short)(channels*2)).putShort((short)16)
                .put("data".getBytes()).putInt(pcm.length).put(pcm).array();
    }

    private static void encode(Path wav,Path ogg)throws IOException{
        String tool=System.getProperty("ffmpeg",System.getenv().getOrDefault("FFMPEG","ffmpeg"));
        var process=new ProcessBuilder(tool,"-hide_banner","-loglevel","error","-nostdin","-i",wav.toString(),"-ac","1","-c:a","libvorbis","-q:a","5","-map_metadata","-1","-fflags","+bitexact",ogg.toString())
                .redirectErrorStream(true).start();
        String log=new String(process.getInputStream().readAllBytes());
        try{if(process.waitFor()!=0)throw new IOException("ffmpeg failed for "+ogg+": "+log);}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException("ffmpeg interrupted",interrupted);}
    }
}
