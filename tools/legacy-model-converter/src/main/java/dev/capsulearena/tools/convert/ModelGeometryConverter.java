package dev.capsulearena.tools.convert;

import dev.combatcontent.protocol.*;
import dev.capsulearena.format.*;
import java.nio.*;
import java.util.*;

/** Optional offline adapter. Geometry preview is deliberately NOT a full import. */
public final class ModelGeometryConverter {
    public static final int MAX_SOURCE_BYTES=64*1024*1024;
    private ModelGeometryConverter(){}
    public record Recipe(ContentId id,float unitsToBlocks,boolean reflectZ,boolean reverseTriangles){
        public Recipe {
            Objects.requireNonNull(id);
            if(!Float.isFinite(unitsToBlocks)||unitsToBlocks<=0)throw new IllegalArgumentException("explicit finite positive unit conversion required");
        }
    }
    public record Issue(String severity,String feature,String location,String detail){}
    public record SourceNode(int index,String originalName,int parent,int properties,int textureFactor,
                             boolean skinned,List<String> localWords,List<String> worldWords,List<String> inverseBindWords){}
    public record SourceMaterial(int index,String originalTexturePath,List<String> colorAndPowerWords){}
    public record Report(String adapter,String sourceName,String sourceSha256,int sourceBytes,Recipe recipe,
                         boolean geometryProduced,boolean fullMigrationReady,List<Issue> issues,
                         List<SourceNode> sourceNodes,List<SourceMaterial> sourceMaterials,
                         int triangleCount,int normalizedNormals,double maximumWorldResidual,
                         int unconvertedTailBytes,String unconvertedTailSha256){
        public Report{issues=List.copyOf(issues);sourceNodes=List.copyOf(sourceNodes);sourceMaterials=List.copyOf(sourceMaterials);}
    }
    public record Result(ModelDocument model,Report report,PoseDocument storedPose){
        public Result(ModelDocument model,Report report){this(model,report,null);}
    }

