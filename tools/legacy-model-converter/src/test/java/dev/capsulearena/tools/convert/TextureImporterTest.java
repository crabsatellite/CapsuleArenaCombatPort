package dev.capsulearena.tools.convert;

import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class TextureImporterTest {
    @TempDir Path directory;
    @Test void pngToExchangeRetainsStraightAlphaPixelsAndRefusesOverwrite()throws Exception{
        var image=new BufferedImage(2,1,BufferedImage.TYPE_INT_ARGB);image.setRGB(0,0,0x80fa8010);image.setRGB(1,0,0x000b65d2);
        var source=directory.resolve("authored.png");assertTrue(ImageIO.write(image,"PNG",source.toFile()));byte[] before=Files.readAllBytes(source);
        var output=directory.resolve("paint.ctex");String[] args={source.toString(),output.toString(),"example:paint","linear","repeat","clamp","LicenseRef-Private-Original-Example"};
        assertEquals(0,TextureImporter.run(args,new PrintStream(new ByteArrayOutputStream())));var t=TextureDocument.decode(Files.readAllBytes(output));
        assertEquals(0xfa801080,t.rgba8(0,0));assertEquals(0x0b65d200,t.rgba8(1,0));assertEquals("linear",t.filter());
        assertThrows(FileAlreadyExistsException.class,()->TextureImporter.run(args,System.out));assertArrayEquals(before,Files.readAllBytes(source));
    }
    @Test void hugeOrUnsupportedPngHeaderFailsBeforeDecodeOrOutputCreation()throws Exception{
        var image=new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);var source=directory.resolve("input.png");ImageIO.write(image,"PNG",source.toFile());
        byte[] original=Files.readAllBytes(source);String[] args={source.toString(),directory.resolve("output.ctex").toString(),"example:paint","nearest","clamp","clamp","LicenseRef-Private-Original-Example"};
        for(int width:new int[]{0,-1,4097,Integer.MAX_VALUE}){
            var bytes=original.clone();ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(16,width);Files.write(source,bytes);
            assertThrows(IOException.class,()->TextureImporter.run(args,System.out));assertFalse(Files.exists(Path.of(args[1])));
        }
        var bytes=original.clone();bytes[24]=16;Files.write(source,bytes);assertThrows(IOException.class,()->TextureImporter.run(args,System.out));
        var animation=new byte[original.length+12];System.arraycopy(original,0,animation,0,original.length-12);
        System.arraycopy(new byte[]{0,0,0,0,'a','c','T','L',0,0,0,0},0,animation,original.length-12,12);
        System.arraycopy(original,original.length-12,animation,original.length,12);Files.write(source,animation);
        assertThrows(IOException.class,()->TextureImporter.run(args,System.out));assertFalse(Files.exists(Path.of(args[1])));
    }
}
