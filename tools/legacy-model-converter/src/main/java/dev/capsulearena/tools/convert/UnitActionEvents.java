package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.capsulearena.animation.obs.AnimEventDef;
import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsResourceTable;
import java.util.*;

/** A new unit's action events in the original OBS layout, and the tables derived from them.
 * <p>Spec {@code actionEvents}: action name (or a {@code prefix*} pattern over the spec's actions) to events
 * {@code {"frame":n,"delay":v}} (DELAY message v), {@code {"frame":n,"sound":"<id>"}} (sound
 * {@code sdrs\<id>.zsd}), {@code {"frame":n,"effect":"<id>","node":"<node>","scale":s}} (effect
 * {@code Fxrs\<id>.zfx} attached at a model node, scaled by s). Each action lists its resources and declares
 * each one at frame -1 (event 14, resource slot, file name), then its events in frame order; SOUND (11), DELAY
 * (12) and ATTACH_EFFECT_FORCED (6) target the unit itself (-1) with the resource slot or message in the first
 * parameter, an effect's SCALE (10) its resource slot, as in the original models.
 * <p>Derived as the original generators derive them: the action control rows (DELAY and the other self
 * controls, by frame and event ordinal), presentation release frames (SOUND, and attachments off
 * booster nodes), and each weapon token's timing (inclusive 30 fps frame domain, 20 Hz ticks at the
 * token's playback rate, release at the first release frame). */
final class UnitActionEvents {
    private UnitActionEvents(){}
    static final int DECLARE=14,SOUND=11,DELAY=12,ATTACH=6,SCALE=10;

