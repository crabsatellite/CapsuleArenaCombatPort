package dev.combatcontent.protocol;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Stored render inputs in the bound model's frame. No normalization, shader policy or pose owner. */
public record MeshDataDocument(ContentId id,List<Surface> surfaces,List<Node> nodes) {
    public static final int MAX_BYTES=64*1024*1024;
    private static final int MAGIC=0x43434d44;
    public enum Layout { POSITION_NORMAL(6),POSITION_NORMAL_UV(8);public final int words;Layout(int n){words=n;} }
    public record Surface(String id,ContentId texture,int[] channels){
        public Surface{ModelDocument.name(id);channels=finite(channels,17);}
        @Override public int[] channels(){return channels.clone();}
    }
    /** Stored ranges may share indices. Surface slot is retained even when an inactive range is unbound. */
    public record Range(int firstIndex,int triangles,int surfaceSlot){
        public Range{if((triangles!=0&&firstIndex<0)||triangles<0||triangles>1_000_000)throw bad("mesh draw range bounds");}
    }
    public record Mesh(Layout layout,int[] vertexWords,int[] indices,List<Range> ranges){
        public Mesh{
            Objects.requireNonNull(layout);vertexWords=vertexWords.clone();indices=indices.clone();ranges=List.copyOf(ranges);
            if(vertexWords.length%layout.words!=0||vertexWords.length/layout.words>1_000_000||indices.length>3_000_000||indices.length%3!=0||ranges.size()>100_000)throw bad("mesh buffer bounds");
            for(int word:vertexWords)if(!Float.isFinite(Float.intBitsToFloat(word)))throw bad("finite mesh attribute required");
            for(int index:indices)if(index<0)throw bad("nonnegative stored index required");
            for(var r:ranges)if(r.triangles()!=0&&(long)r.firstIndex()+3L*r.triangles()>indices.length)throw bad("stored draw range exceeds index bank");
        }
        @Override public int[] vertexWords(){return vertexWords.clone();}
        @Override public int[] indices(){return indices.clone();}
    }
    public record Node(String id,int[] bounds,Mesh mesh){
        public Node{ModelDocument.name(id);bounds=finite(bounds,6);}
        @Override public int[] bounds(){return bounds.clone();}
    }
    public MeshDataDocument{
        Objects.requireNonNull(id);surfaces=List.copyOf(surfaces);nodes=List.copyOf(nodes);if(surfaces.size()>4096||nodes.size()>4096)throw bad("mesh document table budget");
        var names=new HashSet<String>();for(var s:surfaces)if(!names.add(s.id()))throw bad("duplicate surface");names.clear();long vertices=0,indices=0,ranges=0;
        for(var n:nodes){if(!names.add(n.id()))throw bad("duplicate mesh node");if(n.mesh()!=null){var m=n.mesh();vertices+=m.vertexWords.length/m.layout().words;indices+=m.indices.length;ranges+=m.ranges().size();}}
        if(vertices>1_000_000||indices>3_000_000||ranges>100_000)throw bad("aggregate mesh buffer budget");
    }
    private static IllegalArgumentException bad(String why){return new IllegalArgumentException(why);}
    private static int[] finite(int[] words,int width){words=words.clone();if(words.length!=width)throw bad("mesh channel width");for(int w:words)if(!Float.isFinite(Float.intBitsToFloat(w)))throw bad("finite mesh channel required");return words;}
    public static int[] words(float[] values){int[] result=new int[values.length];for(int i=0;i<result.length;i++)result[i]=Float.floatToRawIntBits(values[i]);return result;}
    public static float[] floats(int[] words){float[] result=new float[words.length];for(int i=0;i<result.length;i++)result[i]=Float.intBitsToFloat(words[i]);return result;}
    public void bind(ModelRigDocument rig){if(!id.equals(rig.model())||nodes.size()!=rig.nodes().size())throw bad("mesh/rig identity or node count differs");for(int i=0;i<nodes.size();i++)if(!nodes.get(i).id().equals(rig.nodes().get(i).id()))throw bad("mesh/rig declared order differs");}
    public byte[] encode(){
        try(var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);out.writeInt(1);string(out,id.value());out.writeInt(surfaces.size());
            for(var s:surfaces){string(out,s.id());out.writeBoolean(s.texture()!=null);if(s.texture()!=null)string(out,s.texture().value());ints(out,s.channels);}
            out.writeInt(nodes.size());for(var n:nodes){string(out,n.id());ints(out,n.bounds);out.writeBoolean(n.mesh()!=null);if(n.mesh()==null)continue;var m=n.mesh();out.writeByte(m.layout().ordinal());out.writeInt(m.vertexWords.length/m.layout().words);ints(out,m.vertexWords);out.writeInt(m.indices.length);ints(out,m.indices);out.writeInt(m.ranges().size());for(var r:m.ranges()){out.writeInt(r.firstIndex());out.writeInt(r.triangles());out.writeInt(r.surfaceSlot());}}
            out.flush();if(bytes.size()>MAX_BYTES)throw bad("mesh document byte budget");return bytes.toByteArray();
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    public static MeshDataDocument decode(byte[] bytes){
        if(bytes.length>MAX_BYTES)throw bad("mesh document byte budget");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(in.readInt()!=MAGIC||in.readInt()!=1)throw bad("mesh data format/version");var id=new ContentId(string(in));int count=count(in,4096);var surfaces=new ArrayList<Surface>(count);
            for(int i=0;i<count;i++){String name=string(in);var texture=flag(in)?new ContentId(string(in)):null;surfaces.add(new Surface(name,texture,ints(in,17)));}
            count=count(in,4096);var nodes=new ArrayList<Node>(count);long vertices=0,indices=0,ranges=0;
            for(int i=0;i<count;i++){String name=string(in);int[] bounds=ints(in,6);Mesh mesh=null;if(flag(in)){
                int tag=in.readUnsignedByte();if(tag>=Layout.values().length)throw bad("unknown mesh layout");var layout=Layout.values()[tag];int v=count(in,1_000_000);vertices+=v;if(vertices>1_000_000)throw bad("aggregate mesh vertex budget");int[] values=ints(in,Math.multiplyExact(v,layout.words));int n=count(in,3_000_000);indices+=n;if(indices>3_000_000)throw bad("aggregate mesh index budget");int[] bank=ints(in,n);int r=count(in,100_000);ranges+=r;if(ranges>100_000||(long)r*12>in.available())throw bad("aggregate/truncated mesh range budget");var draws=new ArrayList<Range>(r);for(int k=0;k<r;k++)draws.add(new Range(in.readInt(),in.readInt(),in.readInt()));mesh=new Mesh(layout,values,bank,draws);
            }nodes.add(new Node(name,bounds,mesh));}
            if(in.read()!=-1)throw bad("unparsed mesh data tail");return new MeshDataDocument(id,surfaces,nodes);
        }catch(IOException|ArithmeticException e){throw new IllegalArgumentException("truncated/invalid mesh data",e);}
    }
    private static void ints(DataOutputStream out,int[] values)throws IOException{for(int v:values)out.writeInt(v);}
    private static int[] ints(DataInputStream in,int count)throws IOException{if(count<0||(long)count*4>in.available())throw bad("truncated mesh words");int[] values=new int[count];for(int i=0;i<count;i++)values[i]=in.readInt();return values;}
    private static int count(DataInputStream in,int max)throws IOException{int n=in.readInt();if(n<0||n>max)throw bad("mesh count budget");return n;}
    private static boolean flag(DataInputStream in)throws IOException{int n=in.readUnsignedByte();if(n>1)throw bad("binary mesh flag");return n==1;}
    private static void string(DataOutputStream out,String value)throws IOException{byte[] bytes=value.getBytes(StandardCharsets.UTF_8);if(bytes.length>256)throw bad("mesh string budget");out.writeShort(bytes.length);out.write(bytes);}
    private static String string(DataInputStream in)throws IOException{int n=in.readUnsignedShort();if(n>256||n>in.available())throw bad("mesh string budget/truncation");byte[] bytes=in.readNBytes(n);return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
}
