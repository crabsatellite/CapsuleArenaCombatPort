package dev.combatcontent.protocol;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** CCAU v1: bounded signed little-endian interleaved PCM16, no platform decoder dependency. */
public final class AudioDocument {
    public static final int MAX_PCM_BYTES=16*1024*1024,MAX_BYTES=20+256+MAX_PCM_BYTES;
    private final ContentId id;private final int sampleRate,channels;private final byte[] pcm;
    public AudioDocument(ContentId id,int sampleRate,int channels,byte[] pcm){
        this.id=Objects.requireNonNull(id);if(sampleRate<8000||sampleRate>192000||(channels!=1&&channels!=2)||pcm.length<channels*2||pcm.length>MAX_PCM_BYTES||pcm.length%(channels*2)!=0)throw ProtocolJson.bad("PCM rate/channel/frame/byte domain");this.sampleRate=sampleRate;this.channels=channels;this.pcm=pcm.clone();
    }
    public ContentId id(){return id;}public int sampleRate(){return sampleRate;}public int channels(){return channels;}public int frames(){return pcm.length/(channels*2);}public byte[] pcm(){return pcm.clone();}
    public byte[] encode(){byte[] name=id.value().getBytes(StandardCharsets.US_ASCII);return ByteBuffer.allocate(20+name.length+pcm.length).order(ByteOrder.LITTLE_ENDIAN).put(new byte[]{'C','C','A','U'}).putInt(1).putInt(sampleRate).put((byte)channels).put((byte)16).putShort((short)name.length).putInt(frames()).put(name).put(pcm).array();}
    public static AudioDocument decode(byte[] bytes){
        if(bytes.length<20||bytes.length>MAX_BYTES)throw ProtocolJson.bad("audio byte budget/header");var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if(b.get()!='C'||b.get()!='C'||b.get()!='A'||b.get()!='U'||b.getInt()!=1)throw ProtocolJson.bad("unsupported audio magic/version");
        int rate=b.getInt(),channels=Byte.toUnsignedInt(b.get()),bits=Byte.toUnsignedInt(b.get()),length=Short.toUnsignedInt(b.getShort()),frames=b.getInt();
        if(length<1||length>256||frames<1||(channels!=1&&channels!=2)||bits!=16||bytes.length!=20L+length+(long)frames*channels*2)throw ProtocolJson.bad("audio frame layout");
        byte[] name=new byte[length];b.get(name);byte[] pcm=new byte[b.remaining()];b.get(pcm);return new AudioDocument(new ContentId(new String(name,StandardCharsets.US_ASCII)),rate,channels,pcm);
    }
    @Override public boolean equals(Object other){return other instanceof AudioDocument a&&id.equals(a.id)&&sampleRate==a.sampleRate&&channels==a.channels&&Arrays.equals(pcm,a.pcm);}
    @Override public int hashCode(){return 31*Objects.hash(id,sampleRate,channels)+Arrays.hashCode(pcm);}
}
