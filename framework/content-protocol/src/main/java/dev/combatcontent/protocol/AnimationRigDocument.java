package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Stored local/model references and independent SQT references; no inferred hierarchy, aliases or clock. */
public record AnimationRigDocument(ContentId id, ContentId animation, List<Node> nodes) {
    public record Node(String id,List<Float> localReference,List<Float> modelReference,
                       List<Float> scaleReference,List<Float> rotationReference,List<Float> translationReference,
                       List<IntervalPoseTrack.Span> auxiliaryScale,List<IntervalPoseTrack.Span> auxiliaryRotation,List<IntervalPoseTrack.Span> auxiliaryTranslation) {
        public Node {
            ModelDocument.name(id);localReference=affine(localReference);modelReference=affine(modelReference);
            scaleReference=ModelDocument.components(scaleReference,3);rotationReference=ModelDocument.components(rotationReference,4);translationReference=ModelDocument.components(translationReference,3);
            auxiliaryScale=curve(auxiliaryScale,3);auxiliaryRotation=curve(auxiliaryRotation,4);auxiliaryTranslation=curve(auxiliaryTranslation,3);
        }
        public int auxiliaryKeys(){return auxiliaryScale.size()+auxiliaryRotation.size()+auxiliaryTranslation.size();}
    }
    public record Sqt(List<Float> scale,List<Float> rotation,List<Float> translation) {
        public Sqt{scale=ModelDocument.components(scale,3);rotation=ModelDocument.components(rotation,4);translation=ModelDocument.components(translation,3);}
        public List<Float> matrix(){float[] out=new float[16];Float32PoseMath.composeRaw(array(scale),array(rotation),array(translation),out);var values=new ArrayList<Float>(16);for(float value:out)values.add(value);return List.copyOf(values);}
    }
    private static final IntervalSampling.Access<IntervalPoseTrack.Span> ACCESS=new IntervalSampling.Access<>(IntervalPoseTrack.Span::start,IntervalPoseTrack.Span::end,IntervalPoseTrack.Span::array);
    public AnimationRigDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(animation);nodes=List.copyOf(nodes);if(nodes.isEmpty()||nodes.size()>4096)throw bad("rig node count");
        var names=new HashSet<String>();int keys=0;for(var node:nodes){if(!names.add(node.id()))throw bad("duplicate rig node");keys+=node.auxiliaryKeys();if(keys>100_000)throw bad("rig auxiliary key budget");}
    }
    private static List<Float> affine(List<Float> values){var m=ModelDocument.components(values,16);if(m.get(3)!=0||m.get(7)!=0||m.get(11)!=0||m.get(15)!=1)throw bad("stored affine reference required");return m;}
    private static List<IntervalPoseTrack.Span> curve(List<IntervalPoseTrack.Span> values,int width){values=List.copyOf(values);if(values.size()>2000)throw bad("rig curve budget");int previous=-1;for(var value:values){if(value.values().size()!=width||value.end()<previous)throw bad("rig auxiliary curve width/order");previous=value.end();}return values;}
    private static float[] array(List<Float> values){float[] out=new float[values.size()];for(int i=0;i<out.length;i++)out[i]=values.get(i);return out;}
    private static List<Float> values(float[] input){var out=new ArrayList<Float>(input.length);for(float value:input)out.add(value);return List.copyOf(out);}
    public void bind(AnimationDocument clip){
        if(clip==null||!clip.id().equals(animation)||!clip.model().equals(id)||!clip.tracks().isEmpty()||!clip.components().isEmpty()||clip.intervalTracks().size()!=nodes.size())throw bad("rig/interval animation identity or node domain");
        var tracks=new HashMap<String,IntervalPoseTrack>();clip.intervalTracks().forEach(t->tracks.put(t.node(),t));int total=0;
        for(var node:nodes){var track=tracks.get(node.id());if(track==null)throw bad("rig curve node absent");if(track.rawSqt()&&node.auxiliaryKeys()!=0)throw bad("duplicate SQT curve ownership");total+=node.auxiliaryKeys()+track.keyCount();if(total>100_000)throw bad("bound rig key budget");}
    }
    /** Blend SQT is independent of affine visible-pose data; coefficients are not decomposed/normalized. */
    public Sqt sampleSqt(Node node,IntervalPoseTrack track,double time){
        if(!node.id().equals(track.node())||!Double.isFinite(time)||time<0)throw bad("rig node/time domain");boolean raw=track.rawSqt();float at=(float)time;
        return new Sqt(values(IntervalSampling.sample(raw?track.scale():node.auxiliaryScale(),ACCESS,at,3,raw?new float[]{1,1,1}:array(node.scaleReference()),IntervalSampling.Interpolation.LINEAR32)),
                values(IntervalSampling.sample(raw?track.rotation():node.auxiliaryRotation(),ACCESS,at,4,array(node.rotationReference()),IntervalSampling.Interpolation.SPHERICAL_RAW32)),
                values(IntervalSampling.sample(raw?track.translation():node.auxiliaryTranslation(),ACCESS,at,3,raw?new float[]{0,0,0}:array(node.translationReference()),IntervalSampling.Interpolation.LINEAR32)));
    }
    public Map<String,List<Float>> sampleLocals(AnimationDocument clip,double time){
        bind(clip);if(!Double.isFinite(time)||time<0)throw bad("finite rig sample time required");double at=Math.min(time,clip.sampleDuration());var tracks=new HashMap<String,IntervalPoseTrack>();clip.intervalTracks().forEach(t->tracks.put(t.node(),t));var result=new LinkedHashMap<String,List<Float>>();
        for(var node:nodes){var track=tracks.get(node.id());result.put(node.id(),track.rawSqt()?sampleSqt(node,track,at).matrix():track.matrix());}return Collections.unmodifiableMap(result);
    }
    public byte[] encode(){var root=new JsonObject();root.addProperty("format","combat-animation-rig");root.addProperty("version",1);root.addProperty("id",id.value());root.addProperty("animation",animation.value());root.add("nodes",new Gson().toJsonTree(nodes));return ProtocolJson.encode(root);}
    public static AnimationRigDocument decode(byte[] bytes){
        var root=parse(bytes);fields(root,"format","version","id","animation","nodes");if(!string(root.get("format")).equals("combat-animation-rig")||integer(root.get("version"))!=1)throw bad("unsupported rig metadata format");var nodes=new ArrayList<Node>();
        for(var item:ProtocolJson.array(root.get("nodes"))){var row=object(item);fields(row,"id","localReference","modelReference","scaleReference","rotationReference","translationReference","auxiliaryScale","auxiliaryRotation","auxiliaryTranslation");
            nodes.add(new Node(string(row.get("id")),vector(row.get("localReference"),16),vector(row.get("modelReference"),16),vector(row.get("scaleReference"),3),vector(row.get("rotationReference"),4),vector(row.get("translationReference"),3),spans(row.get("auxiliaryScale")),spans(row.get("auxiliaryRotation")),spans(row.get("auxiliaryTranslation"))));}
        return new AnimationRigDocument(new ContentId(string(root.get("id"))),new ContentId(string(root.get("animation"))),nodes);
    }
    private static List<IntervalPoseTrack.Span> spans(JsonElement input){var result=new ArrayList<IntervalPoseTrack.Span>();for(var item:ProtocolJson.array(input)){var row=object(item);fields(row,"start","end","values");var values=new ArrayList<Float>();for(var v:ProtocolJson.array(row.get("values")))values.add(number(v));result.add(new IntervalPoseTrack.Span(integer(row.get("start")),integer(row.get("end")),values));}return result;}
}
