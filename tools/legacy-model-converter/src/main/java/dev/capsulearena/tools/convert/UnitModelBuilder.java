package dev.capsulearena.tools.convert;

import dev.capsulearena.format.SourceModelGeometryProjection;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;
import dev.combatcontent.protocol.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The engine form of a new unit's model: the rigid per-node meshes every original unit uses, written in the
 * original layout so the same parser, projections and checks apply as for the originals. A skinned triangle
 * follows the joint carrying most of its weight; when its second joint carries at least {@code overlap} of
 * the weight it is copied onto that joint too, which keeps bends closed. The protocol's right-handed space
 * (+Y up, -Z forward) becomes the engine's left-handed one (+Y up, -Z forward, unit's left at +X) by mirroring
 * X, and lengths are scaled into engine model units. Triangles are written with two corners swapped, so their
 * front faces stay front faces under the mirror (checked in the client: unswapped, the model rendered inside out). */
final class UnitModelBuilder {
    /** File-format words every original model carries (all 1,665: version C6E9, magic ZOA, minor 5). */
    private static final int FILE_VERSION=0xC6E9,MAGIC=0x00414F5A,MINOR=5,NAME_CELL=256,TEXTURE_CELL=512;
    /** Original node record headers: mesh nodes (type 1, format 2 = position/normal/uv) and helpers (type 5),
     * properties 0, texture factor -1, as in 50,692 and 39,606 original nodes. */
    private static final int MESH_TYPE=1,HELPER_TYPE=5,FORMAT_UV=2,HELPER_FORMAT=0,PROPERTIES=0,TEXTURE_FACTOR=-1;
    /** The material channel words originals use most often (681 of 4,008 sampled materials). */
    private static final int[] MATERIAL={0x3f800000,0x3f800000,0x3f800000,0x3f800000,0x3ef0f0f2,0x3ef0f0f2,0x3ef0f0f2,0x3f800000,
            0,0,0,0x3f800000,0,0,0,0x3f800000,0};

    /** @param nodes the engine node order: the model's nodes, then one helper node per socket */
    record Built(byte[] prefix,ZoaModFile model,SourceModelGeometryProjection.Inputs documents,List<ModelDocument.Node> nodes,Map<String,float[]> restWorld){}
    record MaterialSpec(float[] diffuseRgba,float[] emissiveRgba){}

    /** @param textures generic material id -> engine texture id (digits); every used material needs one */
    static Built build(ModelDocument model,SkinDocument skin,Map<String,String> textures,float scale,float overlap,
                       String filename,ContentId rigId,ContentId modelId){
        return build(model,skin,textures,Map.of(),Map.of(),scale,overlap,filename,rigId,modelId);
    }

