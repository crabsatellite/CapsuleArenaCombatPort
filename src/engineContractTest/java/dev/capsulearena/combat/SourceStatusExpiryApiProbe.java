package dev.capsulearena.combat;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Actual source predicate/record API characterization before sharing expiry. */
public final class SourceStatusExpiryApiProbe {
    public static void main(String[] args)throws Exception{
        Path folder=Path.of(args[0]).resolve("build/framework-p04m");Files.createDirectories(folder);String phase=args[1];if(!Set.of("before","after").contains(phase))throw new IllegalArgumentException("phase required");int calls=0;
        int[] values={Integer.MIN_VALUE,Integer.MIN_VALUE+10,-100,-1,0,1,2,3,4,5,6,9,10,11,100,102,103,105,106,110,111,Integer.MAX_VALUE-10,Integer.MAX_VALUE};
        try(var out=new DataOutputStream(Files.newOutputStream(folder.resolve(phase+"-status-expiry-apis.bin"),StandardOpenOption.CREATE_NEW))){
            out.writeUTF("actual-source-status-expiry-v1");
            for(int state=-5;state<=12;state++)for(int since:values)for(int now:values){
                out.writeInt(state);out.writeInt(since);out.writeInt(now);out.writeBoolean(SourceServerHurtWatchdog.restoresNormal(state,since,now));
                var r=new SourceServerHurtRecord();r.restore(new SourceServerHurtRecord.Snapshot(state,since));out.writeBoolean(r.consumeWatchdog(now));out.writeInt(r.snapshot().stateRaw());out.writeInt(r.snapshot().sinceSeconds());out.writeBoolean(r.consumeWatchdog(now));calls++;
            }
            for(var write:SourceServerHurtRecord.TimestampWrite.values())for(int raw=1;raw<=7;raw++)for(int value:values){var r=new SourceServerHurtRecord();r.restore(new SourceServerHurtRecord.Snapshot(2,100));r.writeState(raw,write,value);out.writeInt(r.snapshot().stateRaw());out.writeInt(r.snapshot().sinceSeconds());r.clientNormalRequest();out.writeInt(r.snapshot().stateRaw());out.writeInt(r.snapshot().sinceSeconds());calls++;}
        }
        var output=folder.resolve(phase+"-status-expiry-apis.bin");System.out.println("ACTUAL_STATUS_EXPIRY calls="+calls+" sha256="+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
    }
}
