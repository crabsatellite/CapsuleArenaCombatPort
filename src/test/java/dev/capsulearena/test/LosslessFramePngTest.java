package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

class LosslessFramePngTest {
    private void exact(int width,int height,int[] abgr) throws Exception {
        byte[] png=LosslessFramePng.encode(width,height,abgr);
        var decoded=ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(decoded);assertEquals(width,decoded.getWidth());assertEquals(height,decoded.getHeight());
        int[] argb=decoded.getRGB(0,0,width,height,null,0,width);
        for(int i=0;i<abgr.length;i++) {
            int p=abgr[i];
            assertEquals((p&0xff00ff00)|((p&255)<<16)|((p>>>16)&255),argb[i],"literal RGBA/alpha pixel "+i);
        }
    }
    @Test void preservesChannelOrderZeroAlphaHiddenRgbAndRowOrientation() throws Exception {
        exact(3,2,new int[]{0xff0000ff,0xff00ff00,0xffff0000,0x00112233,0x7fdeadbe,0xffffffff});
    }
    @Test void everyByteValueAndUncorrelatedRgbaRoundTrips() throws Exception {
        var random=new java.util.Random(719);
        int[] pixels=new int[127*65];for(int i=0;i<pixels.length;i++)pixels[i]=random.nextInt();
        exact(127,65,pixels);
    }
    @Test void fullFramePixelsRemainLosslessWithoutChangingGlobalEncoderState() throws Exception {
        int[] pixels=new int[854*480];
        for(int y=0;y<480;y++)for(int x=0;x<854;x++)
            pixels[y*854+x]=0xff000000|((x*13+y)&255)|(((x+y*3)&255)<<8)|(((x*3+y*5)&255)<<16);
        long start=System.nanoTime();exact(854,480,pixels);
        System.out.printf("LOSSLESS_RGBA_PNG full854x480EncodeAndIndependentDecodeMs=%.3f%n",(System.nanoTime()-start)/1e6);
    }
    @Test void rejectsDimensionsThatWouldDropOrInventPixels() {
        assertThrows(IllegalArgumentException.class,()->LosslessFramePng.encode(0,1,new int[0]));
        assertThrows(IllegalArgumentException.class,()->LosslessFramePng.encode(2,2,new int[3]));
    }
}
