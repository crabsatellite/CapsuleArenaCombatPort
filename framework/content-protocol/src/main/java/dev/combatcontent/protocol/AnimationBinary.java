package dev.combatcontent.protocol;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.bad;

/** Binary encoding of an {@link AnimationDocument}: the same record, every float32 stored by its exact
 * bits, so bulk curve data decodes without tokenizing JSON. {@link AnimationDocument#decode} recognises
 * it by its magic; the record constructors validate it exactly as they validate the JSON form. */
final class AnimationBinary {
    static final int MAGIC=0x4343414e;
    private static final int VERSION=1;
    private AnimationBinary(){}

    static boolean recognises(byte[] bytes){return bytes.length>=8&&ByteBuffer.wrap(bytes).getInt(0)==MAGIC;}

    static byte[] encode(AnimationDocument d){
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buffer)){
            out.writeInt(MAGIC);out.writeInt(VERSION);string(out,d.id().value());string(out,d.model().value());
            out.writeInt(d.ticksPerSecond());out.writeInt(d.duration());out.writeBoolean(d.exactDuration()!=null);if(d.exactDuration()!=null)out.writeInt(Float.floatToRawIntBits(d.exactDuration()));
            out.writeInt(d.tracks().size());
            for(var t:d.tracks()){string(out,t.node());string(out,t.interpolation());out.writeInt(t.keys().size());
                for(var k:t.keys()){out.writeInt(k.tick());floats(out,k.translation());floats(out,k.rotation());floats(out,k.scale());}}
            out.writeInt(d.markers().size());for(var m:d.markers()){out.writeInt(m.tick());string(out,m.event().value());}
            out.writeInt(d.intervalTracks().size());
            for(var t:d.intervalTracks()){string(out,t.node());string(out,t.mode());floats(out,t.matrix());spans(out,t.scale());spans(out,t.rotation());spans(out,t.translation());}
            out.writeInt(d.components().size());
            for(var c:d.components()){string(out,c.node());floats(out,c.translation());floats(out,c.rotation());floats(out,c.scale());out.writeInt(c.channels().size());
                for(var ch:c.channels()){string(out,ch.path());string(out,ch.interpolation());out.writeInt(ch.keys().size());
                    for(var k:ch.keys()){out.writeInt(Float.floatToRawIntBits(k.time()));floats(out,k.value());floats(out,k.inTangent());floats(out,k.outTangent());}}}
        }catch(IOException e){throw new IllegalStateException("in-memory animation encoding failed",e);}
        byte[] bytes=buffer.toByteArray();if(bytes.length>ProtocolJson.MAX_DOCUMENT_BYTES)throw bad("document size limit");return bytes;
    }

    static AnimationDocument decode(byte[] bytes){
        if(bytes.length>ProtocolJson.MAX_DOCUMENT_BYTES)throw bad("document size limit");
        var in=ByteBuffer.wrap(bytes);
        try{
            if(in.getInt()!=MAGIC||in.getInt()!=VERSION)throw bad("animation binary format/version");
            var id=new ContentId(string(in));var model=new ContentId(string(in));int ticksPerSecond=in.getInt(),duration=in.getInt();
            Float exactDuration=flag(in)?in.getFloat():null;
            int count=count(in,4096);var tracks=new ArrayList<AnimationDocument.Track>(count);
            for(int i=0;i<count;i++){String node=string(in),interpolation=string(in);int keys=count(in,100_000);var list=new ArrayList<AnimationDocument.Key>(keys);
                for(int k=0;k<keys;k++)list.add(new AnimationDocument.Key(in.getInt(),floats(in),floats(in),floats(in)));tracks.add(new AnimationDocument.Track(node,interpolation,list));}
            count=count(in,4096);var markers=new ArrayList<AnimationDocument.Marker>(count);
            for(int i=0;i<count;i++)markers.add(new AnimationDocument.Marker(in.getInt(),new ContentId(string(in))));
            count=count(in,4096);var intervals=new ArrayList<IntervalPoseTrack>(count);
            for(int i=0;i<count;i++){String node=string(in),mode=string(in);var matrix=floats(in);intervals.add(new IntervalPoseTrack(node,mode,matrix,spans(in),spans(in),spans(in)));}
            count=count(in,4096);var components=new ArrayList<ComponentPoseTrack>(count);
            for(int i=0;i<count;i++){String node=string(in);var translation=floats(in);var rotation=floats(in);var scale=floats(in);int channels=count(in,3);var list=new ArrayList<ComponentPoseTrack.Channel>(channels);
                for(int c=0;c<channels;c++){String path=string(in),interpolation=string(in);int keys=count(in,100_000);var keyList=new ArrayList<ComponentPoseTrack.Key>(keys);
                    for(int k=0;k<keys;k++)keyList.add(new ComponentPoseTrack.Key(in.getFloat(),floats(in),floats(in),floats(in)));list.add(new ComponentPoseTrack.Channel(path,interpolation,keyList));}
                components.add(new ComponentPoseTrack(node,translation,rotation,scale,list));}
            if(in.hasRemaining())throw bad("unparsed animation binary tail");
            return new AnimationDocument(id,model,ticksPerSecond,duration,tracks,markers,intervals,components,exactDuration);
        }catch(BufferUnderflowException e){throw new IllegalArgumentException("truncated animation binary",e);}
    }

    private static void spans(DataOutputStream out,List<IntervalPoseTrack.Span> spans)throws IOException{
        out.writeInt(spans.size());for(var s:spans){out.writeInt(s.start());out.writeInt(s.end());floats(out,s.values());}
    }
    private static List<IntervalPoseTrack.Span> spans(ByteBuffer in){
        int count=count(in,100_000);var spans=new ArrayList<IntervalPoseTrack.Span>(count);
        for(int i=0;i<count;i++)spans.add(new IntervalPoseTrack.Span(in.getInt(),in.getInt(),floats(in)));return spans;
    }
    private static void floats(DataOutputStream out,List<Float> values)throws IOException{out.writeInt(values.size());for(float v:values)out.writeInt(Float.floatToRawIntBits(v));}
    private static List<Float> floats(ByteBuffer in){
        int count=count(in,1<<20);if((long)count*4>in.remaining())throw bad("truncated animation floats");
        var values=new ArrayList<Float>(count);for(int i=0;i<count;i++)values.add(in.getFloat());return values;
    }
    private static int count(ByteBuffer in,int max){int n=in.getInt();if(n<0||n>max)throw bad("animation binary count budget");return n;}
    private static boolean flag(ByteBuffer in){int n=Byte.toUnsignedInt(in.get());if(n>1)throw bad("animation binary flag");return n==1;}
    private static void string(DataOutputStream out,String value)throws IOException{byte[] bytes=value.getBytes(StandardCharsets.UTF_8);if(bytes.length>4096)throw bad("animation string budget");out.writeShort(bytes.length);out.write(bytes);}
    private static String string(ByteBuffer in){
        int n=Short.toUnsignedInt(in.getShort());if(n>4096||n>in.remaining())throw bad("animation string budget/truncation");byte[] bytes=new byte[n];in.get(bytes);
        try{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException e){throw bad("malformed UTF-8 animation string");}
    }
}
