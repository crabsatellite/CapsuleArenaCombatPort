package dev.capsulearena.tools.convert;

import com.google.gson.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Writes a ZFX effect (version 5) in the layout {@code ZfxParser} reads: header, CEffectCommon fields, emitters
 * (550-byte fixed block, colour/size/subdivision keys, version-5 extras), trailer.
 * <p>An emitter is a JSON object; every field it omits takes the value most original sprite emitters use
 * (mode over the 4,290 sprite emitters of the 2,439 original effects): additive draw style, independent
 * coordinates, box start shape, fade-out on, alpha and depth test on, no depth write, auto-destroy on, spin
 * sign probabilities 0.5, direction vector (0,1,0), opacity 1, colour multipliers 1, white birth/death
 * colours, start size 100. Effect header fields are the corpus modes as well (all zero; trailer 0/0).
 * <p>Emitter fields: {@code texture} (texture file name, e.g. {@code 90101.txr}), {@code maxParticles},
 * {@code initialParticlesPerSecond}, {@code particlesPerSecond}, {@code lifetime} [min,max] s,
 * {@code startSize} [xmin,xmax,ymin,ymax,zmin,zmax], {@code startVelocity} [6], {@code acceleration} [3],
 * {@code startLocationOffset} [3], {@code startLocationRange} [6], {@code startLocationShape} (0 box, 1 sphere),
 * {@code velocityDirection} (0 none, 3 add radial), {@code facing}, {@code colorMultiplier} [rmin,rmax,gmin,
 * gmax,bmin,bmax], {@code fadeIn}/{@code fadeInEnd}, {@code fadeOut}/{@code fadeOutStart}, {@code sizeKeys}
 * [[relativeTime, relativeSize], ...] (sets the size-scale flag), {@code spin} with {@code startSpin} [6] and
 * {@code spinsPerSecond} [6], {@code drawStyle}, {@code autoDestroy}, {@code respawnDeadParticles},
 * {@code automaticInitialSpawning}, {@code uniformSize}. */
final class ZfxWriter {
    private ZfxWriter(){}
    static final int EMITTER_FIXED_BYTES=550;

    static byte[] write(List<JsonObject> emitters){
        var out=new ByteArrayOutputStream();
        var head=buffer(10+2+52+41+4+4);
        head.put("ZOAEFFECT\0".getBytes(StandardCharsets.US_ASCII)).put((byte)0).put((byte)5);
        for(int i=0;i<13;i++)head.putFloat(0f);              // position, unknown, owner seed, owner motion, bounding box
        head.put(new byte[5]);                                 // CEffectCommon flags 0x0C..0x10
        for(int i=0;i<8;i++)head.putFloat(0f);                 // common+0x18 (6), common+0x30 (2)
        head.putInt(0);                                        // common+0x14
        head.putInt(0);                                        // effect size keys
        head.putInt(emitters.size());
        out.writeBytes(head.array());
        for(var e:emitters)out.writeBytes(emitter(e));
        out.write(0);                                          // trailer CEffectCommon+0x38 (version 2+)
        out.write(0);                                          // trailer CEffectCommon+0x39 (version 4+); no mesh emitters
        return out.toByteArray();
    }

