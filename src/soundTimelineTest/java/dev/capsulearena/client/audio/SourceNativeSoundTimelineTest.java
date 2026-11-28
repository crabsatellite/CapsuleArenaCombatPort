package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.audio.SoundBuffer;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import static org.junit.jupiter.api.Assertions.*;

/** Real Minecraft SoundBufferLibrary/JOrbis -> cached PCM data; no world,
 * OpenAL allocation/channel/device, hardware input or original event timing.
 * Both the preserved failing-before OGG and repaired OGG use the same decoder. */
class SourceNativeSoundTimelineTest {
    record Wave(short[] samples,int channels,int rate){}
    record Decoded(short[] samples,AudioFormat format){}
    @TestFactory Stream<DynamicTest> nativeTimelineAssetsThroughTheActualMinecraftDecoder() throws Exception {
        var manifest=json(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"sound-timeline-overrides.json")));
        var cases=new ArrayList<DynamicTest>();
        for(var entry:manifest.getAsJsonArray("assets")){
            var row=entry.getAsJsonObject();String id=row.get("id").getAsString();
            cases.add(DynamicTest.dynamicTest("native waveform before/after "+id,()->{
                Path source=Path.of(row.get("nativeWavePath").getAsString());
                assertEquals(row.get("nativeWaveSha256").getAsString(),sha(Files.readAllBytes(source)));
                var wave=wave(Files.readAllBytes(source));
                String relative=("assets/"+ContentIdentity.namespace()+"/sounds/"+ContentIdentity.root()+"/")+row.get("relative").getAsString();
                Path corrected=Path.of("content/original").resolve(relative);
                assertEquals(row.get("correctedSourceSha256").getAsString(),sha(Files.readAllBytes(corrected)));
                var after=decode(()->Files.newInputStream(corrected),"after_"+id);
                assertEquals(wave.channels,after.format.getChannels());assertEquals(wave.rate,after.format.getSampleRate());
                assertEquals(wave.samples.length,after.samples.length,"actual MC decoded sample count,not container duration");
                double zero=similarity(wave.samples,after.samples,wave.channels,0);
                assertTrue(zero>.8,"native/actual MC zero-lag waveform correlation "+zero);
                assertTrue(zero>similarity(wave.samples,after.samples,wave.channels,-2257));
                try(var archive=new ZipFile(manifest.get("beforeArchive").getAsString())){
                    var old=archive.getEntry("src/main/resources/"+relative);assertNotNull(old);
                    byte[] bytes;try(var input=archive.getInputStream(old)){bytes=input.readAllBytes();}
                    assertEquals(row.get("originalConvertedSha256").getAsString(),sha(bytes));
                    var before=decode(()->new ByteArrayInputStream(bytes),"before_"+id);
                    assertNotEquals(wave.samples.length,before.samples.length,"old timing defect must still reproduce");
                    double shifted=similarity(wave.samples,before.samples,wave.channels,-2257);
                    assertTrue(shifted>.8,"preserved old MC decode must reproduce the measured early waveform");
                    assertTrue(shifted>similarity(wave.samples,before.samples,wave.channels,0));
                    System.out.printf("MC_SOUND_TIMELINE id=%s beforeFrames=%d nativeFrames=%d afterFrames=%d beforeLagSamples=-2257 afterLagSamples=0 correlation=%.8f channels=%d rate=%d ALBufferAllocated=false%n",
                            id,before.samples.length/wave.channels,wave.samples.length/wave.channels,after.samples.length/wave.channels,zero,wave.channels,wave.rate);
                }
            }));
        }
        // Common reported firing/hurt/confirmation assets were already aligned;
        // keep them unchanged rather than inventing a universal51ms delay.
        var originals=json(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"original-sound-inputs.json")));
        for(String id:List.of("0003","0020","0126")){
            var row=originals.getAsJsonArray("rows").asList().stream().map(JsonElement::getAsJsonObject)
                    .filter(r->r.get("id").getAsString().equals(id)).findFirst().orElseThrow();
            cases.add(DynamicTest.dynamicTest("unchanged native control "+id,()->{
                byte[] raw=Files.readAllBytes(Path.of("..").resolve(row.get("path").getAsString()));
                assertEquals(row.get("sha256").getAsString(),sha(raw));var wave=wave(raw);
                var actual=decode(()->Files.newInputStream(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/sounds/"+ContentIdentity.root()+"/sfx/")+id+".ogg")),"control_"+id);
                assertEquals(wave.samples.length,actual.samples.length);assertTrue(similarity(wave.samples,actual.samples,wave.channels,0)>.8);
            }));
        }
        assertEquals(17,cases.size());return cases.stream();
    }
    interface Input {InputStream open() throws IOException;}
    private static Decoded decode(Input input,String name)throws Exception{
        var location=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),"sounds/timeline/"+name+".ogg");
        AtomicInteger opens=new AtomicInteger(),closes=new AtomicInteger();
        ResourceProvider provider=new ResourceProvider(){
            @Override public Optional<Resource> getResource(ResourceLocation path){return Optional.empty();}
            @Override public InputStream open(ResourceLocation path)throws IOException{
                assertEquals(location,path);opens.incrementAndGet();
                return new FilterInputStream(input.open()){
                    boolean closed;
                    @Override public void close()throws IOException{if(!closed){closed=true;closes.incrementAndGet();super.close();}}
                };
            }
        };
        var library=new SoundBufferLibrary(provider);
        try{
            var future=library.getCompleteBuffer(location);var buffer=future.get(5,TimeUnit.SECONDS);
            assertSame(future,library.getCompleteBuffer(location),"real cache future must be retained");
            var data=SoundBuffer.class.getDeclaredField("data");data.setAccessible(true);
            var format=SoundBuffer.class.getDeclaredField("format");format.setAccessible(true);
            var allocated=SoundBuffer.class.getDeclaredField("hasAlBuffer");allocated.setAccessible(true);
            assertFalse(allocated.getBoolean(buffer),"decoder-only test must never allocate an AL buffer");
            ByteBuffer pcm=((ByteBuffer)data.get(buffer)).duplicate().order(ByteOrder.LITTLE_ENDIAN);
            var audio=(AudioFormat)format.get(buffer);assertEquals(16,audio.getSampleSizeInBits());assertFalse(audio.isBigEndian());
            assertEquals(0,pcm.remaining()%audio.getFrameSize());short[] samples=new short[pcm.remaining()/2];pcm.asShortBuffer().get(samples);
            assertEquals(1,opens.get());assertEquals(1,closes.get());return new Decoded(samples,audio);
        }finally{library.clear();}
    }
    private static Wave wave(byte[] raw){
        ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals("RIFF",new String(raw,0,4,java.nio.charset.StandardCharsets.US_ASCII));
        int channels=0,rate=0;short[] samples=null;
        for(int offset=12;offset+8<=raw.length;){
            String tag=new String(raw,offset,4,java.nio.charset.StandardCharsets.US_ASCII);int size=b.getInt(offset+4);int start=offset+8;
            assertTrue(size>=0&&(long)start+size<=raw.length);
            if(tag.equals("fmt ")){assertEquals(1,b.getShort(start));channels=b.getShort(start+2);rate=b.getInt(start+4);assertEquals(16,b.getShort(start+14));}
            if(tag.equals("data")){samples=new short[size/2];b.duplicate().position(start).slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);}
            offset=start+size+(size&1);
        }
        assertNotNull(samples);assertTrue(channels>0&&rate>0);return new Wave(samples,channels,rate);
    }
    private static double similarity(short[] source,short[] decoded,int channels,int lagFrames){
        int shift=lagFrames*channels;double dot=0,left=0,right=0;
        for(int i=Math.max(0,-shift);i<Math.min(source.length,decoded.length-shift);i++){
            double a=source[i],b=decoded[i+shift];dot+=a*b;left+=a*a;right+=b*b;
        }
        return dot/Math.sqrt(left*right);
    }
    private static JsonObject json(Path p)throws IOException{return JsonParser.parseString(Files.readString(p)).getAsJsonObject();}
    private static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
