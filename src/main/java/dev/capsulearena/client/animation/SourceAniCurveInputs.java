package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.data.SourceAssetIdentity;
import dev.capsulearena.format.ZoaAniFile;
import dev.capsulearena.format.SourceAniRigProjection;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private compatibility binding. Partial curve inputs retain parsed metadata; complete rig inputs
 * materialize it externally. Actually loaded original reference bytes and typed inputs stay distinct. */
public final class SourceAniCurveInputs {
    private record Mapping(String sourceHash,String resource,String hash,ContentId clip,ContentId rig,
                           String metadata,String metadataHash,String proof,String proofHash) { }
    public record Provenance(SourceAssetIdentity original,SourceAssetIdentity converted,String clip,int keyedNodes,
                             SourceAssetIdentity metadata,SourceAssetIdentity proof,String sourceProjectionSha256,boolean originalDecoded,long decoderCallsDuringLoad) {
        public Provenance(SourceAssetIdentity original,SourceAssetIdentity converted,String clip,int keyedNodes){this(original,converted,clip,keyedNodes,null,null,null,true,-1);}
        public Provenance withDecoderCalls(long count){return new Provenance(original,converted,clip,keyedNodes,metadata,proof,sourceProjectionSha256,originalDecoded,count);}
    }
    public record Selection(ZoaAniFile data,Provenance provenance) { }
    private static final String INDEX=(ContentIdentity.namespace()+":animation-curve-inputs.json");
    @FunctionalInterface public interface ByteResources {
        ByteResources EMPTY=key->Optional.empty();
        Optional<InputStream> openOptional(String resource)throws IOException;
        default InputStream open(String resource)throws IOException{return openOptional(resource).orElseThrow(()->new java.io.FileNotFoundException(resource));}
    }
    public record Decoded(ZoaAniFile data,SourceAssetIdentity reference,Provenance provenance,long decoderCalls) { }
    public static final class Session {
        private Map<String,Mapping> mappings;
        private long generation=-1;
        private ByteResources provider;
        public void clear(){mappings=null;generation=-1;provider=null;}
        public Selection selectRig(ByteResources resources,SourceAssetIdentity original,byte[] reference,String filename)throws IOException{return SourceAniCurveInputs.selectRig(this,resources,original,reference,filename);}
        public Selection select(ByteResources resources,SourceAssetIdentity original,ZoaAniFile data)throws IOException{return SourceAniCurveInputs.select(this,resources,original,data);}
        public Decoded decode(ByteResources resources,String logical,byte[] reference,String filename,long generation)throws IOException{
            long before=dev.capsulearena.format.ZoaAniParser.decoderCallsOnThisThread();var identity=SourceAssetIdentity.loadedBytes(logical,reference,generation);
            var selected=selectRig(resources,identity,reference,filename);ZoaAniFile data;
            if(selected!=null)data=selected.data();else{data=dev.capsulearena.format.ZoaAniParser.parse(reference,filename);selected=select(resources,identity,data);}
            long calls=dev.capsulearena.format.ZoaAniParser.decoderCallsOnThisThread()-before;
            if(selected!=null&&!selected.provenance().originalDecoded()&&calls!=0)throw new IllegalStateException("typed rig loader called raw ANI decoder");
            return new Decoded(selected==null?data:selected.data(),identity,selected==null?null:selected.provenance().withDecoderCalls(calls),calls);
        }
        public Set<String> sourceResources(ByteResources resources,long generation)throws IOException{return Set.copyOf(index(this,resources,generation).keySet());}
        public Set<String> inputResources(ByteResources resources,long generation)throws IOException{
            var paths=new HashSet<String>();paths.add(INDEX);for(var row:index(this,resources,generation).values()){paths.add(row.resource);if(row.metadata!=null){paths.add(row.metadata);paths.add(row.proof);}}return Set.copyOf(paths);
        }
    }
    private static final Session CLIENT=new Session();
    private SourceAniCurveInputs() { }
    public static void clear(){CLIENT.clear();}
    public static Decoded decode(ByteResources resources,String logical,byte[] reference,String filename,long generation)throws IOException{return CLIENT.decode(resources,logical,reference,filename,generation);}
    public static Selection selectRig(ByteResources resources,SourceAssetIdentity original,byte[] reference,String filename)throws IOException{return CLIENT.selectRig(resources,original,reference,filename);}
    public static Selection select(ByteResources resources,SourceAssetIdentity original,ZoaAniFile data)throws IOException{return CLIENT.select(resources,original,data);}

