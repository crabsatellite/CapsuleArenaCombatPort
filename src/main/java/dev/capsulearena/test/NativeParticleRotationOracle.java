package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.vfx.SourceParticleVelocityDirection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Independent complete native births, not an invented interpretation of enum labels. */
public final class NativeParticleRotationOracle {
    private NativeParticleRotationOracle() {}

    public static Map<String,Sample> samples(Path root) throws Exception {
        var meta=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-rotation-oracle.json")))).getAsJsonObject();
        Path path=root.resolve(meta.get("fixturePath").getAsString());
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        if(!hash.equals(meta.get("fixtureSha256").getAsString()))throw new IllegalStateException("rotation fixture hash drift");
        Map<String,Sample> samples=new LinkedHashMap<>();
        try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8))) {
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("rotation,")) {
                String[] raw=line.split(",");
                if(raw.length!=40)throw new IllegalStateException("malformed rotation row");
                int rotation=Integer.parseInt(raw[7]);
                String[] velocity=new String[39];
                System.arraycopy(raw,0,velocity,0,7);
                System.arraycopy(raw,8,velocity,7,32);
                String key=NativeParticleVelocityOracle.key(velocity,Integer.parseInt(velocity[6]))+":"+rotation;
                if(samples.put(key,new Sample(velocity,rotation))!=null)throw new IllegalStateException("duplicate native rotation row");
            }
        }
        if(samples.size()!=3456)throw new IllegalStateException("native rotation grid incomplete");
        return samples;
    }

    public static NativeParticleVelocityOracle.Result verify(Path root) throws Exception {
        float error=0;int count=0;
        for(Sample sample:samples(root).values()) {
            String[] row=sample.velocityRow();
            int mode=Integer.parseInt(row[6]),coordinate=Integer.parseInt(row[2]);
            var local=SourceParticleVelocityDirection.resolveRotationSource(sample.rotationSource(),NativeParticleVelocityOracle.vector(row,10));
            var velocity=SourceParticleVelocityDirection.resolveRotationSource(sample.rotationSource(),NativeParticleVelocityOracle.vector(row,13));
            var position=SourceParticleVelocityDirection.preparePosition(coordinate,local,NativeParticleVelocityOracle.vector(row,7),row[3].equals("2"),NativeParticleVelocityOracle.matrix(row));
            var actual=SourceParticleVelocityDirection.resolve(mode,coordinate,position,NativeParticleVelocityOracle.vector(row,7),velocity,
                    NativeParticleVelocityOracle.f(row[16]),row[3].equals("2"),NativeParticleVelocityOracle.matrix(row));
            error=Math.max(error,Math.max(NativeParticleVelocityOracle.distance(actual,NativeParticleVelocityOracle.vector(row,36)),
                    NativeParticleVelocityOracle.distance(position,NativeParticleVelocityOracle.vector(row,33))));
            if(error>1e-5f)throw new IllegalStateException("native rotation kernel mismatch: "+error);
            count++;
        }
        return new NativeParticleVelocityOracle.Result(count,error);
    }

    /** Uses the existing velocity-schema adapter without dropping the rotation selector. */
    public record Sample(String[] velocityRow,int rotationSource) {}
}
