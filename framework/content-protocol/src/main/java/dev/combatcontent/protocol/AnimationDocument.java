package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** An authored local-TRS clip. Timebase belongs to the document, not a host tick. */
public record AnimationDocument(ContentId id, ContentId model, int ticksPerSecond, int duration,
                                List<Track> tracks, List<Marker> markers, List<IntervalPoseTrack> intervalTracks,List<ComponentPoseTrack> componentTracks,Float exactDuration) {
    public AnimationDocument(ContentId id,ContentId model,int ticksPerSecond,int duration,List<Track> tracks,List<Marker> markers,List<IntervalPoseTrack> intervalTracks){this(id,model,ticksPerSecond,duration,tracks,markers,intervalTracks,null,null);}
    public AnimationDocument(ContentId id, ContentId model, int ticksPerSecond, int duration,List<Track> tracks,List<Marker> markers){this(id,model,ticksPerSecond,duration,tracks,markers,List.of());}
    public AnimationDocument {
        Objects.requireNonNull(id); Objects.requireNonNull(model);
        tracks=List.copyOf(tracks); markers=List.copyOf(markers);intervalTracks=List.copyOf(intervalTracks);
        componentTracks=componentTracks==null||componentTracks.isEmpty()?null:List.copyOf(componentTracks);
        if(ticksPerSecond<1||ticksPerSecond>48000||duration<1||duration>10_000_000
                ||tracks.size()+intervalTracks.size()>4096||markers.size()>4096)throw bad("animation bounds");
        var nodes=new HashSet<String>(); int keys=0,previous=-1;
        for(var track:tracks){
            if(!nodes.add(track.node()))throw bad("duplicate animated node");
            keys+=track.keys().size(); if(keys>100_000)throw bad("animation key budget");
            if(track.keys().getFirst().tick()!=0||track.keys().getLast().tick()>duration)throw bad("track domain");
        }
        for(var track:intervalTracks){if(!nodes.add(track.node()))throw bad("duplicate animated node");keys+=track.keyCount();if(keys>100_000)throw bad("animation key budget");}
        if(componentTracks!=null){
            if(exactDuration==null||!Float.isFinite(exactDuration)||exactDuration<=0||duration!=(int)Math.ceil(exactDuration)||!tracks.isEmpty()||!intervalTracks.isEmpty()||!markers.isEmpty()||componentTracks.size()>4096)throw bad("component animation profile/time domain");
            for(var track:componentTracks){if(!nodes.add(track.node()))throw bad("duplicate component node");keys+=track.keyCount();if(keys>100_000)throw bad("animation key budget");for(var channel:track.channels())if(channel.keys().getLast().time()>exactDuration)throw bad("component key outside exact duration");}
        }else if(exactDuration!=null)throw bad("exact duration requires a component animation");
        for(var marker:markers){
            if(marker.tick()<previous||marker.tick()>duration)throw bad("marker domain/order");
            previous=marker.tick();
        }
    }
    public List<ComponentPoseTrack> components(){return componentTracks==null?List.of():componentTracks;}
    public double sampleDuration(){return exactDuration==null?duration:exactDuration.doubleValue();}
    public record Key(int tick,List<Float> translation,List<Float> rotation,List<Float> scale){
        public Key{
            if(tick<0)throw bad("negative key time");
            translation=ModelDocument.components(translation,3);rotation=ModelDocument.components(rotation,4);scale=ModelDocument.components(scale,3);
            double norm=0;for(float v:rotation)norm+=(double)v*v;
            if(Math.abs(norm-1)>.001)throw bad("unit quaternion required");
            if(scale.stream().anyMatch(v->v==0))throw bad("singular key scale");
        }
    }
    public record Track(String node,String interpolation,List<Key> keys){
        public Track{
            ModelDocument.name(node);keys=List.copyOf(keys);
            if(!Set.of("step","linear_trs").contains(interpolation)||keys.isEmpty()||keys.size()>100_000)throw bad("track interpolation/keys");
            Key previous=null;
            for(var key:keys){
                if(previous!=null){
                    if(key.tick()<=previous.tick())throw bad("strict key order required");
                    if(interpolation.equals("linear_trs"))for(int axis=0;axis<3;axis++)
                        if(Math.signum(key.scale().get(axis))!=Math.signum(previous.scale().get(axis)))throw bad("interpolated scale crosses zero");
                }
                previous=key;
            }
        }
    }
    public record Marker(int tick,ContentId event){
        public Marker{if(tick<0)throw bad("negative marker time");Objects.requireNonNull(event);}
    }
    public void bind(ModelDocument document){
        if(!model.equals(document.id()))throw bad("animation/model identity differs");
        var names=new HashSet<String>();document.nodes().forEach(n->names.add(n.id()));
        for(var track:tracks)if(!names.contains(track.node()))throw bad("animated node absent: "+track.node());
        for(var track:intervalTracks)if(!names.contains(track.node()))throw bad("animated interval node absent: "+track.node());
        for(var track:components())if(!names.contains(track.node()))throw bad("animated component node absent: "+track.node());
    }
    /** Decodes the JSON form or, recognised by its magic, the binary form ({@link #encodeBinary}). */
    public static AnimationDocument decode(byte[] bytes){
        if(AnimationBinary.recognises(bytes))return AnimationBinary.decode(bytes);
        var root=parse(bytes);int version=integer(root.get("version"));
        if(version==1)fields(root,"format","version","id","model","ticksPerSecond","duration","tracks","markers");
        else if(version==2||version==3)fields(root,"format","version","id","model","ticksPerSecond","duration","tracks","markers","intervalTracks");
        else if(version==4)fields(root,"format","version","id","model","ticksPerSecond","duration","tracks","markers","intervalTracks","componentTracks","exactDuration");
        if(!string(root.get("format")).equals("combat-animation")||(version<1||version>4))throw bad("unsupported animation format/version");
        var tracks=new ArrayList<Track>();
        for(var item:array(root.get("tracks"))){
            var row=object(item);fields(row,"node","interpolation","keys");var keys=new ArrayList<Key>();
            for(var element:array(row.get("keys"))){
                var key=object(element);fields(key,"tick","translation","rotation","scale");
                keys.add(new Key(integer(key.get("tick")),vector(key.get("translation"),3),vector(key.get("rotation"),4),vector(key.get("scale"),3)));
            }
            tracks.add(new Track(string(row.get("node")),string(row.get("interpolation")),keys));
        }
        var markers=new ArrayList<Marker>();
        for(var item:array(root.get("markers"))){var row=object(item);fields(row,"tick","event");markers.add(new Marker(integer(row.get("tick")),new ContentId(string(row.get("event")))));}
        var intervals=new ArrayList<IntervalPoseTrack>();
        if(version>=2)for(var item:array(root.get("intervalTracks"))){
            var row=object(item);fields(row,"node","mode","matrix","scale","rotation","translation");
            var matrix=new ArrayList<Float>();for(var element:array(row.get("matrix")))matrix.add(number(element));
            intervals.add(new IntervalPoseTrack(string(row.get("node")),string(row.get("mode")),matrix,spans(row.get("scale")),spans(row.get("rotation")),spans(row.get("translation"))));
        }
        if(version<3&&intervals.stream().anyMatch(IntervalPoseTrack::permitsDegenerate))throw bad("degenerate interval profile requires animation version3");
        var components=new ArrayList<ComponentPoseTrack>();if(version==4)for(var item:array(root.get("componentTracks"))){var row=object(item);fields(row,"node","translation","rotation","scale","channels");var channels=new ArrayList<ComponentPoseTrack.Channel>();for(var entry:array(row.get("channels"))){var channel=object(entry);fields(channel,"path","interpolation","keys");var keys=new ArrayList<ComponentPoseTrack.Key>();for(var value:array(channel.get("keys"))){var key=object(value);fields(key,"time","value","inTangent","outTangent");keys.add(new ComponentPoseTrack.Key(number(key.get("time")),values(key.get("value")),values(key.get("inTangent")),values(key.get("outTangent"))));}channels.add(new ComponentPoseTrack.Channel(string(channel.get("path")),string(channel.get("interpolation")),keys));}components.add(new ComponentPoseTrack(string(row.get("node")),vector(row.get("translation"),3),vector(row.get("rotation"),4),vector(row.get("scale"),3),channels));}
        return new AnimationDocument(new ContentId(string(root.get("id"))),new ContentId(string(root.get("model"))),integer(root.get("ticksPerSecond")),integer(root.get("duration")),tracks,markers,intervals,components,version==4?number(root.get("exactDuration")):null);
    }
    private static List<Float> values(JsonElement input){var values=new ArrayList<Float>();for(var value:array(input))values.add(number(value));return values;}
    private static List<IntervalPoseTrack.Span> spans(JsonElement input){var result=new ArrayList<IntervalPoseTrack.Span>();for(var item:array(input)){var row=object(item);fields(row,"start","end","values");var values=new ArrayList<Float>();for(var v:array(row.get("values")))values.add(number(v));result.add(new IntervalPoseTrack.Span(integer(row.get("start")),integer(row.get("end")),values));}return result;}
    /** The same document with every float32 stored by its exact bits; for bulk curve data. */
    public byte[] encodeBinary(){return AnimationBinary.encode(this);}
    public byte[] encode(){
        var root=new JsonObject();root.addProperty("format","combat-animation");root.addProperty("version",componentTracks!=null?4:intervalTracks.isEmpty()?1:intervalTracks.stream().anyMatch(IntervalPoseTrack::permitsDegenerate)?3:2);
        root.addProperty("id",id.value());root.addProperty("model",model.value());root.addProperty("ticksPerSecond",ticksPerSecond);root.addProperty("duration",duration);
        var rows=new JsonArray();var gson=new Gson();
        for(var track:tracks){var row=new JsonObject();row.addProperty("node",track.node());row.addProperty("interpolation",track.interpolation());row.add("keys",gson.toJsonTree(track.keys()));rows.add(row);}
        root.add("tracks",rows);var events=new JsonArray();
        for(var marker:markers){var row=new JsonObject();row.addProperty("tick",marker.tick());row.addProperty("event",marker.event().value());events.add(row);}
        root.add("markers",events);if(!intervalTracks.isEmpty()||componentTracks!=null)root.add("intervalTracks",gson.toJsonTree(intervalTracks));if(componentTracks!=null){root.add("componentTracks",gson.toJsonTree(componentTracks));root.addProperty("exactDuration",exactDuration);}return ProtocolJson.encode(root);
    }
}
