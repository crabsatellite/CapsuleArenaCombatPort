package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.vfx.SourceParticleVelocityDirection;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public final class NativeParticleVelocityOracle {
    private NativeParticleVelocityOracle() {}
    public static Map<String,String[]> rows(Path root) throws Exception {
        var meta=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-velocity-oracle.json")))).getAsJsonObject();
        Path path=root.resolve(meta.get("fixturePath").getAsString());
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        if(!hash.equals(meta.get("fixtureSha256").getAsString()))throw new IllegalStateException("velocity fixture hash drift");
        Map<String,String[]> rows=new LinkedHashMap<>();
        try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8))) {
            for(String line; (line=reader.readLine())!=null;)if(line.startsWith("velocity,")) {
                String[] row=line.split(",");if(rows.put(key(row,Integer.parseInt(row[6])),row)!=null)throw new IllegalStateException("duplicate native velocity row");
            }
        }
        if(rows.size()!=864)throw new IllegalStateException("native velocity grid incomplete");
        return rows;
    }
    public static Result verify(Path root) throws Exception {
        var rows=rows(root);float error=0;int count=0;
        for(String[] row:rows.values()) {
            String[] baseline=rows.get(key(row,0));int mode=Integer.parseInt(row[6]),coordinate=Integer.parseInt(row[2]);
            var actual=SourceParticleVelocityDirection.resolve(mode,coordinate,vector(baseline,33),vector(row,7),
                    vector(baseline,36),f(row[16]),row[3].equals("2"),matrix(row));
            var position=SourceParticleVelocityDirection.preparePosition(coordinate,vector(row,10),vector(row,7),row[3].equals("2"),matrix(row));
            error=Math.max(error,Math.max(distance(actual,vector(row,36)),distance(position,vector(row,33))));
            if(error>1e-5f)throw new IllegalStateException("native velocity mismatch "+key(row,mode)+" error="+error+" actual="+actual);
            count++;
        }
        return new Result(count,error);
    }
    public static String key(String[] row,int mode) {return String.join(":",java.util.Arrays.copyOfRange(row,1,6))+":"+mode;}
    public static float f(String text) {return Float.intBitsToFloat((int)Long.parseLong(text,16));}
    public static Vector vector(String[] row,int start) {return new Vector(f(row[start]),f(row[start+1]),f(row[start+2]));}
    public static float[] matrix(String[] row) {float[] m=new float[16];for(int i=0;i<16;i++)m[i]=f(row[17+i]);return m;}
    public static float distance(Vector a,Vector b) {return Math.max(Math.abs(a.x()-b.x()),Math.max(Math.abs(a.y()-b.y()),Math.abs(a.z()-b.z())));}
    public record Result(int samples,float maximumErrorRaw) {}
}
