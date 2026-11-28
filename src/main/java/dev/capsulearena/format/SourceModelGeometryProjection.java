package dev.capsulearena.format;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private layout/name/property binding. Geometry values come from neutral documents, never this proof. */
public final class SourceModelGeometryProjection {
    public record Inputs(ModelRigDocument rig,MeshDataDocument geometry,byte[] binding) { }
    public record Materialized(ZoaModFile data,byte[] sourcePrefix) { }
    private SourceModelGeometryProjection() { }
    private static ContentId texture(String path){return path.isEmpty()||path.equals("-1")?null:new ContentId("imported:texture-alias/"+FolderPack.sha256(path.getBytes(StandardCharsets.UTF_8)));}
    public static Inputs inputs(byte[] reference,ZoaModFile source,ContentId rigId,ContentId modelId){
        var rig=SourceModelRigProjection.document(source,rigId,modelId);var surfaces=new ArrayList<MeshDataDocument.Surface>();
        for(var m:source.getMaterials()){float[] values=new float[17];System.arraycopy(m.diffuse(),0,values,0,4);System.arraycopy(m.ambient(),0,values,4,4);System.arraycopy(m.specular(),0,values,8,4);System.arraycopy(m.emissive(),0,values,12,4);values[16]=m.specularPower();surfaces.add(new MeshDataDocument.Surface("surface_"+m.index(),texture(m.texturePath()),MeshDataDocument.words(values)));}
        var nodes=new ArrayList<MeshDataDocument.Node>();
        for(var n:source.getBones()){
            MeshDataDocument.Mesh geometry=null;var m=n.getMesh();if(m!=null){if(m.isSkinned())throw new IllegalArgumentException("type2 deformation is not source-qualified by this profile");
                var layout=switch(m.getSourceVertexStride()){case 24->MeshDataDocument.Layout.POSITION_NORMAL;case 32->MeshDataDocument.Layout.POSITION_NORMAL_UV;default->throw new IllegalArgumentException("source mesh layout unsupported");};
                int[] words=new int[m.getVertices().length*layout.words];int at=0;for(var v:m.getVertices())for(float value:layout==MeshDataDocument.Layout.POSITION_NORMAL?new float[]{v.x(),v.y(),v.z(),v.nx(),v.ny(),v.nz()}:new float[]{v.x(),v.y(),v.z(),v.nx(),v.ny(),v.nz(),v.u(),v.v()})words[at++]=Float.floatToRawIntBits(value);
                int[] indices=new int[m.getIndices().length];for(int i=0;i<indices.length;i++)indices[i]=Short.toUnsignedInt(m.getIndices()[i]);var ranges=Arrays.stream(m.getMatGroups()).map(g->new MeshDataDocument.Range(g.startFaceVert(),g.faceCount(),g.materialId())).toList();geometry=new MeshDataDocument.Mesh(layout,words,indices,ranges);
            }nodes.add(new MeshDataDocument.Node("node_"+n.getIndex(),MeshDataDocument.words(n.getSourceBounds().words()),geometry));
        }
        var document=new MeshDataDocument(modelId,surfaces,nodes);byte[] binding=capture(reference,source);var materialized=materialize(rig,document,binding,source.getFilename());requirePrefix(reference,materialized.sourcePrefix());return new Inputs(rig,document,binding);
    }
    private static byte[] capture(byte[] reference,ZoaModFile source){
        var b=ByteBuffer.wrap(reference).order(ByteOrder.LITTLE_ENDIAN);if(reference.length<25)throw new IllegalArgumentException("source model header");int materials=b.getInt(9),names=b.getInt(13),boneNames=b.getInt(17);if(materials!=source.getMaterials().size()||names!=source.getObjectCount()||boneNames<0)throw new IllegalArgumentException("source table domain differs");
        int table=Math.toIntExact(25L+256L*(names+boneNames));int header=headerSize(reference[8]);var root=new JsonObject();root.addProperty("format","source-model-layout-binding");root.addProperty("version",1);root.addProperty("header",base64(slice(reference,0,25)));root.addProperty("names",base64(slice(reference,25,table)));var textures=new JsonArray();
        for(int i=0;i<materials;i++)textures.add(base64(slice(reference,table+i*580+68,table+(i+1)*580)));root.add("textures",textures);int cursor=Math.toIntExact((long)table+580L*materials);var nodes=new JsonArray();
        for(var n:source.getBones()){
            var row=new JsonObject();byte[] h=slice(reference,cursor,cursor+header);row.addProperty("header",base64(h));row.addProperty("nodeId",Integer.toUnsignedString(b.getInt(cursor+header+232)));cursor+=header+264;byte[] localNames=new byte[0],collision=new byte[0];
            if(n.getMesh()!=null){var m=n.getMesh();int count=m.getSourceLocalNames().size();localNames=slice(reference,cursor+16,Math.toIntExact(cursor+16L+256L*count));cursor=Math.toIntExact(cursor+16L+256L*count+(long)m.getVertices().length*m.getSourceVertexStride()+2L*m.getIndices().length+12L*m.getMatGroups().length);}
            else if(Byte.toUnsignedInt(h[0])==6){collision=slice(reference,cursor,cursor+132);cursor+=132;}
            row.addProperty("meshNames",base64(localNames));row.addProperty("collision",base64(collision));nodes.add(row);
        }
        if(cursor!=source.getKudizOffset())throw new IllegalArgumentException("source geometry closure differs");root.add("nodes",nodes);root.addProperty("geometryBytes",cursor);return(new GsonBuilder().setPrettyPrinting().create().toJson(root)+"\n").getBytes(StandardCharsets.UTF_8);
    }
    public static Materialized materialize(ModelRigDocument rig,MeshDataDocument geometry,byte[] binding,String filename){
        if(binding.length>8*1024*1024)throw new IllegalArgumentException("model binding byte budget");
        geometry.bind(rig);
        return materializeParsed(rig,geometry,JsonParser.parseString(new String(binding,StandardCharsets.UTF_8)).getAsJsonObject(),filename);
    }
    public static Materialized materializeLayout(ModelRigDocument rig,MeshDataDocument geometry,JsonObject binding,String filename){
        if(binding.toString().getBytes(StandardCharsets.UTF_8).length>8*1024*1024)throw new IllegalArgumentException("model binding byte budget");
        geometry.bind(rig);
        return materializeParsed(rig,geometry,binding,filename);
    }
    private static Materialized materializeParsed(ModelRigDocument rig,MeshDataDocument geometry,JsonObject root,String filename){
        fields(root,"format","version","header","names","textures","nodes","geometryBytes");
        if(!root.get("format").getAsString().equals("source-model-layout-binding")||root.get("version").getAsBigDecimal().intValueExact()!=1)throw new IllegalArgumentException("source binding version");
        byte[] header=unbase64(root.get("header"));if(header.length!=25)throw new IllegalArgumentException("source header width");var h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);if(h.getInt(4)!=0x00414f5a)throw new IllegalArgumentException("source header identity");
        int materialCount=h.getInt(9),nameCount=h.getInt(13),boneNames=h.getInt(17),meshCount=h.getInt(21),nodeHeader=headerSize(header[8]);
        byte[] names=unbase64(root.get("names"));if(materialCount!=geometry.surfaces().size()||nameCount!=rig.nodes().size()||boneNames<0||(long)names.length!=256L*(nameCount+boneNames))throw new IllegalArgumentException("source binding counts");
        var textures=root.getAsJsonArray("textures");var nodeBindings=root.getAsJsonArray("nodes");if(textures.size()!=materialCount||nodeBindings.size()!=nameCount)throw new IllegalArgumentException("source binding table domain");
        var out=new LE();out.bytes(header);out.bytes(names);var materials=new ArrayList<ZoaMaterial>();
        for(int i=0;i<materialCount;i++){
            var s=geometry.surfaces().get(i);byte[] cell=unbase64(textures.get(i));if(cell.length!=512)throw new IllegalArgumentException("source texture cell width");String path=name(cell,0,512);if(!Objects.equals(texture(path),s.texture()))throw new IllegalArgumentException("texture alias binding differs");int[] words=s.channels();out.words(words);out.bytes(cell);float[] values=MeshDataDocument.floats(words);
            materials.add(new ZoaMaterial(i,Arrays.copyOfRange(values,0,4),Arrays.copyOfRange(values,4,8),Arrays.copyOfRange(values,8,12),Arrays.copyOfRange(values,12,16),values[16],path));
        }
        var bones=new ArrayList<ZoaBone>();var nodeIndices=new HashMap<String,Integer>();for(int i=0;i<rig.nodes().size();i++)nodeIndices.put(rig.nodes().get(i).id(),i);int meshes=0;
        for(int i=0;i<nameCount;i++){
            var n=rig.nodes().get(i);var data=geometry.nodes().get(i);var proof=nodeBindings.get(i).getAsJsonObject();fields(proof,"header","nodeId","meshNames","collision");byte[] raw=unbase64(proof.get("header"));if(raw.length!=nodeHeader)throw new IllegalArgumentException("source node header width");int type=Byte.toUnsignedInt(raw[0]),format=Byte.toUnsignedInt(raw[1]);if(type==2)throw new IllegalArgumentException("unqualified type2 deformation");
            out.bytes(raw);out.words(n.localReference());out.words(n.scaleReference());out.words(n.rotationReference());out.words(n.translationReference());out.words(n.modelReference());out.words(n.inverseBindReference());out.i32(Integer.parseUnsignedInt(proof.get("nodeId").getAsString()));int parent=n.parent()==null?-1:nodeIndices.get(n.parent());out.i32(parent);out.words(data.bounds());
            byte[] meshNames=unbase64(proof.get("meshNames")),collision=unbase64(proof.get("collision"));ZoaMesh mesh=null;
            if(type==1){
                var m=data.mesh();if(m==null||meshNames.length%256!=0||collision.length!=0||(format==1?MeshDataDocument.Layout.POSITION_NORMAL:format==2?MeshDataDocument.Layout.POSITION_NORMAL_UV:null)!=m.layout())throw new IllegalArgumentException("source mesh binding/layout differs");
                int[] words=m.vertexWords(),indices=m.indices();int vertices=words.length/m.layout().words;out.i32(vertices);out.i32(indices.length/3);out.i32(m.ranges().size());out.i32(meshNames.length/256);out.bytes(meshNames);out.words(words);short[] bank=new short[indices.length];for(int j=0;j<indices.length;j++){out.u16(indices[j]);bank[j]=(short)indices[j];}
                var groups=new ZoaMesh.MaterialGroup[m.ranges().size()];for(int j=0;j<groups.length;j++){var r=m.ranges().get(j);out.i32(r.firstIndex());out.i32(r.triangles());out.i32(r.surfaceSlot());groups[j]=new ZoaMesh.MaterialGroup(r.firstIndex(),r.triangles(),r.surfaceSlot());}
                var values=new ZoaVertex[vertices];for(int v=0;v<vertices;v++){int at=v*m.layout().words;values[v]=new ZoaVertex(f(words[at]),f(words[at+1]),f(words[at+2]),f(words[at+3]),f(words[at+4]),f(words[at+5]),m.layout().words==8?f(words[at+6]):0,m.layout().words==8?f(words[at+7]):0);}
                var aliases=new ArrayList<String>();for(int j=0;j<meshNames.length;j+=256)aliases.add(name(meshNames,j,256));mesh=new ZoaMesh(values,bank,groups,false,m.layout().words*4,aliases);meshes++;
            }else{
                if(data.mesh()!=null||meshNames.length!=0||collision.length!=(type==6?132:0))throw new IllegalArgumentException("source helper binding differs");out.bytes(collision);
            }
            var nodeBytes=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);int properties=nodeHeader>=6?nodeBytes.getInt(2):0,factor=nodeHeader>=10?nodeBytes.getInt(6):0;
            bones.add(new ZoaBone(i,objectName(names,i*256),parent,mesh==null?ZoaBone.CLASS_DUMMY:ZoaBone.CLASS_MESH,false,ModelRigDocument.floats(n.translationReference()),ModelRigDocument.floats(n.rotationReference()),ModelRigDocument.floats(n.scaleReference()),ModelRigDocument.floats(n.localReference()),ModelRigDocument.floats(n.modelReference()),ModelRigDocument.floats(n.inverseBindReference()),mesh,properties,factor,format,SourceModelCommonBounds.Bounds.of(MeshDataDocument.floats(data.bounds()))));
        }
        // The source header's mesh summary is preserved verbatim, independently
        // from the actual object payload count (native LoadModel 10021B40).
        byte[] prefix=out.result();if(prefix.length!=root.get("geometryBytes").getAsBigDecimal().intValueExact())throw new IllegalArgumentException("source geometry extent differs");return new Materialized(new ZoaModFile(filename,List.copyOf(materials),List.copyOf(bones),nameCount-meshes,meshes,prefix.length),prefix);
    }
    public static void requirePrefix(byte[] reference,byte[] prefix){if(prefix.length>reference.length||!Arrays.equals(prefix,0,prefix.length,reference,0,prefix.length))throw new IllegalArgumentException("typed model source prefix projection differs");}
    private static int headerSize(byte minor){int v=Byte.toUnsignedInt(minor);return 2+(v>3?4:0)+(v>4?4:0);}
    private static float f(int word){return Float.intBitsToFloat(word);}
    private static byte[] slice(byte[] bytes,int start,int end){if(start<0||end<start||end>bytes.length)throw new IllegalArgumentException("source layout range");return Arrays.copyOfRange(bytes,start,end);}
    private static String base64(byte[] bytes){return Base64.getEncoder().encodeToString(bytes);}
    private static byte[] unbase64(JsonElement value){return Base64.getDecoder().decode(value.getAsString());}
    private static String name(byte[] bytes,int start,int length){int end=start;while(end+1<start+length&&(bytes[end]!=0||bytes[end+1]!=0))end+=2;return new String(bytes,start,end-start,StandardCharsets.UTF_16LE);}
    private static String objectName(byte[] bytes,int start){var result=new StringBuilder();for(int at=start;at<start+256;at+=2){char c=(char)((bytes[at]&255)|((bytes[at+1]&255)<<8));if(c==0)break;result.append(c);}return result.toString();}
    private static void fields(JsonObject value,String...names){if(!value.keySet().equals(Set.of(names)))throw new IllegalArgumentException("source model binding fields");}
    private static final class LE {
        private final ByteArrayOutputStream out=new ByteArrayOutputStream();
        void i32(int n){out.write(n);out.write(n>>>8);out.write(n>>>16);out.write(n>>>24);}
        void u16(int n){if(n<0||n>65535)throw new IllegalArgumentException("source index exceeds unsigned16");out.write(n);out.write(n>>>8);}
        void bytes(byte[] value){out.writeBytes(value);if(out.size()>64*1024*1024)throw new IllegalArgumentException("source model prefix budget");}
        void words(int[] values){for(int n:values)i32(n);}
        void words(List<String> values){for(String n:values)i32(Integer.parseUnsignedInt(n,16));}
        byte[] result(){if(out.size()>64*1024*1024)throw new IllegalArgumentException("source model prefix budget");return out.toByteArray();}
    }
}