    /** Complete typed data path. Original bytes serve only as the loaded hash/equality reference. */
    private static Selection selectRig(Session session,ByteResources resources,SourceAssetIdentity original,byte[] reference,String filename)throws IOException {
        var selected=index(session,resources,original.generation()).get(original.resource());
        if(selected==null||selected.metadata==null)return null;
        if(!selected.sourceHash.equals(original.sha256())||!FolderPack.sha256(reference).equals(original.sha256()))throw new IllegalArgumentException("rig source reference hash differs");
        byte[] curves=qualified(resources,selected.resource,selected.hash,16*1024*1024),metadata=qualified(resources,selected.metadata,selected.metadataHash,16*1024*1024),proof=qualified(resources,selected.proof,selected.proofHash,2*1024*1024);
        var clip=AnimationDocument.decode(curves);var rig=AnimationRigDocument.decode(metadata);
        if(!clip.id().equals(selected.clip)||!clip.model().equals(selected.rig)||!rig.id().equals(selected.rig))throw new IllegalArgumentException("rig/curve selected identity differs");
        var projected=SourceAniRigProjection.materialize(rig,clip,proof,filename);
        if(!Arrays.equals(projected.sourceProjection(),reference))throw new IllegalArgumentException("complete rig/curve source projection differs");
        int keyed=(int)projected.data().getBones().stream().filter(n->!n.getRotKeys().isEmpty()).count();long generation=original.generation();
        var provenance=new Provenance(original,SourceAssetIdentity.parsedBytes(selected.resource.toString(),curves,generation),clip.id().value(),keyed,
                SourceAssetIdentity.parsedBytes(selected.metadata.toString(),metadata,generation),SourceAssetIdentity.parsedBytes(selected.proof.toString(),proof,generation),FolderPack.sha256(projected.sourceProjection()),false,-1);
        return new Selection(projected.data(),provenance);
    }