    public static Result convert(byte[] bytes,String sourceName,Recipe recipe){
        return convertInternal(bytes,sourceName,recipe,null);
    }
    public static Result convertWithPose(byte[] bytes,String sourceName,Recipe recipe,ContentId storedPoseId){
        Objects.requireNonNull(storedPoseId);if(storedPoseId.equals(recipe.id()))throw new IllegalArgumentException("pose/model pack IDs must differ");
        return convertInternal(bytes,sourceName,recipe,storedPoseId);
    }
    private static Result convertInternal(byte[] bytes,String sourceName,Recipe recipe,ContentId storedPoseId){
        Objects.requireNonNull(bytes);Objects.requireNonNull(sourceName);Objects.requireNonNull(recipe);
        if(bytes.length>MAX_SOURCE_BYTES)throw new IllegalArgumentException("source byte budget exceeded");
        var issues=new ArrayList<Issue>();var sources=new ArrayList<SourceNode>();var materials=new ArrayList<SourceMaterial>();
        ModelDocument output=null;PoseDocument storedPose=null;int triangles=0,normalized=0,tailBytes=0;String tailHash="";double residual=0;
        issues.add(new Issue("UNSUPPORTED","full-presentation","model",
                "Explicit geometry-preview mode uses original untextured white unlit surfaces. Materials, textures, visibility, animation, sockets, effects, collision and gameplay are NOT migrated."));
        try{
            if(bytes.length<25||Byte.toUnsignedInt(bytes[8])!=5)throw new IllegalArgumentException("only the explicit minor-5 model layout is supported by this adapter increment");
            var header=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            for(int offset:new int[]{9,13,17,21})if(header.getInt(offset)<0||header.getInt(offset)>4096)throw new IllegalArgumentException("source header count budget at "+offset);
            var source=ZoaModParser.parse(bytes,sourceName);
            if(source.getObjectCount()>4096||source.getMaterials().size()>4096)throw new IllegalArgumentException("source object/material budget");
            for(var material:source.getMaterials()){
                var words=new ArrayList<String>();
                for(var values:List.of(material.diffuse(),material.ambient(),material.specular(),material.emissive()))words.addAll(words(values));
                words.add(word(material.specularPower()));
                materials.add(new SourceMaterial(material.index(),material.texturePath(),List.copyOf(words)));
            }
            if(source.getKudizOffset()>=0&&source.getKudizOffset()<bytes.length){
                tailBytes=bytes.length-source.getKudizOffset();tailHash=FolderPack.sha256(Arrays.copyOfRange(bytes,source.getKudizOffset(),bytes.length));
                issues.add(new Issue("UNSUPPORTED","embedded-tail","model","Embedded resource/material overrides/OBS tail retained by hash only; not interpreted or executed."));
            }
            var nodes=new ArrayList<ModelDocument.Node>();var surfaces=new ArrayList<ModelDocument.Material>();var meshes=new ArrayList<ModelDocument.Mesh>();
            for(int i=0;i<source.getMaterials().size();i++)surfaces.add(new ModelDocument.Material(material(i),null,List.of(1f,1f,1f,1f),List.of(0f,0f,0f),"opaque",.5f,false));
            for(var bone:source.getBones())sources.add(new SourceNode(bone.getIndex(),bone.getName(),bone.getParentId(),bone.getSourceProperties(),bone.getSourceTextureFactor(),bone.isSkinned(),
                    words(bone.getLocalTM()),words(bone.getWorldTM()),words(bone.getOffsetTM())));
            int copiedVertices=0;
            for(var bone:source.getBones()){
                int i=bone.getIndex();if(i!=nodes.size())throw new IllegalArgumentException("noncanonical source node order");
                if(bone.isSkinned())throw new IllegalArgumentException("weighted/skinned node is not representable by rigid protocol: "+i);
                nodes.add(new ModelDocument.Node(node(i),bone.getParentId()<0?null:node(bone.getParentId()),convertMatrix(bone.getLocalTM(),recipe)));
                var mesh=bone.getMesh();if(mesh==null)continue;
                if(mesh.isSkinned())throw new IllegalArgumentException("weighted mesh is unsupported");
                var indices=mesh.getIndices();var vertices=mesh.getVertices();var covered=new BitSet(indices.length);
                for(int g=0;g<mesh.getMatGroups().length;g++){
                    var group=mesh.getMatGroups()[g];long end=(long)group.startFaceVert()+3L*group.faceCount();
                    if(group.startFaceVert()<0||group.startFaceVert()%3!=0||group.faceCount()<0||group.faceCount()>100_000||end>indices.length
                            ||group.materialId()<0||group.materialId()>=surfaces.size())throw new IllegalArgumentException("invalid material/index range at node "+i+" group "+g);
                    var remap=new LinkedHashMap<Integer,Integer>();var points=new ArrayList<ModelDocument.Vertex>();var faces=new ArrayList<Integer>();
                    for(int at=group.startFaceVert();at<(int)end;at+=3)for(int corner=0;corner<3;corner++){
                        int slot=at+(recipe.reverseTriangles()&&corner>0?3-corner:corner);
                        if(covered.get(slot))throw new IllegalArgumentException("overlapping triangle groups at node "+i);
                        covered.set(slot);int original=Short.toUnsignedInt(indices[slot]);
                        if(original>=vertices.length)throw new IllegalArgumentException("source index outside vertex bank at node "+i);
                        Integer mapped=remap.get(original);
                        if(mapped==null){
                            if(++copiedVertices>100_000)throw new IllegalArgumentException("output model vertex budget");
                            var v=vertices[original];double length=Math.sqrt((double)v.nx()*v.nx()+(double)v.ny()*v.ny()+(double)v.nz()*v.nz());
                            if(!(length>0)||!Double.isFinite(length))throw new IllegalArgumentException("zero/nonfinite source normal at node "+i);
                            if(Math.abs(length-1)>1e-7)normalized++;
                            float z=recipe.reflectZ()?-1:1,s=recipe.unitsToBlocks();
                            mapped=points.size();remap.put(original,mapped);
                            points.add(new ModelDocument.Vertex(List.of(v.x()*s,v.y()*s,v.z()*s*z),
                                    List.of((float)(v.nx()/length),(float)(v.ny()/length),(float)(v.nz()*z/length)),List.of(v.u(),v.v())));
                        }
                        faces.add(mapped);
                    }
                    if(!faces.isEmpty()){meshes.add(new ModelDocument.Mesh("mesh_"+i+"_"+g,node(i),material(group.materialId()),points,faces));triangles+=group.faceCount();}
                }
                if(covered.cardinality()!=indices.length)throw new IllegalArgumentException("unmapped source triangles at node "+i);
            }
            output=new ModelDocument(recipe.id(),nodes,surfaces,meshes,List.of());
            var pose=PoseSampler.bindPose(output);var storedNodes=new ArrayList<PoseDocument.NodePose>();
            for(var bone:source.getBones()){
                var expected=new ModelDocument.Node("world_probe",null,convertMatrix(bone.getWorldTM(),recipe)).localMatrix();
                var actual=pose.nodes().get(node(bone.getIndex()));
                storedNodes.add(new PoseDocument.NodePose(node(bone.getIndex()),expected));boolean differs=false;
                for(int k=0;k<16;k++){
                    double delta=Math.abs((double)actual.get(k)-expected.get(k));residual=Math.max(residual,delta);
                    if(delta>1e-5+1e-6*Math.abs(expected.get(k))){
                        if(storedPoseId==null)throw new IllegalArgumentException("serialized LocalTM hierarchy disagrees with static WorldTM at node "+bone.getIndex()+" element "+k);
                        differs=true;
                    }
                }
                if(differs)issues.add(new Issue("PRESERVED_DIFFERENCE","stored-vs-hierarchical-pose",node(bone.getIndex()),
                        "Distinct stored model-space affine retained in explicit pose "+storedPoseId+"; original LocalTM remains in model. No implicit pose selection."));
            }
            if(storedPoseId!=null){
                storedPose=new PoseDocument(storedPoseId,output.id(),"model",storedNodes);storedPose.bind(output);
                if(storedPose.encode().length>16*1024*1024)throw new IllegalArgumentException("pose document byte budget");
                issues.add(new Issue("PRESERVED","explicit-stored-pose","model","All stored model-space matrices preserved in "+storedPoseId+"; hierarchy/animation base unchanged. Source usage timing is not inferred."));
            }
            if(ModelCodec.encode(output).length>16*1024*1024)throw new IllegalArgumentException("output model document byte budget");
            if(normalized>0)issues.add(new Issue("NORMALIZED","normals","geometry",normalized+" copied group vertices normalized explicitly; zero/nonfinite normals refused."));
        }catch(RuntimeException error){
            output=null;storedPose=null;issues.add(new Issue("ERROR","geometry","model",error.getClass().getSimpleName()+": "+error.getMessage()));
        }
        return new Result(output,new Report("legacy-model-geometry/0.2",sourceName,FolderPack.sha256(bytes),bytes.length,recipe,output!=null,false,
                issues,sources,materials,triangles,normalized,residual,tailBytes,tailHash),storedPose);
    }
    private static String node(int i){return "node_"+i;}
    private static String material(int i){return "surface_"+i;}
    /** Row-vector row-major storage is column-vector transpose storage without a memory reorder.
     * C * transpose(M) * inverse(C), C = units * diag(1,1,+/-1). No TRS decomposition. */
    private static List<Float> convertMatrix(float[] original,Recipe recipe){
        if(original==null||original.length!=16)throw new IllegalArgumentException("explicit serialized affine matrix required");
        var result=new ArrayList<Float>(16);float[] axis={1,1,recipe.reflectZ()?-1:1};
        for(int col=0;col<4;col++)for(int row=0;row<4;row++){
            float value=original[col*4+row];
            if(row<3)value*=axis[row];if(col<3)value*=axis[col];
            if(col==3&&row<3)value*=recipe.unitsToBlocks();result.add(value);
        }
        return List.copyOf(result);
    }
    private static String word(float value){return String.format(Locale.ROOT,"%08x",Float.floatToRawIntBits(value));}
    private static List<String> words(float[] values){if(values==null)return List.of();var result=new ArrayList<String>();for(float v:values)result.add(word(v));return List.copyOf(result);}
}
