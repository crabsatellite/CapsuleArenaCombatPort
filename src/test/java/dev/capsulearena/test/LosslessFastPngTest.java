package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

final class LosslessFastPngTest {
    @Test void exactRgbaIncludingTransparentRgbAndRowBoundaries()throws Exception {
        for(int width:new int[]{1,3,257})for(int height:new int[]{1,7,33}) {
            int[] pixels=new int[width*height];var random=new Random(1234);
            for(int i=0;i<pixels.length;i++)pixels[i]=random.nextInt();
            pixels[0]=0x00345678; // alpha zero must not erase RGB
            byte[] png=LosslessFastPng.encodeRgba(width,height,pixels);
            var image=ImageIO.read(new ByteArrayInputStream(png));assertEquals(width,image.getWidth());assertEquals(height,image.getHeight());
            for(int y=0;y<height;y++)for(int x=0;x<width;x++) {
                int rgba=pixels[y*width+x];int argb=(rgba&0xff00ff00)|((rgba&255)<<16)|((rgba>>>16)&255);
                assertEquals(argb,image.getRGB(x,y),"exact RGBA at "+x+","+y);
            }
            assertArrayEquals(png,LosslessFastPng.encodeRgba(width,height,pixels));
        }
    }
    @Test void incompleteOrOverflowingInputRefused() {
        assertThrows(IllegalArgumentException.class,()->LosslessFastPng.encodeRgba(0,1,new int[0]));
        assertThrows(IllegalArgumentException.class,()->LosslessFastPng.encodeRgba(2,2,new int[3]));
        assertThrows(ArithmeticException.class,()->LosslessFastPng.encodeRgba(Integer.MAX_VALUE,2,new int[0]));
    }
    @Test void actualFramebufferExtentPreservesEveryRgbaWord()throws Exception {
        int width=854,height=480;int[] pixels=new int[width*height];
        for(int y=0;y<height;y++)for(int x=0;x<width;x++)
            pixels[y*width+x]=(x*197+y*65537)^0x80234567;
        byte[] png=LosslessFastPng.encodeRgba(width,height,pixels);
        var image=ImageIO.read(new ByteArrayInputStream(png));
        int[] decoded=image.getRGB(0,0,width,height,null,0,width);
        for(int i=0;i<pixels.length;i++) {
            int rgba=pixels[i];int argb=(rgba&0xff00ff00)|((rgba&255)<<16)|((rgba>>>16)&255);
            assertEquals(argb,decoded[i],"exact full framebuffer word "+i);
        }
    }
    @Test void stageProfilingOnlyReadsClocksAndPreservesEncoderBytes()throws Exception {
        int[] pixels={0x00345678,0xff112233,0x12345678,0xabcdef01};
        var copies=new java.util.concurrent.atomic.AtomicInteger();
        var encoder=LosslessFastPng.<int[]>profiledEncoder(image->2,image->2,
                image->{copies.incrementAndGet();return image;});
        assertArrayEquals(LosslessFastPng.encodeRgba(2,2,pixels),encoder.encode(pixels));
        assertEquals(1,copies.get());var stages=encoder.lastStages();
        assertEquals(java.util.Set.of("copyWallNanos","copyCpuNanos","pngWallNanos","pngCpuNanos"),stages.keySet());
        assertTrue(stages.get("copyWallNanos")>=0);assertTrue(stages.get("pngWallNanos")>=0);
        assertTrue(stages.get("copyCpuNanos")>=-1);assertTrue(stages.get("pngCpuNanos")>=-1);
        assertThrows(UnsupportedOperationException.class,()->stages.put("invented",1L));
    }

    @Test void batchedScanlinesRetainEveryLegacySubByteAcrossPartialBlocks()throws Exception {
        for(int height:new int[]{1,15,16,17,31,32,33}){
            int width=19;int[] pixels=new int[width*height];var random=new Random(9817);
            for(int i=0;i<pixels.length;i++)pixels[i]=random.nextInt();
            var input=new java.io.DataInputStream(new ByteArrayInputStream(LosslessFastPng.encodeRgba(width,height,pixels)));
            input.skipNBytes(8);byte[] compressed=null;
            while(input.available()>0){int length=input.readInt();String kind=new String(input.readNBytes(4),java.nio.charset.StandardCharsets.US_ASCII);
                byte[] bytes=input.readNBytes(length);input.readInt();if(kind.equals("IDAT"))compressed=bytes;}
            assertNotNull(compressed);byte[] raw;
            try(var zlib=new java.util.zip.InflaterInputStream(new ByteArrayInputStream(compressed))){raw=zlib.readAllBytes();}
            assertEquals((width*4+1)*height,raw.length);int at=0;
            for(int y=0;y<height;y++){assertEquals(1,raw[at++]);int previous=0;
                for(int x=0;x<width;x++){int pixel=pixels[y*width+x];
                    for(int channel=0;channel<4;channel++)assertEquals((byte)((pixel>>>(channel*8))-(previous>>>(channel*8))),raw[at++]);
                    previous=pixel;}}
        }
    }
}