    /** Overload carrying per-material diffuse/emissive overrides and per-node render bitmasks. */
    static Built build(ModelDocument model,SkinDocument skin,Map<String,String> textures,
                       Map<String,MaterialSpec> materialSpecs,Map<String,Integer> nodeProperties,
                       float scale,float overlap,String filename,ContentId rigId,ContentId modelId){
        var nodes=new ArrayList<ModelDocument.Node>(model.nodes());
        var index=new HashMap<String,Integer>();for(int i=0;i<nodes.size();i++)if(index.put(nodes.get(i).id(),i)!=null)throw new IllegalArgumentException("duplicate node "+nodes.get(i).id());
        // Sockets become helper nodes, as muzzles and blade ends are in the originals; a socket that only
        // repeats an existing node's origin is that node already.
        for(var socket:model.sockets()){
            if(index.containsKey(socket.id())){
                var m=socket.localMatrix();boolean origin=true;for(int i=0;i<16;i++)if(m.get(i)!=(i%5==0?1f:0f))origin=false;
                if(origin&&socket.id().equals(socket.node()))continue;
                throw new IllegalArgumentException("socket name repeats a node: "+socket.id());
            }
            index.put(socket.id(),nodes.size());nodes.add(new ModelDocument.Node(socket.id(),socket.node(),socket.localMatrix()));
        }
        for(int i=0;i<nodes.size();i++){var p=nodes.get(i).parent();if(p!=null&&index.get(p)>=i)throw new IllegalArgumentException("parent after child: "+nodes.get(i).id());}
        // Engine-space local and rest world matrices (column vectors, column-major arrays).
        var local=new float[nodes.size()][];var world=new float[nodes.size()][];
        for(int i=0;i<nodes.size();i++){
            local[i]=convert(floats(nodes.get(i).localMatrix()),scale);
            var p=nodes.get(i).parent();world[i]=p==null?local[i]:mul(world[index.get(p)],local[i]);
        }
        // Rigid segments: per engine node, vertices in that node's local space.
        var segments=new LinkedHashMap<Integer,Map<String,Segment>>();
        var materials=new ArrayList<String>();var materialSlot=new HashMap<String,Integer>();
        var skinned=new HashMap<String,SkinDocument.MeshWeights>();if(skin!=null)for(var m:skin.meshes())skinned.put(m.mesh(),m);
        var jointNode=new int[skin==null?0:skin.joints().size()];var inverseBind=new float[jointNode.length][];
        for(int j=0;j<jointNode.length;j++){var joint=skin.joints().get(j);jointNode[j]=index.get(joint.node());inverseBind[j]=convertInverse(floats(joint.inverseBind()),scale);}
        for(int meshOrdinal=0;meshOrdinal<model.meshes().size();meshOrdinal++){
            var mesh=model.meshes().get(meshOrdinal);
            int slot=materialSlot.computeIfAbsent(mesh.material(),m->{if(!textures.containsKey(m))throw new IllegalArgumentException("no engine texture for material "+m);materials.add(m);return materials.size()-1;});
            var weights=skinned.get(mesh.id());var v=mesh.vertices();var idx=mesh.indices();
            for(int t=0;t<idx.size();t+=3){
                int a=idx.get(t),b=idx.get(t+1),c=idx.get(t+2);
                if(weights==null){segment(segments,index.get(mesh.node()),mesh.material(),slot).add(meshOrdinal,v,new int[]{a,c,b},IDENTITY,scale);continue;}
                var score=new HashMap<Integer,Float>();
                for(int corner:new int[]{a,c,b})for(int k=0;k<4;k++){float w=weights.weights().get(corner).get(k);if(w>0)score.merge(weights.joints().get(corner).get(k),w,Float::sum);}
                var ranked=score.entrySet().stream().sorted(Map.Entry.<Integer,Float>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).toList();
                int first=ranked.getFirst().getKey();
                segment(segments,jointNode[first],mesh.material(),slot).add(meshOrdinal,v,new int[]{a,c,b},inverseBind[first],scale);
                if(ranked.size()>1&&ranked.get(1).getValue()/3f>=overlap){int second=ranked.get(1).getKey();
                    segment(segments,jointNode[second],mesh.material(),slot).add(meshOrdinal,v,new int[]{a,c,b},inverseBind[second],scale);}
            }
        }
        byte[] prefix=write(nodes,local,world,segments,materials,textures,materialSpecs,nodeProperties);
        var parsed=ZoaModParser.parse(prefix,filename);
        if(parsed.getKudizOffset()!=prefix.length)throw new IllegalStateException("written model does not end at its geometry");
        var documents=SourceModelGeometryProjection.inputs(prefix,parsed,rigId,modelId);
        var restWorld=new LinkedHashMap<String,float[]>();for(int i=0;i<nodes.size();i++)restWorld.put(nodes.get(i).id(),world[i]);
        return new Built(prefix,parsed,documents,List.copyOf(nodes),restWorld);
    }

    /** Triangles of one material on one engine node, vertices in the node's local space. */
    private static final class Segment {
        final int slot;final List<float[]> vertices=new ArrayList<>();final List<Integer> indices=new ArrayList<>();final Map<Long,Integer> shared=new HashMap<>();
        Segment(int slot){this.slot=slot;}
        /** Adds one triangle; {@code toLocal} maps converted mesh space into this node's space. Key includes meshOrdinal so multiple meshes on one node+material never collide. */
        void add(int meshOrdinal,List<ModelDocument.Vertex> source,int[] corners,float[] toLocal,float scale){
            for(int corner:corners){
                long key=((long)meshOrdinal<<32)|Integer.toUnsignedLong(corner);Integer at=shared.get(key);
                if(at==null){var v=source.get(corner);float[] p=point(toLocal,mirror(v.position(),scale));float[] n=direction(toLocal,mirror(v.normal(),1));
                    float length=(float)Math.sqrt(n[0]*n[0]+n[1]*n[1]+n[2]*n[2]);if(length>0)for(int i=0;i<3;i++)n[i]/=length;
                    float u=v.uv()==null||v.uv().isEmpty()?0:v.uv().get(0),w=v.uv()==null||v.uv().isEmpty()?0:v.uv().get(1);
                    at=vertices.size();vertices.add(new float[]{p[0],p[1],p[2],n[0],n[1],n[2],u,w});shared.put(key,at);}
                indices.add(at);
            }
            if(vertices.size()>65535)throw new IllegalArgumentException("engine node mesh exceeds 65,535 vertices");
        }
    }
    private static Segment segment(Map<Integer,Map<String,Segment>> segments,int node,String material,int slot){
        return segments.computeIfAbsent(node,n->new LinkedHashMap<>()).computeIfAbsent(material,m->new Segment(slot));
    }

