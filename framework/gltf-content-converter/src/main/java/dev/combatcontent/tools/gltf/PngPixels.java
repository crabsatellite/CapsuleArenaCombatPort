package dev.combatcontent.tools.gltf;

import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.zip.CRC32;
import dev.combatcontent.protocol.TextureDocument;
import static dev.combatcontent.tools.gltf.Json.*;

/** Raw PNG8 samples. getRGB's grayscale/ICC colour conversion must not redefine sRGB texture bytes. */
final class PngPixels {
    record Image(int width,int height,byte[] rgba){}
    static Image decode(byte[] bytes)throws IOException{
        byte[] signature={(byte)137,80,78,71,13,10,26,10};if(bytes.length<33||!Arrays.equals(signature,Arrays.copyOf(bytes,8)))throw bad("PNG8 image required");var header=ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);int width=header.getInt(16),height=header.getInt(20),depth=bytes[24]&255;
        if(header.getInt(8)!=13||header.getInt(12)!=0x49484452||depth!=8||width<1||height<1||width>TextureDocument.MAX_SIDE||height>TextureDocument.MAX_SIDE||(long)width*height>TextureDocument.MAX_PIXELS)throw bad("PNG header/dimension/depth budget");
        int at=8;boolean end=false;while(at<bytes.length){if(bytes.length-at<12)throw bad("truncated PNG chunk");int count=header.getInt(at);if(count<0||(long)at+count+12>bytes.length)throw bad("PNG chunk extent");var crc=new CRC32();crc.update(bytes,at+4,count+4);if(crc.getValue()!=Integer.toUnsignedLong(header.getInt(at+8+count)))throw bad("PNG chunk CRC");int type=header.getInt(at+4);at+=count+12;if(type==0x49454e44){if(count!=0||at!=bytes.length)throw bad("PNG IEND/trailing bytes");end=true;}}if(!end)throw bad("PNG IEND absent");
        try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))){var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw bad("PNG reader unavailable");var reader=readers.next();try{reader.setInput(input,true,true);if(reader.getWidth(0)!=width||reader.getHeight(0)!=height)throw bad("decoded PNG dimensions differ");var image=reader.read(0);var raster=image.getRaster();var color=image.getColorModel();boolean indexed=color instanceof IndexColorModel;int components=color.getNumColorComponents();if(!indexed&&components!=1&&components!=3||color.isAlphaPremultiplied())throw bad("unsupported PNG component profile");byte[] rgba=new byte[width*height*4];for(int y=0;y<height;y++)for(int x=0;x<width;x++){int base=(y*width+x)*4,r,g,b,a;if(indexed){var palette=(IndexColorModel)color;int index=raster.getSample(x,y,0);r=palette.getRed(index);g=palette.getGreen(index);b=palette.getBlue(index);a=palette.getAlpha(index);}else{r=raster.getSample(x,y,0);g=components==1?r:raster.getSample(x,y,1);b=components==1?r:raster.getSample(x,y,2);a=color.hasAlpha()?raster.getSample(x,y,components):255;}rgba[base]=(byte)r;rgba[base+1]=(byte)g;rgba[base+2]=(byte)b;rgba[base+3]=(byte)a;}image.flush();return new Image(width,height,rgba);}finally{reader.dispose();}}
    }
}
