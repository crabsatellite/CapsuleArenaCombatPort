package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.HashMap;

/** 64FF20 model+15C/scale+198, not trace/impact scale+118. */
public record SourceMissileModelProfile(int weaponId,String modelPath,float scaleRaw,String sourceBranch,float impactScaleRaw,float event3ScaleRaw) {
    private static final String CONTENT_PATH=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/content_missile_models.json");
    private static final Map<Integer,SourceMissileModelProfile> PROFILES=load();
    private static final Map<Integer,SourceMissileModelProfile> ITEM_PROFILES=loadTable("itemProfiles");
    /** Content packs' weapons: rows a pack supplies for its own weapon ids, beside the literal-count original grid. */
    private static final Map<Integer,SourceMissileModelProfile> CONTENT_PROFILES=loadContent();
    public static SourceMissileModelProfile forWeapon(int id){var p=PROFILES.get(id);return p!=null?p:CONTENT_PROFILES.get(id);}
    public static SourceMissileModelProfile forCombatItemWeapon(int id){return ITEM_PROFILES.get(id);}
    public static int size(){return PROFILES.size();}
    public static int contentSize(){return CONTENT_PROFILES.size();}
    /** 64FF20 allocates this extra controller only for the empty-model, non-1/2 branch. */
    public String fallbackEffectPath(){return fallbackEffectPath(dev.capsulearena.content.SourceEngineResources.get());}
    /** Engine resource effect {@code missileFallback} for the fallback branch, otherwise none. */
    public String fallbackEffectPath(dev.capsulearena.content.SourceEngineResources.Table resources){
        return sourceBranch.equals("standard-fallback-fixed10")?resources.effect("missileFallback"):"";
    }
    public String fallbackEffectNode(){return sourceBranch.equals("standard-fallback-fixed10")?"tale_01":"";}
    private static Map<Integer,SourceMissileModelProfile> load(){return loadTable("profiles");}
    private static Map<Integer,SourceMissileModelProfile> loadTable(String table){
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/missile_models.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)){
            if(stream==null)throw new IllegalStateException("missing "+path);
            var root=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,SourceMissileModelProfile>();
            for(var element:root.getAsJsonArray(table)){
                var p=row(element.getAsJsonObject());
                if(result.putIfAbsent(p.weaponId,p)!=null)throw new IllegalStateException("invalid missile model profile");
            }
            return Map.copyOf(result);
        }catch(Exception error){throw new IllegalStateException("missile model profile unavailable",error);}
    }
    private static SourceMissileModelProfile row(JsonObject row){
        var p=new SourceMissileModelProfile(row.get("weaponId").getAsInt(),
                row.get("modelPath").getAsString(),row.get("scaleRaw").getAsFloat(),row.get("sourceBranch").getAsString(),row.get("impactScaleRaw").getAsFloat(),row.get("event3ScaleRaw").getAsFloat());
        if(!Float.isFinite(p.scaleRaw)||!Float.isFinite(p.impactScaleRaw)||!Float.isFinite(p.event3ScaleRaw)||p.modelPath.isBlank())
            throw new IllegalStateException("invalid missile model profile");
        if(!java.util.Set.of("explicit-model","split-homing-fallback","standard-fallback-fixed10").contains(p.sourceBranch))
            throw new IllegalStateException("unknown ordinary model constructor branch");
        return p;
    }
    /** The 64FF20 branch a row's literal inputs take (generate_arena_missile_model_profiles.py): a literal model keeps
     * its literal scale; an empty one becomes the split-homing fallback model (engine resource model
     * {@code splitHomingFallbackMissile}, literal scale) or the standard one ({@code standardFallbackMissile}) at the
     * fixed scale 10. */
    static boolean followsConstructor(SourceMissileModelProfile p,dev.capsulearena.content.SourceEngineResources.Table resources){
        return switch(p.sourceBranch){
            case "explicit-model"->p.scaleRaw==p.event3ScaleRaw;
            case "split-homing-fallback"->p.modelPath.equals(resources.model("splitHomingFallbackMissile"))&&p.scaleRaw==p.event3ScaleRaw;
            default->p.modelPath.equals(resources.model("standardFallbackMissile"))&&p.scaleRaw==10f;
        };
    }
    private static Map<Integer,SourceMissileModelProfile> loadContent(){
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(CONTENT_PATH)){
            if(stream==null)return Map.of();
            return contentTable(JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject(),PROFILES,
                    dev.capsulearena.content.SourceEngineResources.get());
        }catch(Exception error){throw new IllegalStateException("content missile model profile unavailable",error);}
    }
    /** A content table's rows pass the original row checks and the constructor branch rule, and never take an
     * original weapon id. */
    static Map<Integer,SourceMissileModelProfile> contentTable(JsonObject root,Map<Integer,SourceMissileModelProfile> original,
                                                         dev.capsulearena.content.SourceEngineResources.Table resources){
        var rows=root.getAsJsonArray("profiles");
        if(root.get("schemaVersion").getAsInt()!=1||root.get("profileCount").getAsInt()!=rows.size())
            throw new IllegalStateException("content missile model table drift");
        var result=new HashMap<Integer,SourceMissileModelProfile>();
        for(var element:rows){
            var p=row(element.getAsJsonObject());
            if(!followsConstructor(p,resources))throw new IllegalStateException("content missile model off its constructor branch: "+p.weaponId);
            if(original.containsKey(p.weaponId)||result.putIfAbsent(p.weaponId,p)!=null)
                throw new IllegalStateException("content missile model weapon collision: "+p.weaponId);
        }
        return Map.copyOf(result);
    }
    static Map<Integer,SourceMissileModelProfile> originalProfiles(){return PROFILES;}
    static Map<Integer,SourceMissileModelProfile> originalItemProfiles(){return ITEM_PROFILES;}
}