    private static byte[] write(List<ModelDocument.Node> nodes,float[][] local,float[][] world,Map<Integer,Map<String,Segment>> segments,
                                List<String> materials,Map<String,String> textures,Map<String,MaterialSpec> materialSpecs,Map<String,Integer> nodeProperties){
        var out=new LE();int meshes=0;for(int i=0;i<nodes.size();i++)if(segments.containsKey(i))meshes++;
        out.i32(FILE_VERSION);out.i32(MAGIC);out.u8(MINOR);out.i32(materials.size());out.i32(nodes.size());out.i32(0);out.i32(meshes);
        for(var n:nodes)out.cell(n.id(),NAME_CELL);
        for(String m:materials){
            int[] words=MATERIAL.clone();
            var ms=materialSpecs==null?null:materialSpecs.get(m);
            if(ms!=null){
                if(ms.diffuseRgba()!=null&&ms.diffuseRgba().length==4)for(int k=0;k<4;k++)words[k]=Float.floatToRawIntBits(ms.diffuseRgba()[k]);
                if(ms.emissiveRgba()!=null&&ms.emissiveRgba().length==4)for(int k=0;k<4;k++)words[12+k]=Float.floatToRawIntBits(ms.emissiveRgba()[k]);
            }
            for(int w:words)out.i32(w);
            out.cell("Txrs\\"+textures.get(m)+".txr",TEXTURE_CELL);
        }
        for(int i=0;i<nodes.size();i++){
            var mesh=segments.get(i);boolean hasMesh=mesh!=null;
            int props=nodeProperties!=null?nodeProperties.getOrDefault(nodes.get(i).id(),PROPERTIES):PROPERTIES;
            out.u8(hasMesh?MESH_TYPE:HELPER_TYPE);out.u8(hasMesh?FORMAT_UV:HELPER_FORMAT);out.i32(props);out.i32(TEXTURE_FACTOR);
            float[] l=local[i];float[] sqt=decompose(l);
            out.matrix(l);out.f(sqt[0]);out.f(sqt[1]);out.f(sqt[2]);out.f(sqt[3]);out.f(sqt[4]);out.f(sqt[5]);out.f(sqt[6]);out.f(sqt[7]);out.f(sqt[8]);out.f(sqt[9]);
            out.matrix(world[i]);out.matrix(inverse(world[i]));
            var parent=nodes.get(i).parent();out.i32(i);out.i32(parent==null?-1:indexOf(nodes,parent));
            float[] bounds=bounds(mesh);for(float b:bounds)out.f(b);
            if(hasMesh){
                var vertices=new ArrayList<float[]>();var indices=new ArrayList<Integer>();var groups=new ArrayList<int[]>();
                for(var s:mesh.values()){int base=vertices.size(),first=indices.size();vertices.addAll(s.vertices);for(int x:s.indices)indices.add(base+x);groups.add(new int[]{first,s.indices.size()/3,s.slot});}
                if(vertices.size()>65535)throw new IllegalArgumentException("engine node mesh exceeds 65,535 vertices: "+nodes.get(i).id());
                out.i32(vertices.size());out.i32(indices.size()/3);out.i32(groups.size());out.i32(0);
                for(float[] v:vertices)for(float x:v)out.f(x);
                for(int x:indices)out.u16(x);
                for(int[] g:groups){out.i32(g[0]);out.i32(g[1]);out.i32(g[2]);}
            }
        }
        return out.bytes();
    }

