package dev.capsulearena.format;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private source-layout proof encoder and fixed name-cell primitive, not an ANI decoder/player. */
public final class SourceAniLayout {
    private SourceAniLayout() { }
    public static String name(byte[] data,int offset) {
        int end=offset,limit=Math.min(offset+256,data.length);
        while(end+1<limit){if(data[end]==0&&data[end+1]==0)break;end+=2;}
        return end<=offset?"":new String(data,offset,end-offset,StandardCharsets.UTF_16LE);
    }
    public static List<String> names(byte[] table,int count){if(count<1||count>4096||table.length!=count*256)throw new IllegalArgumentException("source alias table extent");var result=new ArrayList<String>(count);for(int i=0;i<count;i++)result.add(name(table,i*256));return List.copyOf(result);}
    public static byte[] encode(ZoaAniFile source,byte[] header,byte[] names) {
        if(header.length!=13||header[0]!='Z'||header[1]!='O'||header[2]!='A'||header[3]!=0||header[4]!=3
                ||source.getVersion()!=3||ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(5)!=source.getNumFrames()
                ||ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8)!=names.length)
            throw new IllegalArgumentException("source projection header domain");
        var aliases=names(names,source.getBoneCount());long size=13L+names.length,keys=0;
        for(int i=0;i<source.getBoneCount();i++){var node=source.getBones().get(i);if(node.getIndex()!=i||!node.getName().equals(aliases.get(i)))throw new IllegalArgumentException("source projection alias/order differs");
            keys+=(long)node.getScaleKeys().size()+node.getRotKeys().size()+node.getPosKeys().size();if(keys>100_000)throw new IllegalArgumentException("source projection key budget");
            size+=180L+16L*node.getScaleKeys().size()+20L*node.getRotKeys().size()+16L*node.getPosKeys().size();}
        if(size>32L*1024*1024)throw new IllegalArgumentException("source projection byte budget");
        var out=ByteBuffer.allocate((int)size).order(ByteOrder.LITTLE_ENDIAN);out.put(header).put(names);
        for(var node:source.getBones()){
            floats(out,node.getRestLocalTM(),16);floats(out,node.getRestScale(),3);floats(out,node.getRestQuat(),4);floats(out,node.getRestPos(),3);floats(out,node.getRestWorldTM(),16);
            out.putInt(node.getScaleKeys().size()).putInt(node.getRotKeys().size()).putInt(node.getPosKeys().size());
            keys(out,node.getScaleKeys(),3);keys(out,node.getRotKeys(),4);keys(out,node.getPosKeys(),3);
        }
        if(out.hasRemaining())throw new IllegalStateException("source projection extent");return out.array();
    }
    private static void floats(ByteBuffer out,float[] values,int width){if(values.length!=width)throw new IllegalArgumentException("source projection tuple width");for(float value:values)out.putInt(Float.floatToRawIntBits(value));}
    private static void keys(ByteBuffer out,List<ZoaAniFile.AniKeyframe> keys,int width){if(keys.size()>2000)throw new IllegalArgumentException("source projection channel budget");for(var key:keys){if(key.startFrame()<0||key.endFrame()<key.startFrame()||key.endFrame()>65535)throw new IllegalArgumentException("source projection interval domain");out.putInt(key.startFrame()|(key.endFrame()<<16));floats(out,key.values(),width);}}
}
