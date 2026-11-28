package dev.capsulearena.tools.convert;

import com.google.gson.GsonBuilder;
import dev.combatcontent.protocol.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Explicit offline PNG -> neutral RGBA exchange. Runtime has no ImageIO dependency. */
public final class TextureImporter {
    private static final int MAX_SOURCE_BYTES=32*1024*1024;
    private TextureImporter(){}
    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=7)throw new IllegalArgumentException("--texture-import <source.png> <NEW.ctex> <namespace:id> <nearest|linear> <clamp|repeat-U> <clamp|repeat-V> <license-declaration>");
        Path source=Path.of(args[0]).toRealPath(),output=Path.of(args[1]).toAbsolutePath().normalize(),report=output.resolveSibling(output.getFileName()+".report.json");
        if(Files.exists(output,LinkOption.NOFOLLOW_LINKS)||Files.exists(report,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(output.toString());
        if(!Files.isRegularFile(source)||Files.size(source)>MAX_SOURCE_BYTES)throw new IOException("bounded regular PNG source required");
        byte[] bytes;try(var in=Files.newInputStream(source)){bytes=in.readNBytes(MAX_SOURCE_BYTES+1);}
        if(bytes.length>MAX_SOURCE_BYTES||bytes.length<33)throw new IOException("PNG source byte bounds");
        var header=ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        if(header.getLong()!=0x89504e470d0a1a0aL||header.getInt()!=13||header.getInt()!=0x49484452)throw new IOException("explicit PNG IHDR required");
        int width=header.getInt(),height=header.getInt(),bits=Byte.toUnsignedInt(header.get()),type=Byte.toUnsignedInt(header.get());
        if(width<1||height<1||width>TextureDocument.MAX_SIDE||height>TextureDocument.MAX_SIDE||(long)width*height>TextureDocument.MAX_PIXELS||bits!=8||(type!=2&&type!=6))throw new IOException("only bounded 8-bit RGB/RGBA PNG is supported");
        int cursor=8,chunks=0;boolean end=false;
        while(cursor<bytes.length){
            if(++chunks>100_000||cursor+12L>bytes.length)throw new IOException("PNG chunk bounds");
            long length=Integer.toUnsignedLong(ByteBuffer.wrap(bytes,cursor,4).order(ByteOrder.BIG_ENDIAN).getInt());
            if(cursor+12L+length>bytes.length)throw new IOException("truncated PNG chunk");
            String kind=new String(bytes,cursor+4,4,java.nio.charset.StandardCharsets.US_ASCII);
            if(Set.of("acTL","fcTL","fdAT").contains(kind))throw new IOException("animated PNG requires a separate animation importer");
            if(Set.of("iCCP","gAMA","cHRM").contains(kind))throw new IOException("nontrivial PNG color profile requires explicit external conversion to sRGB");
            cursor+=(int)(12+length);if(kind.equals("IEND")){end=true;break;}
        }
        if(!end||cursor!=bytes.length)throw new IOException("complete PNG without trailing data required");
        ContentId id=new ContentId(args[2]);new TextureDocument(id,1,1,args[3],args[4],args[5],new byte[4]);
        // Declaration validation is metadata hygiene, NOT proof of rights.
        new PackManifest(id,args[6],List.of(new PackManifest.Entry(id,"texture","paint.ctex","0".repeat(64))));
        byte[] rgba=new byte[width*height*4];String decoder;
        try(var in=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))){
            var readers=ImageIO.getImageReadersByFormatName("PNG");if(!readers.hasNext())throw new IOException("PNG decoder unavailable");
            var reader=readers.next();decoder=reader.getClass().getName();
            try{
                reader.setInput(in,true,true);if(reader.getWidth(0)!=width||reader.getHeight(0)!=height)throw new IOException("PNG dimensions differ");
                var image=reader.read(0);if(image.getWidth()!=width||image.getHeight()!=height)throw new IOException("decoded dimensions differ");
                for(int y=0;y<height;y++)for(int x=0;x<width;x++){int p=image.getRGB(x,y),at=(y*width+x)*4;rgba[at]=(byte)(p>>16);rgba[at+1]=(byte)(p>>8);rgba[at+2]=(byte)p;rgba[at+3]=(byte)(p>>>24);}
            }finally{reader.dispose();}
        }
        var texture=new TextureDocument(id,width,height,args[3],args[4],args[5],rgba);byte[] encoded=texture.encode();
        var row=new LinkedHashMap<String,Object>();row.put("sourceName",source.getFileName().toString());row.put("sourceSha256",FolderPack.sha256(bytes));row.put("decoder",decoder);
        row.put("width",width);row.put("height",height);row.put("pixelSha256",FolderPack.sha256(rgba));row.put("outputSha256",FolderPack.sha256(encoded));row.put("licenseDeclaration",args[6]);row.put("rightsVerified",false);
        row.put("colorPolicy","static sRGB/unprofiled RGB8/RGBA8; animated or nontrivial profile chunks rejected");
        Files.write(output,encoded,StandardOpenOption.CREATE_NEW);Files.writeString(report,new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("Imported explicit PNG as "+id+" "+width+"x"+height+" RGBA8; no original material or rights claim");return 0;
    }
}