    private static Selection select(Session session,ByteResources resources,SourceAssetIdentity original,ZoaAniFile data)throws IOException {
        var selected=index(session,resources,original.generation()).get(original.resource());
        if(selected==null)return null;
        if(selected.metadata!=null)throw new IllegalStateException("complete rig input must use the typed selector");
        if(!selected.sourceHash.equals(original.sha256()))throw new IllegalArgumentException("external animation original hash differs");
        byte[] bytes=qualified(resources,selected.resource,selected.hash,16*1024*1024);
        var document=AnimationDocument.decode(bytes);
        if(!document.id().equals(selected.clip)||!document.model().equals(selected.rig))throw new IllegalArgumentException("external animation clip/rig identity differs");
        var converted=apply(data,document);
        int keyed=(int)data.getBones().stream().filter(b->!b.getRotKeys().isEmpty()).count();
        return new Selection(converted,new Provenance(original,SourceAssetIdentity.parsedBytes(selected.resource.toString(),bytes,original.generation()),document.id().value(),keyed));
    }
    /** Source-specific rig binding and exact validation, not a second animation evaluator. */
    public static ZoaAniFile apply(ZoaAniFile source,AnimationDocument document) {
        if(document.ticksPerSecond()!=30||document.duration()!=source.getNumFrames()||!document.tracks().isEmpty()||!document.markers().isEmpty()
                ||document.intervalTracks().size()!=source.getBoneCount())throw new IllegalArgumentException("external animation source frame/node/clock domain differs");
        var tracks=new HashMap<String,IntervalPoseTrack>();document.intervalTracks().forEach(t->tracks.put(t.node(),t));
        var bones=new ArrayList<ZoaAniFile.AniBone>();
        for(var bone:source.getBones()) {
            var track=tracks.get("node_"+bone.getIndex());if(track==null)throw new IllegalArgumentException("external animation source node absent");
            if(bone.getRotKeys().isEmpty()) {
                if(track.rawSqt())throw new IllegalArgumentException("external animation changed the source rotation gate");
                equal(bone.getRestLocalTM(),track.matrix());
                // Rotationless scale/position keys can still be consumed by transition SQT.
                // They remain in original metadata until a complete rig/transition input exists.
                bones.add(bone);
            } else {
                if(!track.rawSqt())throw new IllegalArgumentException("external animation replaced keyed SQT with affine");
                equal(bone.getScaleKeys(),track.scale());equal(bone.getRotKeys(),track.rotation());equal(bone.getPosKeys(),track.translation());
                bones.add(new ZoaAniFile.AniBone(bone.getIndex(),bone.getName(),bone.getRestLocalTM(),bone.getRestWorldTM(),bone.getRestScale(),bone.getRestQuat(),bone.getRestPos(),
                        keys(track.scale()),keys(track.rotation()),keys(track.translation())));
            }
        }
        return new ZoaAniFile(source.getVersion(),source.getNumFrames(),List.copyOf(bones),source.getFilename());
    }
    private static List<ZoaAniFile.AniKeyframe> keys(List<IntervalPoseTrack.Span> spans){return spans.stream().map(s->{float[] value=new float[s.values().size()];for(int i=0;i<value.length;i++)value[i]=s.values().get(i);return new ZoaAniFile.AniKeyframe(s.start(),s.end(),value);}).toList();}
    private static void equal(List<ZoaAniFile.AniKeyframe> original,List<IntervalPoseTrack.Span> converted){
        if(original.size()!=converted.size())throw new IllegalArgumentException("external animation key count differs");
        for(int i=0;i<original.size();i++){var a=original.get(i);var b=converted.get(i);if(a.startFrame()!=b.start()||a.endFrame()!=b.end())throw new IllegalArgumentException("external animation interval differs");equal(a.values(),b.values());}
    }
    private static void equal(float[] original,List<Float> converted){if(original.length!=converted.size())throw new IllegalArgumentException("external animation tuple width differs");for(int i=0;i<original.length;i++)if(Float.floatToRawIntBits(original[i])!=Float.floatToRawIntBits(converted.get(i)))throw new IllegalArgumentException("external animation coefficient differs");}
    private static Map<String,Mapping> index(Session session,ByteResources resources,long generation)throws IOException {
        if(session.mappings!=null&&session.generation==generation&&session.provider==resources)return session.mappings;
        boolean hasIndex;try(var input=resources.openOptional(INDEX).orElse(null)){hasIndex=input!=null;}var candidate=new LinkedHashMap<String,Mapping>();
        if(hasIndex) {
            var root=JsonParser.parseString(new String(read(resources,INDEX,1024*1024),StandardCharsets.UTF_8)).getAsJsonObject();fields(root,"schemaVersion","mappings");
            int version=root.get("schemaVersion").getAsBigDecimal().intValueExact();if(version!=1&&version!=2)throw new IllegalArgumentException("external animation index version");
            var rows=root.getAsJsonArray("mappings");if(rows.size()>256)throw new IllegalArgumentException("external animation index count budget");
            for(var item:rows){var row=item.getAsJsonObject();
                if(version==1)fields(row,"sourceResource","sourceSha256","clipResource","clipSha256","clip","rig");else fields(row,"sourceResource","sourceSha256","clipResource","clipSha256","clip","rig","metadataResource","metadataSha256","proofResource","proofSha256");
                var target=resource(row.get("sourceResource").getAsString());
                var m=new Mapping(row.get("sourceSha256").getAsString(),resource(row.get("clipResource").getAsString()),row.get("clipSha256").getAsString(),new ContentId(row.get("clip").getAsString()),new ContentId(row.get("rig").getAsString()),
                        version==2?resource(row.get("metadataResource").getAsString()):null,version==2?row.get("metadataSha256").getAsString():null,version==2?resource(row.get("proofResource").getAsString()):null,version==2?row.get("proofSha256").getAsString():null);
                if(!m.sourceHash.matches("[a-f0-9]{64}")||!m.hash.matches("[a-f0-9]{64}")||candidate.putIfAbsent(target,m)!=null)throw new IllegalArgumentException("external animation hash or duplicate source");
                if(version==2&&(!m.metadataHash.matches("[a-f0-9]{64}")||!m.proofHash.matches("[a-f0-9]{64}")))throw new IllegalArgumentException("rig/proof hash domain");
            }
        }
        session.mappings=Map.copyOf(candidate);session.generation=generation;session.provider=resources;return session.mappings;
    }
    private static byte[] read(ByteResources resources,String path,int max)throws IOException{try(var stream=resources.open(path)){byte[] bytes=stream.readNBytes(max+1);if(bytes.length>max)throw new IOException("external animation input byte budget");return bytes;}}
    private static byte[] qualified(ByteResources resources,String path,String hash,int max)throws IOException{byte[] bytes=read(resources,path,max);if(!FolderPack.sha256(bytes).equals(hash))throw new IllegalArgumentException("external animation input hash differs");return bytes;}
    private static String resource(String text){return new ContentId(text).value();}
    private static void fields(JsonObject object,String...expected){if(!object.keySet().equals(Set.of(expected)))throw new IllegalArgumentException("external animation fields");}
}
