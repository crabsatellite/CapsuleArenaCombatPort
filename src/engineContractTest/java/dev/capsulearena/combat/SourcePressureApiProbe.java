package dev.capsulearena.combat;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Direct old/new victim-accumulation API characterization, not a game or oracle. */
public final class SourcePressureApiProbe {
    private static void row(DataOutputStream out,int previous,int amount)throws IOException{
        var r=SourceMeleeStunAccumulator.apply(previous,amount);out.writeInt(previous);out.writeInt(amount);out.writeInt(r.previousRaw());out.writeInt(r.appliedRaw());out.writeInt(r.nextRaw());out.writeBoolean(r.knockdown());
    }
    public static void main(String[] args)throws Exception{
        Path folder=Path.of(args[0]).resolve("build/framework-p04l");Files.createDirectories(folder);String phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("explicit phase required");long cases=0;
        try(var out=new DataOutputStream(Files.newOutputStream(folder.resolve(phase+"-pressure-apis.bin"),StandardOpenOption.CREATE_NEW))){
            out.writeUTF("actual-victim-accumulation-v1");
            for(int previous:new int[]{Integer.MIN_VALUE,-1,0,1,998,999,1000,Integer.MAX_VALUE}){
                var digest=MessageDigest.getInstance("SHA-256");var values=new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(),digest));
                for(int amount=0;amount<=65535;amount++){row(values,previous,amount);cases++;}
                for(int amount:new int[]{Integer.MIN_VALUE,-1,65536,Integer.MAX_VALUE}){row(values,previous,amount);cases++;}
                out.writeInt(previous);out.write(digest.digest());
            }
        }
        var output=folder.resolve(phase+"-pressure-apis.bin");String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output)));System.out.println("ACTUAL_PRESSURE_API cases="+cases+" sha256="+hash);
    }
}
