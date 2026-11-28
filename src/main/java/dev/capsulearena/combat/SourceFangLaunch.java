package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

/** Current69FF90: weapon+7C low byte - consumed ammo low byte -1 is the packet
 * FangID. Every CreateFang call in one message sees the same stored counter.
 * Model names/order do not author this id, and inhibited ammo can yield255. */
public final class SourceFangLaunch {
    private SourceFangLaunch() {}
    public static int packetFangId(int maximum,int current){return ((maximum&255)-(current&255)-1)&255;}
    private static final java.util.Map<Integer,java.util.List<String>> MODELS=load();
    private static final java.util.Map<String,String> DEFAULT_ANIMATIONS=loadDefaults();
    public static String modelDefaultAnimationPath(String modelPath) {
        String path=modelPath.replace('\\','/').toLowerCase(java.util.Locale.ROOT);
        return DEFAULT_ANIMATIONS.getOrDefault(path.substring(path.lastIndexOf('/')+1),"");
    }
    public static String modelPath(int weapon,int id) {
        var paths=MODELS.get(weapon);if(paths==null)throw new IllegalArgumentException("unattributed Fang model bank");
        // Normal source ids address six literal slots. Original exceptional
        // network admission remains open; use an explicit MC-safe first slot,
        // never index beyond the native record or turn id255 into slot3 by %6.
        return id>=0&&id<6&&!paths.get(id).isEmpty()?paths.get(id):paths.getFirst();
    }
    private static java.util.Map<Integer,java.util.List<String>> load() {
        String name=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/fang_launch.json");
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(name)){
            if(input==null)throw new IllegalStateException("missing "+name);
            var root=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new java.util.HashMap<Integer,java.util.List<String>>();
            for(var entry:root.getAsJsonObject("profiles").entrySet()){
                var paths=entry.getValue().getAsJsonObject().getAsJsonArray("modelPaths").asList().stream().map(com.google.gson.JsonElement::getAsString).toList();
                if(paths.size()!=6||paths.getFirst().isEmpty())throw new IllegalStateException("invalid Fang model slots");
                result.put(Integer.parseInt(entry.getKey()),paths);
            }
            return java.util.Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("Fang launch corpus unavailable",e);}
    }
    private static java.util.Map<String,String> loadDefaults() {
        String name=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/fang_launch.json");
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(name)) {
            if(input==null)throw new IllegalStateException("missing "+name);
            var root=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new java.util.HashMap<String,String>();
            for(var entry:root.getAsJsonObject("defaultAnimations").entrySet())result.put(entry.getKey(),entry.getValue().getAsString());
            return java.util.Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("Fang default corpus unavailable",e);}
    }
}
