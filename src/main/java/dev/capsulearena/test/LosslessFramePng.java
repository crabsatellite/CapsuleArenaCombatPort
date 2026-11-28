package dev.capsulearena.test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** Test-owned PNG encoder for NativeImage's literal RGBA-memory/ABGR int array.
 * PNG filter UP and zlib BEST_SPEED are lossless, including alpha. Unlike STB's
 * process-global compression switch, this changes no shared native settings.
 * Runs on the existing bounded archive worker, never the render/audio thread. */
public final class LosslessFramePng {
    private LosslessFramePng() { }
    public static byte[] encode(int width, int height, int[] abgr) throws IOException {
        Objects.requireNonNull(abgr);
        if (width<=0 || height<=0 || (long)width*height!=abgr.length)
            throw new IllegalArgumentException("exact positive RGBA dimensions required");
        byte[] row=new byte[Math.addExact(1,Math.multiplyExact(width,4))];
        var compressed=new ByteArrayOutputStream();
        var deflater=new Deflater(Deflater.BEST_SPEED);
        try {
            try(var stream=new DeflaterOutputStream(compressed,deflater,32768)) {
                for(int y=0;y<height;y++) {
                    row[0]=2; // lossless UP: decoded byte is this byte + previous row's byte
                    for(int x=0;x<width;x++) {
                        int pixel=abgr[y*width+x],above=y==0?0:abgr[(y-1)*width+x];
                        for(int component=0;component<4;component++)
                            row[1+x*4+component]=(byte)((pixel>>>(component*8))-(above>>>(component*8)));
                    }
                    stream.write(row);
                }
            }
        } finally { deflater.end(); }
        var png=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(png)) {
            out.writeLong(0x89504e470d0a1a0aL);
            var header=new ByteArrayOutputStream();
            try(var h=new DataOutputStream(header)) {
                h.writeInt(width);h.writeInt(height);h.writeByte(8);h.writeByte(6);
                h.writeByte(0);h.writeByte(0);h.writeByte(0);
            }
            chunk(out,0x49484452,header.toByteArray());
            chunk(out,0x49444154,compressed.toByteArray());
            chunk(out,0x49454e44,new byte[0]);
        }
        return png.toByteArray();
    }
    private static void chunk(DataOutputStream out,int type,byte[] data) throws IOException {
        out.writeInt(data.length);out.writeInt(type);out.write(data);
        var crc=new CRC32();
        crc.update(type>>>24);crc.update(type>>>16);crc.update(type>>>8);crc.update(type);
        crc.update(data);out.writeInt((int)crc.getValue());
    }
}
