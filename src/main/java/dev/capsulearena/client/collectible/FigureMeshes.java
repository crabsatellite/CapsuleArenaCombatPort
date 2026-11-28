package dev.capsulearena.client.collectible;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.content.CollectiblePacks;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Lazy mesh loading avoids materialising the entire collection in client memory. */
public final class FigureMeshes {
    public record Group(String bone,ResourceLocation texture,int color,boolean emissive,float[] positions,float[] normals,float[] uvs,int[] indices,float[] transformed,AABB bounds,RenderType renderType){
        public long bytes(){return 4L*(positions.length+normals.length+uvs.length+indices.length+transformed.length);}
    }
    // Bound both collection count and actual mesh/scratch payload; a current
    // single unusually large model is retained so it can still render intact.
    private static final long MAX_BYTES=64L*1024*1024;
    private static final Map<ResourceLocation,List<Group>> CACHE=new LinkedHashMap<>(128,.75f,true);
    private static long cacheBytes;
    private static final Set<ResourceLocation> IN_FRAME=new HashSet<>();
    public static void clear(){CACHE.clear();cacheBytes=0;IN_FRAME.clear();}
    public static long retainedBytes(){return cacheBytes;}
    public static List<Group> get(CollectiblePacks.Figure figure){
        var resource = figure.mesh();
        IN_FRAME.add(resource);var found=CACHE.get(resource);if(found!=null)return found;
        var loaded=load(resource);CACHE.put(resource,loaded);for(var g:loaded)cacheBytes+=g.bytes();
        return loaded;
    }
    public static void endFrame(){
        var iterator=CACHE.entrySet().iterator();
        while(iterator.hasNext()&&(CACHE.size()>128||cacheBytes>MAX_BYTES)){
            var old=iterator.next();if(IN_FRAME.contains(old.getKey()))continue;
            for(var g:old.getValue())cacheBytes-=g.bytes();iterator.remove();
        }
        IN_FRAME.clear();
    }
    private static List<Group> load(ResourceLocation resource){
        try(var in=Minecraft.getInstance().getResourceManager().open(resource);var gzip=new GZIPInputStream(in);var reader=new InputStreamReader(gzip,StandardCharsets.UTF_8)){
            var root=JsonParser.parseReader(reader).getAsJsonObject();var groups=new ArrayList<Group>();
            for(var element:root.getAsJsonArray("groups")){var g=element.getAsJsonObject();int[] indices=new int[g.getAsJsonArray("indices").size()];for(int i=0;i<indices.length;i++)indices[i]=g.getAsJsonArray("indices").get(i).getAsInt();float[] positions=floats(g,"positions"),normals=floats(g,"normals"),uvs=floats(g,"uvs");var texture=ResourceLocation.fromNamespaceAndPath(resource.getNamespace(),"textures/figures/"+g.get("texture").getAsString()+".png");boolean emissive=g.get("emissive").getAsBoolean();
                double lx=Double.POSITIVE_INFINITY,ly=lx,lz=lx,hx=Double.NEGATIVE_INFINITY,hy=hx,hz=hx;
                for(int v=0;v<positions.length;v+=3){lx=Math.min(lx,positions[v]);ly=Math.min(ly,positions[v+1]);lz=Math.min(lz,positions[v+2]);hx=Math.max(hx,positions[v]);hy=Math.max(hy,positions[v+1]);hz=Math.max(hz,positions[v+2]);}
                groups.add(new Group(g.get("bone").getAsString(),texture,g.get("color").getAsInt(),emissive,positions,normals,uvs,indices,new float[positions.length*2],new AABB(lx,ly,lz,hx,hy,hz).inflate(.0001),emissive?RenderType.entityTranslucentEmissive(texture):RenderType.entityCutoutNoCull(texture)));}
            return List.copyOf(groups);
        }catch(Exception e){throw new IllegalStateException("Could not load frozen figure "+resource,e);}
    }
    private static float[] floats(JsonObject g,String name){var array=g.getAsJsonArray(name);float[] out=new float[array.size()];for(int i=0;i<out.length;i++)out[i]=array.get(i).getAsFloat();return out;}
    private FigureMeshes(){}
}
