package dev.capsulearena.format;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private typed-input projection. It builds data from the neutral documents, not by decoding ANI bytes. */
public final class SourceAniRigProjection {
    public record Projection(ZoaAniFile data,byte[] sourceProjection) { }
    private SourceAniRigProjection() { }
    public static byte[] proof(byte[] original){
        if(original.length<13)throw new IllegalArgumentException("source layout proof header");int size=ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN).getInt(8);
        if(size<256||size>4096*256||13L+size>original.length)throw new IllegalArgumentException("source layout proof names");
        var root=new JsonObject();root.addProperty("format","source-animation-layout-proof");root.addProperty("version",1);
        root.addProperty("header",Base64.getEncoder().encodeToString(Arrays.copyOf(original,13)));
        root.addProperty("aliases",Base64.getEncoder().encodeToString(Arrays.copyOfRange(original,13,13+size)));
        return (new GsonBuilder().setPrettyPrinting().create().toJson(root)+"\n").getBytes(StandardCharsets.UTF_8);
    }
    public static Projection materialize(AnimationRigDocument rig,AnimationDocument clip,byte[] proof,String filename){
        if(proof.length>2*1024*1024)throw new IllegalArgumentException("source layout proof byte budget");
        validateInputs(rig,clip);
        return materializeParsed(rig,clip,JsonParser.parseString(new String(proof,StandardCharsets.UTF_8)).getAsJsonObject(),filename);
    }
    public static Projection materializeLayout(AnimationRigDocument rig,AnimationDocument clip,JsonObject proof,String filename){
        if(proof.toString().getBytes(StandardCharsets.UTF_8).length>2*1024*1024)throw new IllegalArgumentException("source layout proof byte budget");
        validateInputs(rig,clip);
        return materializeParsed(rig,clip,proof,filename);
    }
    private static void validateInputs(AnimationRigDocument rig,AnimationDocument clip){
        rig.bind(clip);
        if(clip.ticksPerSecond()!=30||!clip.markers().isEmpty())throw new IllegalArgumentException("source projection time/event domain");
    }
    private static Projection materializeParsed(AnimationRigDocument rig,AnimationDocument clip,JsonObject root,String filename){
        if(!root.keySet().equals(Set.of("format","version","header","aliases"))||!root.get("format").getAsString().equals("source-animation-layout-proof")||root.get("version").getAsBigDecimal().intValueExact()!=1)throw new IllegalArgumentException("source layout proof schema");
        byte[] header=Base64.getDecoder().decode(root.get("header").getAsString()),table=Base64.getDecoder().decode(root.get("aliases").getAsString());
        var names=SourceAniLayout.names(table,rig.nodes().size());var tracks=new HashMap<String,IntervalPoseTrack>();clip.intervalTracks().forEach(t->tracks.put(t.node(),t));var bones=new ArrayList<ZoaAniFile.AniBone>();
        for(int i=0;i<rig.nodes().size();i++){
            var node=rig.nodes().get(i);if(!node.id().equals("node_"+i))throw new IllegalArgumentException("source projection node order");var track=tracks.get(node.id());boolean raw=track.rawSqt();
            if(!raw){same(node.localReference(),track.matrix());if(!node.auxiliaryRotation().isEmpty())throw new IllegalArgumentException("source affine rotation gate differs");}
            bones.add(new ZoaAniFile.AniBone(i,names.get(i),array(node.localReference()),array(node.modelReference()),array(node.scaleReference()),array(node.rotationReference()),array(node.translationReference()),
                    keys(raw?track.scale():node.auxiliaryScale()),keys(raw?track.rotation():node.auxiliaryRotation()),keys(raw?track.translation():node.auxiliaryTranslation())));
        }
        var data=new ZoaAniFile(3,clip.duration(),List.copyOf(bones),filename);return new Projection(data,SourceAniLayout.encode(data,header,table));
    }
    public static AnimationRigDocument metadata(ZoaAniFile source,AnimationDocument clip){
        var nodes=new ArrayList<AnimationRigDocument.Node>();
        for(var node:source.getBones()){boolean raw=!node.getRotKeys().isEmpty();nodes.add(new AnimationRigDocument.Node("node_"+node.getIndex(),values(node.getRestLocalTM()),values(node.getRestWorldTM()),values(node.getRestScale()),values(node.getRestQuat()),values(node.getRestPos()),raw?List.of():spans(node.getScaleKeys()),raw?List.of():spans(node.getRotKeys()),raw?List.of():spans(node.getPosKeys())));}
        var result=new AnimationRigDocument(clip.model(),clip.id(),nodes);result.bind(clip);return result;
    }
    private static List<IntervalPoseTrack.Span> spans(List<ZoaAniFile.AniKeyframe> keys){return keys.stream().map(k->new IntervalPoseTrack.Span(k.startFrame(),k.endFrame(),values(k.values()))).toList();}
    private static List<ZoaAniFile.AniKeyframe> keys(List<IntervalPoseTrack.Span> spans){return spans.stream().map(s->new ZoaAniFile.AniKeyframe(s.start(),s.end(),array(s.values()))).toList();}
    private static List<Float> values(float[] input){var result=new ArrayList<Float>(input.length);for(float v:input)result.add(v);return List.copyOf(result);}
    private static float[] array(List<Float> values){float[] result=new float[values.size()];for(int i=0;i<result.length;i++)result[i]=values.get(i);return result;}
    private static void same(List<Float> a,List<Float> b){if(a.size()!=b.size())throw new IllegalArgumentException("source affine width");for(int i=0;i<a.size();i++)if(Float.floatToRawIntBits(a.get(i))!=Float.floatToRawIntBits(b.get(i)))throw new IllegalArgumentException("source affine/reference differs");}
}
