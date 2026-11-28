package dev.capsulearena.client.audio;

import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/** Actual owning APIs before/after shared extraction; no expected arithmetic copy. */
public final class SourceAudioApiProbe {
    private static final class Voice implements SourceSoundHostVoice {
        final List<String> rejected=new ArrayList<>();
        public void onHostPlaybackRejected(String reason){rejected.add(reason);}
    }
    public static void main(String[] args)throws Exception{
        var folder=Path.of(args[0]).resolve("build/framework-p05b");var phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("phase");Files.createDirectories(folder);var path=folder.resolve(phase+"-audio-apis.bin");int gains=0,contexts=0;
        try(var out=new DataOutputStream(Files.newOutputStream(path,StandardOpenOption.CREATE_NEW))){
            out.writeUTF("actual-audio-apis-v1");
            for(float near:new float[]{0,1,25})for(float far:new float[]{2,32,75})if(far>near)for(float first:new float[]{-0f,.2f,1,2})for(float source:new float[]{-0f,.2f,1,2})for(double distance:new double[]{-.001,0,near,Math.nextDown((double)near),Math.nextUp((double)near),(near+far)/2d,far,Math.nextUp((double)far),1e6,Double.NaN,Double.POSITIVE_INFINITY}){out.writeInt(Float.floatToRawIntBits(SourceObsSoundInstance.resolvedGain(distance,near,far,first,source)));gains++;}
            for(int bits=0;bits<256;bits++){
                final int flags=bits;var a=new Voice();var b=new Voice();var f=new CompletableFuture<String>();var original=f;
                try{SourceSoundAdmissionContext.play(a,()->{
                    if(SourceSoundAdmissionContext.current()!=a)throw new AssertionError("outer owner");
                    if(SourceSoundAdmissionContext.observeBuffer(f)!=original)throw new AssertionError("future identity");
                    try{SourceSoundAdmissionContext.play((flags&1)==0?b:null,()->{if((flags&2)!=0)throw new IllegalStateException("fixture");SourceSoundAdmissionContext.observeBuffer(f);},()->(flags&4)!=0);}catch(IllegalStateException expected){}
                    if((flags&8)!=0)f.completeExceptionally(new IOException("fixture"));else if((flags&16)!=0)f.complete("literal");
                    if((flags&32)!=0)throw new IllegalArgumentException("fixture");
                },()->(flags&64)!=0);}catch(IllegalArgumentException expected){}
                if(!f.isDone()){if((bits&128)!=0)f.completeExceptionally(new IOException("late"));else f.complete("late");}
                out.writeUTF(a.rejected.toString());out.writeUTF(b.rejected.toString());out.writeBoolean(SourceSoundAdmissionContext.current()==null);contexts++;
            }
        }
        System.out.println("ACTUAL_AUDIO_APIS gains="+gains+" contexts="+contexts+" sha256="+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
    }
}
