package dev.combatcontent.protocol;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded CCTX v1: sRGB RGB/linear A, straight RGBA8 rows, no image-library dependency. */
public final class TextureDocument {
    public static final int MAX_PIXELS=4_194_304,MAX_SIDE=4096,MAX_BYTES=22+256+MAX_PIXELS*4;
    private final ContentId id;
    private final int width,height;
    private final String filter,wrapU,wrapV;
    private final byte[] rgba;
    public TextureDocument(ContentId id,int width,int height,String filter,String wrapU,String wrapV,byte[] rgba){
        this.id=Objects.requireNonNull(id);
        if(width<1||height<1||width>MAX_SIDE||height>MAX_SIDE||(long)width*height>MAX_PIXELS)throw ProtocolJson.bad("texture dimension/pixel budget");
        if(!Set.of("nearest","linear").contains(filter)||!Set.of("clamp","repeat").contains(wrapU)||!Set.of("clamp","repeat").contains(wrapV))throw ProtocolJson.bad("texture sampling mode");
        if(rgba.length!=(long)width*height*4)throw ProtocolJson.bad("exact RGBA8 byte count required");
        this.width=width;this.height=height;this.filter=filter;this.wrapU=wrapU;this.wrapV=wrapV;this.rgba=rgba.clone();
    }
    public ContentId id(){return id;}
    public int width(){return width;}
    public int height(){return height;}
    public String filter(){return filter;}
    public String wrapU(){return wrapU;}
    public String wrapV(){return wrapV;}
    public byte[] rgba(){return rgba.clone();}
    /** Packed RRGGBBAA; row0 is v=0. No hidden vertical flip/premultiplication. */
    public int rgba8(int x,int y){
        if(x<0||y<0||x>=width||y>=height)throw new IndexOutOfBoundsException();
        int at=(y*width+x)*4;return (rgba[at]&255)<<24|(rgba[at+1]&255)<<16|(rgba[at+2]&255)<<8|(rgba[at+3]&255);
    }
    public byte[] encode(){
        byte[] name=id.value().getBytes(StandardCharsets.US_ASCII);
        var b=ByteBuffer.allocate(22+name.length+rgba.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'C','C','T','X'}).putInt(1).putInt(width).putInt(height);
        b.put((byte)(filter.equals("nearest")?0:1)).put((byte)(wrapU.equals("clamp")?0:1)).put((byte)(wrapV.equals("clamp")?0:1)).put((byte)1);
        b.putShort((short)name.length).put(name).put(rgba);return b.array();
    }
    public static TextureDocument decode(byte[] bytes){
        if(bytes.length<22||bytes.length>MAX_BYTES)throw ProtocolJson.bad("texture byte budget/header");
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if(b.get()!='C'||b.get()!='C'||b.get()!='T'||b.get()!='X'||b.getInt()!=1)throw ProtocolJson.bad("unsupported texture magic/version");
        int width=b.getInt(),height=b.getInt(),filter=Byte.toUnsignedInt(b.get()),u=Byte.toUnsignedInt(b.get()),v=Byte.toUnsignedInt(b.get()),space=Byte.toUnsignedInt(b.get());
        int nameLength=Short.toUnsignedInt(b.getShort());
        if(width<1||height<1||width>MAX_SIDE||height>MAX_SIDE||(long)width*height>MAX_PIXELS||filter>1||u>1||v>1||space!=1
                ||nameLength<1||nameLength>256||bytes.length!=22L+nameLength+(long)width*height*4)throw ProtocolJson.bad("invalid texture layout/sampling/length");
        byte[] name=new byte[nameLength];b.get(name);var id=new ContentId(new String(name,StandardCharsets.US_ASCII));
        byte[] pixels=new byte[width*height*4];b.get(pixels);
        return new TextureDocument(id,width,height,filter==0?"nearest":"linear",u==0?"clamp":"repeat",v==0?"clamp":"repeat",pixels);
    }
    @Override public boolean equals(Object other){return other instanceof TextureDocument t&&id.equals(t.id)&&width==t.width&&height==t.height&&filter.equals(t.filter)&&wrapU.equals(t.wrapU)&&wrapV.equals(t.wrapV)&&Arrays.equals(rgba,t.rgba);}
    @Override public int hashCode(){return 31*Objects.hash(id,width,height,filter,wrapU,wrapV)+Arrays.hashCode(rgba);}
}
