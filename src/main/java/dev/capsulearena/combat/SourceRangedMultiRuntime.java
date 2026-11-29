package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Normal A7C9A0 ->6AD680 geometry/list/feedback, never a Missile factory. */
public final class SourceRangedMultiRuntime {
    public record Profile(int weapon,float widthRaw,float heightRaw,int pierce,int pierceRate,
                          float impactScaleRaw,String impactPath) {}
    private static final Map<Integer,Profile> PROFILES=load();
    private SourceRangedMultiRuntime() {}
    public static boolean hasProfile(int weapon) { return PROFILES.containsKey(weapon); }
    public static Profile require(int weapon) {
        var profile=PROFILES.get(weapon);if(profile==null)throw new IllegalArgumentException("unattributed Multi weapon "+weapon);return profile;
    }
    /** Build or reuse a 0x006AD680 volume profile from non-scripted weapon fields. */
    public static Profile fromWeaponFields(int weapon,float widthRaw,float heightRaw,int pierce,int pierceRate,
                                           float impactScaleRaw,String impactPath) {
        var existing=PROFILES.get(weapon);
        if(existing!=null)return existing;
        float safeWidth=Float.isFinite(widthRaw)&&widthRaw>0?widthRaw:0f;
        float safeHeight=Float.isFinite(heightRaw)&&heightRaw>0?heightRaw:0f;
        float safeScale=Float.isFinite(impactScaleRaw)&&impactScaleRaw>=0?impactScaleRaw:1f;
        return new Profile(weapon,safeWidth,safeHeight,pierce,pierceRate,safeScale,impactPath==null?"":impactPath);
    }
    public static Vec3 cameraPoint(Vec3 muzzle,Vec3 selected,Vec3 origin,Vec3 direction,double far) {
        // The native strict100 test is squared-distance/sqrt, not100MC blocks.
        return selected.distanceTo(muzzle)<100.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK
                ?origin.add(direction.scale(far)):selected;
    }
    /** Same literal native BF8E10/BF9640 primitive already used by Map. */
    public static SourceMapWeaponVolume volume(Profile profile,Vec3 start,Vec3 end) {
        return volume(profile,start,end,false);
    }
    /** Scoped beam-energy direct volume calls halve width and height (0x006AD680). */
    public static SourceMapWeaponVolume volume(Profile profile,Vec3 start,Vec3 end,boolean halveScopedBeam) {
        float scale=halveScopedBeam?0.5f:1.0f;
        return SourceMapWeaponVolume.create(start,end,profile.widthRaw()*scale,profile.heightRaw()*scale);
    }
    public record Candidate(int id,double distance) {}
    public static List<Integer> select(List<Candidate> sourceEnumeration,boolean pierce) {
        //12 is the original unit packet/list cap. The MC caller supplies its
        // scene enumeration; equal native float distances retain that order.
        var candidates=new ArrayList<>(sourceEnumeration.subList(0,Math.min(12,sourceEnumeration.size())));
        candidates.sort(Comparator.comparingDouble(c->(float)c.distance()));
        if(!pierce&&candidates.size()>1)candidates.subList(1,candidates.size()).clear();
        return candidates.stream().map(Candidate::id).toList();
    }
    public static boolean finalConfirmationSoundAllowed(){return false;}
    private static Map<Integer,Profile> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/ranged_multi.json");
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(input==null)throw new IllegalStateException("missing "+path);
            var root=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,Profile>();
            for(var entry:root.getAsJsonObject("profiles").entrySet()) {
                var r=entry.getValue().getAsJsonObject();int id=Integer.parseInt(entry.getKey());
                var profile=new Profile(id,r.get("widthRaw").getAsFloat(),r.get("heightRaw").getAsFloat(),r.get("pierce").getAsInt(),
                        r.get("pierceRate").getAsInt(),r.get("impactScaleRaw").getAsFloat(),r.get("impactPath").getAsString());
                if(!Float.isFinite(profile.widthRaw())||!Float.isFinite(profile.heightRaw())||profile.widthRaw()<0||profile.heightRaw()<0
                        ||!Float.isFinite(profile.impactScaleRaw())||profile.impactScaleRaw()<0)throw new IllegalStateException("invalid Multi geometry");
                result.put(id,profile);
            }
            if(result.isEmpty())throw new IllegalStateException("empty Multi source corpus");return Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("Multi source corpus unavailable",e);}
    }
}