    private static int indexOf(List<ModelDocument.Node> nodes,String id){for(int i=0;i<nodes.size();i++)if(nodes.get(i).id().equals(id))return i;throw new IllegalArgumentException("parent absent: "+id);}
    /** Axis-aligned bounds of the node's own vertices (min xyz, max xyz). Helper nodes carry the inverted
     * sentinel the originals store for theirs (all 57 helpers of model 2968). */
    private static float[] bounds(Map<String,Segment> mesh){
        if(mesh==null)return new float[]{1e6f,1e6f,1e6f,-1e6f,-1e6f,-1e6f};float[] b={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
        for(var s:mesh.values())for(float[] v:s.vertices)for(int k=0;k<3;k++){b[k]=Math.min(b[k],v[k]);b[k+3]=Math.max(b[k+3],v[k]);}return b;
    }

    private static final float[] IDENTITY={1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};

    // ---- matrices: column vectors, column-major float[16] (the same array is the engine's row-major row-vector form)
    static float[] floats(List<Float> values){var r=new float[values.size()];for(int i=0;i<r.length;i++)r[i]=values.get(i);return r;}
    /** Mirror X and scale lengths: M' = S M S with S = diag(-1,1,1); translation scaled. */
    static float[] convert(float[] m,float scale){
        var r=new float[16];float[] s={-1,1,1,1};
        for(int col=0;col<4;col++)for(int row=0;row<4;row++)r[col*4+row]=m[col*4+row]*s[row]*s[col];
        for(int row=0;row<3;row++)r[12+row]*=scale;return r;
    }
    /** An inverse bind matrix maps model space to joint space; converting it is the same conjugation. */
    static float[] convertInverse(float[] m,float scale){return convert(m,scale);}
    static float[] mirror(List<Float> v,float scale){return new float[]{-v.get(0)*scale,v.get(1)*scale,v.get(2)*scale};}
    static float[] point(float[] m,float[] p){return new float[]{m[0]*p[0]+m[4]*p[1]+m[8]*p[2]+m[12],m[1]*p[0]+m[5]*p[1]+m[9]*p[2]+m[13],m[2]*p[0]+m[6]*p[1]+m[10]*p[2]+m[14]};}
    static float[] direction(float[] m,float[] d){
        // Normals transform by the inverse transpose; the joint-space maps here are rigid (rotation + translation).
        return new float[]{m[0]*d[0]+m[4]*d[1]+m[8]*d[2],m[1]*d[0]+m[5]*d[1]+m[9]*d[2],m[2]*d[0]+m[6]*d[1]+m[10]*d[2]};
    }
    static float[] mul(float[] a,float[] b){var r=new float[16];for(int col=0;col<4;col++)for(int row=0;row<4;row++){double s=0;for(int k=0;k<4;k++)s+=(double)a[k*4+row]*b[col*4+k];r[col*4+row]=(float)s;}return r;}
    static float[] inverse(float[] m){
        double[] a=new double[16];for(int i=0;i<16;i++)a[i]=m[i];double[] inv=new double[16];
        inv[0]=a[5]*a[10]*a[15]-a[5]*a[11]*a[14]-a[9]*a[6]*a[15]+a[9]*a[7]*a[14]+a[13]*a[6]*a[11]-a[13]*a[7]*a[10];
        inv[4]=-a[4]*a[10]*a[15]+a[4]*a[11]*a[14]+a[8]*a[6]*a[15]-a[8]*a[7]*a[14]-a[12]*a[6]*a[11]+a[12]*a[7]*a[10];
        inv[8]=a[4]*a[9]*a[15]-a[4]*a[11]*a[13]-a[8]*a[5]*a[15]+a[8]*a[7]*a[13]+a[12]*a[5]*a[11]-a[12]*a[7]*a[9];
        inv[12]=-a[4]*a[9]*a[14]+a[4]*a[10]*a[13]+a[8]*a[5]*a[14]-a[8]*a[6]*a[13]-a[12]*a[5]*a[10]+a[12]*a[6]*a[9];
        inv[1]=-a[1]*a[10]*a[15]+a[1]*a[11]*a[14]+a[9]*a[2]*a[15]-a[9]*a[3]*a[14]-a[13]*a[2]*a[11]+a[13]*a[3]*a[10];
        inv[5]=a[0]*a[10]*a[15]-a[0]*a[11]*a[14]-a[8]*a[2]*a[15]+a[8]*a[3]*a[14]+a[12]*a[2]*a[11]-a[12]*a[3]*a[10];
        inv[9]=-a[0]*a[9]*a[15]+a[0]*a[11]*a[13]+a[8]*a[1]*a[15]-a[8]*a[3]*a[13]-a[12]*a[1]*a[11]+a[12]*a[3]*a[9];
        inv[13]=a[0]*a[9]*a[14]-a[0]*a[10]*a[13]-a[8]*a[1]*a[14]+a[8]*a[2]*a[13]+a[12]*a[1]*a[10]-a[12]*a[2]*a[9];
        inv[2]=a[1]*a[6]*a[15]-a[1]*a[7]*a[14]-a[5]*a[2]*a[15]+a[5]*a[3]*a[14]+a[13]*a[2]*a[7]-a[13]*a[3]*a[6];
        inv[6]=-a[0]*a[6]*a[15]+a[0]*a[7]*a[14]+a[4]*a[2]*a[15]-a[4]*a[3]*a[14]-a[12]*a[2]*a[7]+a[12]*a[3]*a[6];
        inv[10]=a[0]*a[5]*a[15]-a[0]*a[7]*a[13]-a[4]*a[1]*a[15]+a[4]*a[3]*a[13]+a[12]*a[1]*a[7]-a[12]*a[3]*a[5];
        inv[14]=-a[0]*a[5]*a[14]+a[0]*a[6]*a[13]+a[4]*a[1]*a[14]-a[4]*a[2]*a[13]-a[12]*a[1]*a[6]+a[12]*a[2]*a[5];
        inv[3]=-a[1]*a[6]*a[11]+a[1]*a[7]*a[10]+a[5]*a[2]*a[11]-a[5]*a[3]*a[10]-a[9]*a[2]*a[7]+a[9]*a[3]*a[6];
        inv[7]=a[0]*a[6]*a[11]-a[0]*a[7]*a[10]-a[4]*a[2]*a[11]+a[4]*a[3]*a[10]+a[8]*a[2]*a[7]-a[8]*a[3]*a[6];
        inv[11]=-a[0]*a[5]*a[11]+a[0]*a[7]*a[9]+a[4]*a[1]*a[11]-a[4]*a[3]*a[9]-a[8]*a[1]*a[7]+a[8]*a[3]*a[5];
        inv[15]=a[0]*a[5]*a[10]-a[0]*a[6]*a[9]-a[4]*a[1]*a[10]+a[4]*a[2]*a[9]+a[8]*a[1]*a[6]-a[8]*a[2]*a[5];
        double det=a[0]*inv[0]+a[1]*inv[4]+a[2]*inv[8]+a[3]*inv[12];if(det==0||!Double.isFinite(det))throw new IllegalArgumentException("singular node matrix");
        var r=new float[16];for(int i=0;i<16;i++)r[i]=(float)(inv[i]/det);return r;
    }
    /** Scale xyz, rotation quaternion xyzw, translation xyz of an affine local matrix (no shear). */
    static float[] decompose(float[] m){
        double sx=Math.sqrt(m[0]*m[0]+m[1]*m[1]+m[2]*m[2]),sy=Math.sqrt(m[4]*m[4]+m[5]*m[5]+m[6]*m[6]),sz=Math.sqrt(m[8]*m[8]+m[9]*m[9]+m[10]*m[10]);
        double r00=m[0]/sx,r10=m[1]/sx,r20=m[2]/sx,r01=m[4]/sy,r11=m[5]/sy,r21=m[6]/sy,r02=m[8]/sz,r12=m[9]/sz,r22=m[10]/sz;
        double trace=r00+r11+r22,x,y,z,w;
        if(trace>0){double s=Math.sqrt(trace+1)*2;w=.25*s;x=(r21-r12)/s;y=(r02-r20)/s;z=(r10-r01)/s;}
        else if(r00>r11&&r00>r22){double s=Math.sqrt(1+r00-r11-r22)*2;w=(r21-r12)/s;x=.25*s;y=(r01+r10)/s;z=(r02+r20)/s;}
        else if(r11>r22){double s=Math.sqrt(1+r11-r00-r22)*2;w=(r02-r20)/s;x=(r01+r10)/s;y=.25*s;z=(r12+r21)/s;}
        else{double s=Math.sqrt(1+r22-r00-r11)*2;w=(r10-r01)/s;x=(r02+r20)/s;y=(r12+r21)/s;z=.25*s;}
        return new float[]{(float)sx,(float)sy,(float)sz,(float)x,(float)y,(float)z,(float)w,m[12],m[13],m[14]};
    }

    private static final class LE {
        private final ByteArrayOutputStream out=new ByteArrayOutputStream();
        void u8(int v){out.write(v);}
        void u16(int v){if(v<0||v>65535)throw new IllegalArgumentException("index exceeds unsigned16");out.write(v);out.write(v>>>8);}
        void i32(int v){out.write(v);out.write(v>>>8);out.write(v>>>16);out.write(v>>>24);}
        void f(float v){i32(Float.floatToRawIntBits(v));}
        void matrix(float[] m){for(float v:m)f(v);}
        void cell(String text,int width){byte[] b=text.getBytes(StandardCharsets.UTF_16LE);if(b.length+2>width)throw new IllegalArgumentException("name too long for its cell: "+text);out.writeBytes(b);out.writeBytes(new byte[width-b.length]);}
        byte[] bytes(){return out.toByteArray();}
    }
}
