package dev.capsulearena.test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** Test evidence encoder: full 8-bit RGBA, lossless SUB filter, zlib speed 1.
 * Unlike reducing FPS/resolution or quantizing colors this changes compression,
 * never the captured pixels. Input is NativeImage's little-endian packed RGBA. */
public final class LosslessFastPng {
    private LosslessFastPng() {}
    /** The supplier is the real framebuffer image's bulk RGBA copy. Both
     * stages remain on the archive worker; only read-only clocks are added. */
    public static <R> BoundedFrameArchive.Encoder<R> profiledEncoder(
            java.util.function.ToIntFunction<R> width,
            java.util.function.ToIntFunction<R> height,
            java.util.function.Function<R,int[]> pixels) {
        return new BoundedFrameArchive.Encoder<>() {
            private java.util.Map<String,Long> stages=java.util.Map.of();
            @Override public byte[] encode(R image)throws IOException {
                long start=System.nanoTime(),cpuStart=BoundedFrameArchive.currentThreadCpuNanos();
                int[] rgba=pixels.apply(image);
                long copied=System.nanoTime(),cpuCopied=BoundedFrameArchive.currentThreadCpuNanos();
                byte[] png=encodeRgba(width.applyAsInt(image),height.applyAsInt(image),rgba);
                long finished=System.nanoTime(),cpuFinished=BoundedFrameArchive.currentThreadCpuNanos();
                stages=java.util.Map.of("copyWallNanos",copied-start,
                        "copyCpuNanos",BoundedFrameArchive.cpuElapsed(cpuStart,cpuCopied),
                        "pngWallNanos",finished-copied,
                        "pngCpuNanos",BoundedFrameArchive.cpuElapsed(cpuCopied,cpuFinished));
                return png;
            }
            @Override public java.util.Map<String,Long> lastStages(){return stages;}
        };
    }
    public static byte[] encodeRgba(int width,int height,int[] rgba)throws IOException {
        if(width<=0||height<=0||rgba.length!=Math.multiplyExact(width,height))
            throw new IllegalArgumentException("complete positive RGBA image required");
        var compressed=new ByteArrayOutputStream();var deflater=new Deflater(Deflater.BEST_SPEED);
        try {
            try(var output=new DeflaterOutputStream(compressed,deflater,16384)) {
                // Stream a bounded block of scanlines rather than invoking
                // zlib once per row. Pixel order, the SUB filter and zlib
                // level are unchanged; no frame/pixel is omitted.
                int stride=Math.addExact(Math.multiplyExact(width,4),1);
                int rowsPerBlock=Math.min(height,16);
                byte[] block=new byte[Math.multiplyExact(stride,rowsPerBlock)];int usedRows=0;
                for(int y=0;y<height;y++) {
                    int rowOffset=usedRows*stride;block[rowOffset]=1;int previous=0;
                    for(int x=0;x<width;x++) {
                        int pixel=rgba[y*width+x],offset=rowOffset+1+x*4;
                        block[offset]=(byte)(pixel-previous);
                        block[offset+1]=(byte)((pixel>>>8)-(previous>>>8));
                        block[offset+2]=(byte)((pixel>>>16)-(previous>>>16));
                        block[offset+3]=(byte)((pixel>>>24)-(previous>>>24));
                        previous=pixel;
                    }
                    if(++usedRows==rowsPerBlock||y==height-1){
                        output.write(block,0,usedRows*stride);usedRows=0;
                    }
                }
            }
        } finally {deflater.end();}
        var png=new ByteArrayOutputStream();var stream=new DataOutputStream(png);
        stream.write(new byte[]{(byte)137,80,78,71,13,10,26,10});
        var header=new ByteArrayOutputStream();var h=new DataOutputStream(header);
        h.writeInt(width);h.writeInt(height);h.write(new byte[]{8,6,0,0,0});
        chunk(stream,"IHDR",header.toByteArray());chunk(stream,"IDAT",compressed.toByteArray());chunk(stream,"IEND",new byte[0]);
        return png.toByteArray();
    }
    private static void chunk(DataOutputStream output,String type,byte[] bytes)throws IOException {
        byte[] name=type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);var crc=new CRC32();crc.update(name);crc.update(bytes);
        output.writeInt(bytes.length);output.write(name);output.write(bytes);output.writeInt((int)crc.getValue());
    }
}
