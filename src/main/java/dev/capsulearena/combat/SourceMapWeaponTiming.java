package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Literal non-scripted map prepare/combo message clocks, shared by all source forms. */
public final class SourceMapWeaponTiming {
    public record Profile(String introAnimation,String comboAnimation,int introFrameCount,int comboFrameCount,
                          List<Integer> attackPointFrames,List<Integer> stopFrames) {
        public Profile {
            attackPointFrames=List.copyOf(attackPointFrames);stopFrames=List.copyOf(stopFrames);
            if(introAnimation==null||introAnimation.isBlank()||comboAnimation==null||comboAnimation.isBlank()
                    ||introFrameCount<2||comboFrameCount<2||attackPointFrames.isEmpty()||stopFrames.isEmpty()
                    ||attackPointFrames.stream().anyMatch(f->f<0||f>=comboFrameCount)
                    ||stopFrames.stream().anyMatch(f->f<0||f>=comboFrameCount))
                throw new IllegalArgumentException("invalid literal map-weapon carrier/messages");
        }
        public void validateCarrier(Map<String,String> animations,Map<String,Integer> frames,Map<String,Float> rates) {
            if(!introAnimation.equals(animations.get("sp_map"))||!comboAnimation.equals(animations.get("sp_map_combo"))
                    ||frames.getOrDefault("sp_map",0)!=introFrameCount||frames.getOrDefault("sp_map_combo",0)!=comboFrameCount
                    ||rates.getOrDefault("sp_map",0f)!=1f||rates.getOrDefault("sp_map_combo",0f)!=1f)
                throw new IllegalStateException("map-weapon timing does not match current unit animation carrier");
        }
        public int firstAttackTick() {return attackPointFrames.isEmpty()?-1:ticks(attackPointFrames.getFirst());}
        public int comboDurationTicks() {return ticks(comboFrameCount-1);}
        public int pulsesAtTick(int tick) {return (int)attackPointFrames.stream().filter(f->ticks(f)==tick).count();}
        public boolean stopsAtTick(int tick) {return stopFrames.stream().anyMatch(f->ticks(f)==tick);}
        private static int ticks(int frame) {return Math.max(0,(frame*2+2)/3);}
    }
    private record Corpus(Map<String,Profile> profiles,Set<String> deferred) {}
    private static final Corpus CORPUS=load();
    private SourceMapWeaponTiming() {}
    public static Profile find(String unitId,int weaponId) {return CORPUS.profiles().get(unitId+":"+weaponId);}
    public static Profile find(String unitId,WeaponSlot weapon) {
        var profile=find(unitId,weapon.getSourceWeaponId());
        if(profile!=null)profile.validateCarrier(weapon.getAnimations(),weapon.getSourceAnimationFrames(),
                weapon.getSourceAnimationPlaybackRates());
        return profile;
    }
    public static int size() {return CORPUS.profiles().size();}
    public static Map<String,Profile> profiles() {return CORPUS.profiles();}
    public static boolean isDeferred(String unitId,int weaponId) {return CORPUS.deferred().contains(unitId+":"+weaponId);}
    private static Corpus load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/map_weapon_timing.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(stream==null)throw new IllegalStateException("missing "+path);
            var json=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            if(json.get("schemaVersion").getAsInt()!=2)
                throw new IllegalStateException("unversioned/incomplete map-weapon timing corpus");
            Map<String,Profile> result=new HashMap<>();
            for(var entry:json.getAsJsonObject("profiles").entrySet()) {
                var p=entry.getValue().getAsJsonObject();List<Integer> points=new ArrayList<>(),stops=new ArrayList<>();
                p.getAsJsonArray("attackPointFrames").forEach(v->points.add(v.getAsInt()));
                p.getAsJsonArray("stopFrames").forEach(v->stops.add(v.getAsInt()));
                String identity=p.get("unitId").getAsString()+":"+p.get("weaponId").getAsInt();
                if(!entry.getKey().equals(identity))
                    throw new IllegalStateException("map-weapon profile identity mismatch");
                result.put(identity,new Profile(p.get("introAnimation").getAsString(),p.get("comboAnimation").getAsString(),
                        p.get("introFrameCount").getAsInt(),p.get("comboFrameCount").getAsInt(),points,stops));
            }
            Set<String> deferred=new HashSet<>();
            for(var value:json.getAsJsonArray("deferred")) {
                var p=value.getAsJsonObject();
                String key=p.get("unitId").getAsString()+":"+p.get("weaponId").getAsInt();
                if(result.containsKey(key)||!deferred.add(key))
                    throw new IllegalStateException("duplicate map-weapon disposition");
            }
            if(result.size()!=json.get("profileCount").getAsInt()
                    ||deferred.size()!=json.get("deferredCount").getAsInt()
                    ||result.size()+deferred.size()!=json.get("sourceBindingCount").getAsInt())
                throw new IllegalStateException("unclassified map-weapon corpus");
            return new Corpus(Map.copyOf(result),Set.copyOf(deferred));
        }catch(Exception e){throw new IllegalStateException("source map timing unavailable",e);}
    }
}