    private static byte[] emitter(JsonObject e){
        var keys=keys(e,"sizeKeys");
        var b=buffer(EMITTER_FIXED_BYTES);
        b.putInt(1);                                           // sprite emitter
        byte[] name=new byte[32];byte[] texture=e.has("texture")?e.get("texture").getAsString().getBytes(StandardCharsets.US_ASCII):new byte[0];
        if(texture.length>31)throw new IllegalArgumentException("texture name too long: "+e.get("texture"));
        System.arraycopy(texture,0,name,0,texture.length);b.put(name);
        byte[] flags={0,flag(e,"fadeIn",false),flag(e,"fadeOut",true),0,0,flag(e,"autoDestroy",true),0,0,flag(e,"respawnDeadParticles",false),0,
                1,1,0,0,flag(e,"spin",false),flag(e,"uniformSize",false),0,(byte)(keys.isEmpty()?0:1),flag(e,"automaticInitialSpawning",false),0,0,0,0,
                (byte)integer(e,"drawStyle",3),0,0,(byte)integer(e,"startLocationShape",0),0,(byte)integer(e,"velocityDirection",0),(byte)integer(e,"facing",0)};
        b.put(flags);
        b.putInt(integer(e,"maxParticles",1)).putInt(0).putInt(0).putInt(0).putInt(0).putInt(0);
        b.putFloat(0f).putFloat(number(e,"fadeInEnd",0f)).putFloat(number(e,"fadeOutStart",0f)).putFloat(0f)
                .putFloat(number(e,"initialParticlesPerSecond",0f)).putFloat(number(e,"particlesPerSecond",0f)).putFloat(0f).putFloat(0f).putFloat(0f).putFloat(0f);
        vector(b,new float[3]);vector(b,floats(e,"acceleration",3,0f));vector(b,floats(e,"startLocationOffset",3,0f));vector(b,new float[3]);
        vector(b,new float[]{.5f,.5f,.5f});vector(b,new float[3]);vector(b,new float[]{0f,1f,0f});
        float[] lifetime=floats(e,"lifetime",2,0f);
        for(float v:new float[]{0,0,0,0,lifetime[0],lifetime[1],0,0,0,0,0,0,0,0,1,1})b.putFloat(v); // delay, time, lifetime, 228, 240, auto reset, fade-out factor, opacity
        vector(b,floats(e,"colorMultiplier",6,1f));vector(b,new float[6]);vector(b,floats(e,"startLocationRange",6,0f));
        vector(b,floats(e,"spinsPerSecond",6,0f));vector(b,floats(e,"startSpin",6,0f));vector(b,new float[6]);
        vector(b,floats(e,"startSize",6,100f));vector(b,new float[]{1,1,1,1,1,1});vector(b,floats(e,"startVelocity",6,0f));vector(b,new float[6]);
        for(int i=0;i<8;i++)b.putFloat(1f);                    // birth and death colours
        if(b.position()!=EMITTER_FIXED_BYTES)throw new IllegalStateException("emitter block "+b.position());
        var tail=buffer(4+4+4+8*keys.size()+4+1+4);
        tail.putInt(0).putInt(0);                              // colour scale times and vectors
        tail.putInt(keys.size());for(float[] k:keys)tail.putFloat(k[1]).putFloat(k[0]);   // {relativeSize, relativeTime}
        tail.putInt(0);                                        // subdivision scale keys
        tail.put((byte)0).putInt(0);                           // version 5: global scale, extra keys
        var out=new ByteArrayOutputStream();out.writeBytes(b.array());out.writeBytes(tail.array());return out.toByteArray();
    }

    private static ByteBuffer buffer(int size){return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);}
    private static void vector(ByteBuffer b,float[] v){for(float f:v)b.putFloat(f);}
    private static byte flag(JsonObject e,String key,boolean otherwise){return (byte)((e.has(key)?e.get(key).getAsBoolean():otherwise)?1:0);}
    private static int integer(JsonObject e,String key,int otherwise){return e.has(key)?e.get(key).getAsInt():otherwise;}
    private static float number(JsonObject e,String key,float otherwise){return e.has(key)?e.get(key).getAsFloat():otherwise;}
    private static float[] floats(JsonObject e,String key,int size,float otherwise){
        float[] v=new float[size];Arrays.fill(v,otherwise);if(!e.has(key))return v;var a=e.getAsJsonArray(key);
        if(a.size()!=size)throw new IllegalArgumentException(key+" needs "+size+" numbers");for(int i=0;i<size;i++)v[i]=a.get(i).getAsFloat();return v;
    }
    private static List<float[]> keys(JsonObject e,String key){
        var out=new ArrayList<float[]>();if(!e.has(key))return out;
        for(var k:e.getAsJsonArray(key)){var a=k.getAsJsonArray();out.add(new float[]{a.get(0).getAsFloat(),a.get(1).getAsFloat()});}
        return out;
    }
}
