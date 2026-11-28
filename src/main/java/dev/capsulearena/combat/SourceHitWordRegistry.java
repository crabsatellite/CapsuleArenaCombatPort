package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.HashMap;
/** Literal GDR0002 grids. Geometry is full size, not pixel dimensions or half size. */
public final class SourceHitWordRegistry {
    public record Profile(int id,String name,String texture,float widthRaw,float heightRaw,
                          int x,int y,int widthPixels,int heightPixels,int textureWidth,int textureHeight,
                          int drawFlag,int animationType) {}
    private static final Map<Integer,Profile> PROFILES=load();
    private SourceHitWordRegistry(){}
    public static Profile get(int id){return PROFILES.get(id);}
    public static java.util.Collection<Profile> profiles(){return PROFILES.values();}
    private static Map<Integer,Profile> load(){
        try(var in=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/hit_words.json"))){
            if(in==null)throw new IllegalStateException("missing source hit-word grids");
            var root=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,Profile>();var gson=new Gson();
            for(var entry:root.getAsJsonObject("profiles").entrySet()){
                var p=gson.fromJson(entry.getValue(),Profile.class);
                if(p.id()!=Integer.parseInt(entry.getKey())||p.textureWidth()<1||p.textureHeight()<1||p.widthRaw()<=0||p.heightRaw()<=0
                        ||p.x()<0||p.y()<0||p.x()+p.widthPixels()>p.textureWidth()||p.y()+p.heightPixels()>p.textureHeight())
                    throw new IllegalStateException("invalid native word grid");
                result.put(p.id(),p);
            }
            if(root.get("schemaVersion").getAsInt()!=1)throw new IllegalStateException("word corpus changed");
            return Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("cannot load source hit words",e);}
    }
}