    record Event(int frame,int type,int slot,float value,String node){}
    record Action(String name,String clip,List<String> paths,List<Integer> types,List<Event> events){
        /** Events in the original file order: the declarations, then frame groups ascending. */
        TreeMap<Integer,List<AnimEventDef>> groups(){
            var groups=new TreeMap<Integer,List<AnimEventDef>>();
            for(int k=0;k<paths.size();k++){String path=paths.get(k);groups.computeIfAbsent(-1,f->new ArrayList<>()).add(AnimEventDef.fromInputs(k,DECLARE,new float[8],0,path.substring(path.lastIndexOf('\\')+1)));}
            for(var e:events){
                var group=groups.computeIfAbsent(e.frame,f->new ArrayList<>());
                if(e.type==ATTACH){float[] s=new float[8];s[0]=s[1]=s[2]=e.value;group.add(AnimEventDef.fromInputs(e.slot,SCALE,s,0,""));}
                float[] p=new float[8];p[0]=e.type==SOUND||e.type==ATTACH?e.slot:e.value;group.add(AnimEventDef.fromInputs(-1,e.type,p,0,e.node));
            }
            return groups;
        }
        /** Self controls (frame, ordinal, type, value), the ordinal counting every event in file order. */
        List<ObsDataStore.RawSelfControl> controls(){
            var out=new ArrayList<ObsDataStore.RawSelfControl>();int ordinal=0;
            for(var g:groups().entrySet())for(var e:g.getValue()){
                int t=e.rawEventType;if(e.resourceIndex==-1&&(t==12||t==15||t==16||t==17||t==18||t==27))out.add(new ObsDataStore.RawSelfControl(g.getKey(),ordinal,t,e.paramX));ordinal++;}
            return out;
        }
        /** SOUND frames and attachments off booster nodes ({@code presentation_release_frames}). */
        List<Integer> releaseFrames(){
            var f=new TreeSet<Integer>();
            for(var e:events)if(e.frame>=0&&(e.type==SOUND||e.type==ATTACH&&!e.node.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","").startsWith("boost")))f.add(e.frame);
            return List.copyOf(f);
        }
        boolean sounds(){return events.stream().anyMatch(e->e.type==SOUND);}
    }

    static Map<String,Action> actions(JsonObject specActions,JsonObject specEvents){
        var events=new LinkedHashMap<String,List<JsonObject>>();
        for(var a:specActions.keySet())events.put(a,new ArrayList<>());
        if(specEvents!=null)for(var e:specEvents.entrySet()){
            String key=e.getKey();boolean pattern=key.endsWith("*");int matched=0;
            for(var a:specActions.keySet())if(pattern?a.startsWith(key.substring(0,key.length()-1)):a.equals(key)){matched++;for(var item:e.getValue().getAsJsonArray())events.get(a).add(item.getAsJsonObject());}
            if(matched==0)throw new IllegalArgumentException("action events name no action: "+key);
        }
        var out=new LinkedHashMap<String,Action>();
        for(var a:specActions.entrySet()){
            var paths=new ArrayList<String>();var types=new ArrayList<Integer>();var list=new ArrayList<Event>();
            for(var item:events.get(a.getKey())){
                int frame=item.get("frame").getAsInt();if(frame<0)throw new IllegalArgumentException("event frame must be >= 0: "+a.getKey());
                if(item.has("delay"))list.add(new Event(frame,DELAY,-1,item.get("delay").getAsFloat(),""));
                else if(item.has("sound")){String id=item.get("sound").getAsString();if(!id.matches("\\d+"))throw new IllegalArgumentException("numeric sound id required: "+id);
                    String path="sdrs\\"+id+".zsd";int slot=paths.indexOf(path);if(slot<0){slot=paths.size();paths.add(path);types.add(ObsDataStore.RES_TYPE_SOUND);}
                    list.add(new Event(frame,SOUND,slot,0f,""));}
                else if(item.has("effect")){String id=item.get("effect").getAsString();if(!id.matches("\\d+"))throw new IllegalArgumentException("numeric effect id required: "+id);
                    int slot=paths.size();paths.add("Fxrs\\"+id+".zfx");types.add(ObsDataStore.RES_TYPE_EFFECT);
                    list.add(new Event(frame,ATTACH,slot,item.has("scale")?item.get("scale").getAsFloat():1f,item.get("node").getAsString()));}
                else throw new IllegalArgumentException("event kind not supported: "+item);
            }
            list.sort(Comparator.comparingInt(Event::frame));
            out.put(a.getKey(),new Action(a.getKey(),a.getValue().getAsString(),paths,types,list));
        }
        return out;
    }

    /** The model's presentation: the global script, then one action per spec entry on its clip, each with
     * its resources and events; every action listed in the common catalog with its self controls. */
    static ObsDataStore presentation(Map<String,Action> actions,Map<String,Integer> frames){
        var animations=new LinkedHashMap<String,ObsAnimationData>();var common=new ArrayList<ObsDataStore.CommonAction>();
        var resources=new ObsResourceTable.Builder();var aggregate=new ArrayList<String>();
        animations.put("Global_Script",new ObsAnimationData("Global_Script","",0,new LinkedHashMap<>(),List.of()));
        common.add(new ObsDataStore.CommonAction(0,"Global_Script","Global_is_None_Anim",List.of()));
        resources.addAction("Global_Script",List.of(),List.of());
        int ordinal=1;
        for(var a:actions.values()){
            if(!frames.containsKey(a.clip()))throw new IllegalArgumentException("action "+a.name()+" names an unbuilt clip "+a.clip());
            String path="anrs\\"+a.clip()+".ani";
            animations.put(a.name(),new ObsAnimationData(a.name(),path,0,a.groups(),a.paths()));
            common.add(new ObsDataStore.CommonAction(ordinal++,a.name(),path,a.controls()));
            resources.addAction(a.name(),a.paths(),a.types());
            for(String p:a.paths())if(!aggregate.contains(p))aggregate.add(p);
        }
        return ObsDataStore.fromInputs(aggregate,animations,0,List.of(),List.of(),resources.build(),common,true,List.of());
    }

    /** The model's rows in {@code runtime/model_action_controls.json}: every action with self controls. */
    static JsonObject controlsTable(Map<String,Action> actions){
        var out=new JsonObject();
        for(var a:actions.values()){
            var controls=a.controls();if(controls.isEmpty())continue;
            var rows=new JsonArray();for(var c:controls){var r=new JsonArray();r.add(c.frame());r.add(c.ordinal());r.add(c.type());r.add(c.value());rows.add(r);}
            var row=new JsonObject();row.addProperty("animation",a.clip());row.add("controls",rows);
            var release=new JsonArray();a.releaseFrames().forEach(release::add);row.add("presentationReleaseFrames",release);
            out.add(a.name(),row);
        }
        return out;
    }

    /** Fills a weapon slot's token timing from its spec entry ({@code tokens}: token to action;
     * {@code attackSpeedRate}: the ordinary tokens' playback rate, default 1): {@code animations},
     * {@code sourceActionTimeline} (the bound action), frames, ticks and playback rate per token, release
     * frame and tick where the action has one, and the tokens whose action plays a sound. Ordinary tokens
     * ({@code stay1..5}, {@code range_fire}) play at that rate, others at 1. */
    static void weaponTiming(JsonObject weapon,JsonObject entry,Map<String,Action> actions,Map<String,Integer> frames,String model){
        float rate=entry.has("attackSpeedRate")?entry.get("attackSpeedRate").getAsFloat():1f;var tokens=entry.getAsJsonObject("tokens");
        var animations=new JsonObject();var timeline=new JsonObject();var frameMap=new JsonObject();var ticks=new JsonObject();var rates=new JsonObject();
        var releaseFrames=new JsonObject();var releaseTicks=new JsonObject();var soundTokens=new TreeSet<String>();
        for(var t:tokens.entrySet()){
            String token=t.getKey();var a=actions.get(t.getValue().getAsString());if(a==null)throw new IllegalArgumentException("weapon token "+token+" names no action: "+t.getValue());
            int count=frames.get(a.clip());float r=token.matches("stay[1-5]")||token.equals("range_fire")?rate:1f;
            animations.addProperty(token,a.clip());
            var line=new JsonObject();line.addProperty("timelineId",model+":"+a.name());line.addProperty("obsAction",a.name());line.addProperty("requestedObsAction",a.name());
            line.addProperty("bindingObsAction",a.name());line.addProperty("actionBindingStatus","builtin-unit-spec-action");line.addProperty("animationId",a.clip());
            line.addProperty("frameCount",count);line.addProperty("playbackRate",r);line.addProperty("durationTicks20",ticks(count,r));
            var release=a.releaseFrames();
            if(!release.isEmpty()){int f=release.getFirst();line.addProperty("releaseFrameCandidate",f);line.addProperty("releaseTick20Candidate",ticks(f+1,r));releaseFrames.addProperty(token,f);releaseTicks.addProperty(token,ticks(f+1,r));}
            line.addProperty("claimStatus","builtin-unit-authored-event-timeline");timeline.add(token,line);
            frameMap.addProperty(token,count);ticks.addProperty(token,ticks(count,r));rates.addProperty(token,r);
            if(a.sounds())soundTokens.add(token);
        }
        weapon.add("animations",animations);weapon.add("sourceActionTimeline",timeline);weapon.add("sourceAnimationFrames",frameMap);
        weapon.add("sourceAnimationTicks20",ticks);weapon.add("sourceAnimationPlaybackRate",rates);weapon.add("sourceReleaseFrames",releaseFrames);
        weapon.add("sourceReleaseTicks20",releaseTicks);var sounds=new JsonArray();soundTokens.forEach(sounds::add);weapon.add("sourceObsSoundTokens",sounds);
    }

    /** Server ticks (20 Hz) covering an inclusive 30 fps frame domain at a playback rate, rounded up
     * exactly from the float's binary value ({@code animation_ticks_20tps_at_rate}). */
    static int ticks(int frameCount,float rate){
        var r=new java.math.BigDecimal(rate);
        var numerator=java.math.BigDecimal.valueOf((long)(Math.max(1,frameCount)-1)*20L);
        var denominator=r.multiply(java.math.BigDecimal.valueOf(30));
        int t=numerator.divide(denominator,0,java.math.RoundingMode.CEILING).intValueExact();
        return Math.max(1,t);
    }
}
