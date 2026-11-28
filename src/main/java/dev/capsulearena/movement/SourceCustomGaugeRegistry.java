package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 410FC0/4116A0 custom-option inputs. E98 is never an E90/EA0 feature bank.
 * Selected skills use the declared MC loadout order; only unconditional
 * source options are admitted without an additional live admission result. */
public final class SourceCustomGaugeRegistry {
    private SourceCustomGaugeRegistry() {}
    public enum Admission { ADMITTED, REJECTED, UNOBSERVED }
    public record Definition(int optionId,int applyTypeRaw,int featureRaw,int minimumRaw,int maximumRaw,
                             int timing0Raw,int timing1Raw,String gaugeTarget) {
        public Definition {byteValue(applyTypeRaw);byteValue(featureRaw);}
        public float applyFloat(float current,int raw){
            // Native widens the stored .001f constant, adds, then stores f32.
            float value=(float)(current+raw*(double).001f);
            float low=(float)(minimumRaw*(double).001f),high=(float)(maximumRaw*(double).001f);
            if(value<low)value=low;else if(value>high)value=high;
            return value;
        }
        public int applyDuration(int current,int raw){
            int value=current+(raw/60)*1000,low=(minimumRaw/60)*1000,high=(maximumRaw/60)*1000;
            if(value<low)value=low;else if(value>high)value=high;
            return value;
        }
    }
    public record Option(int ownerGroup,int slot,int optionId,int valueTypeRaw,int rawValue,List<Integer> auxiliaryValuesRaw) {
        public Option {byteValue(valueTypeRaw);if(slot<1||slot>5)throw new IllegalArgumentException("source slot1..5 required");
            auxiliaryValuesRaw=List.copyOf(auxiliaryValuesRaw);if(auxiliaryValuesRaw.size()!=4)throw new IllegalArgumentException("four source auxiliary values required");}
    }
    public record Profile(int skillId,String name,boolean gaugeRelevant,List<Option> options) {
        public Profile {Objects.requireNonNull(name);options=List.copyOf(options);}
    }
    /** Unknown conditional presence is tracked per bit; a known admitted
     * duplicate feature still proves YES. A row/value of zero is not absence. */
    public record FeatureBank(long present,long known) {
        public FeatureBank {if((present&~known)!=0)throw new IllegalArgumentException("present feature must be known");}
        public SourceGaugeRuntime.Truth query(int feature){long bit=featureBit(feature);
            if(bit==0)return SourceGaugeRuntime.Truth.NO;
            return (known&bit)==0?SourceGaugeRuntime.Truth.UNKNOWN:(present&bit)!=0?SourceGaugeRuntime.Truth.YES:SourceGaugeRuntime.Truth.NO;}
    }
    public record Resolved(boolean payloadObserved,List<Integer> skillIds,Float ba0,Float ba4,Float ba8,Integer durationMilliseconds,
                           FeatureBank customFeatures,List<Option> admitted,List<Option> unresolved) {
        public Resolved {skillIds=List.copyOf(skillIds);admitted=List.copyOf(admitted);unresolved=List.copyOf(unresolved);Objects.requireNonNull(customFeatures);}
        public static final Resolved EMPTY=new Resolved(true,List.of(),0f,0f,0f,0,new FeatureBank(0,-1L),List.of(),List.of());
        public static final Resolved UNOBSERVED=new Resolved(false,List.of(),null,null,null,null,new FeatureBank(0,0),List.of(),List.of());
    }
    @FunctionalInterface public interface AdmissionProvider {Admission admission(Option option,Definition definition);}
    private record Key(int option,int owner) {}
    private record Library(Map<Integer,Definition> definitions,Map<Integer,Profile> profiles,Set<Integer> relevant) {}
    private static final Library LIBRARY=load();
    public static Profile profile(int id){return LIBRARY.profiles().get(id);}
    public static Set<Integer> skillIds(){return LIBRARY.profiles().keySet();}
    public static Definition definition(int id){return LIBRARY.definitions().get(id);}
    public static Set<Integer> relevantSkillIds(){return LIBRARY.relevant();}
    public static int profileCount(){return LIBRARY.profiles().size();}
    public static long featureBit(int feature){return feature>0&&feature<=64?1L<<(feature-1):0;}

    public static Resolved resolve(List<Integer> skillIds){
        return resolve(skillIds,(option,definition)->definition.applyTypeRaw()==0?Admission.ADMITTED:Admission.UNOBSERVED);
    }
    public static Resolved resolve(List<Integer> requested,AdmissionProvider admission){
        Objects.requireNonNull(admission);var ids=List.copyOf(requested);var seen=new HashSet<Integer>();var ordered=new ArrayList<Option>();
        for(int id:ids){if(!seen.add(id))throw new IllegalArgumentException("duplicate custom skill "+id);
            var p=profile(id);if(p==null)throw new IllegalArgumentException("unknown current custom skill "+id);ordered.addAll(p.options());}
        return resolveOptions(ids,ordered,LIBRARY.definitions(),admission);
    }
    /** Runtime option identities are (optionId, customSkillId), not globally
     * deduplicated option IDs. The caller must supply admitted source order. */
    public static Resolved resolveOptions(List<Integer> skillIds,List<Option> options,Map<Integer,Definition> definitions,AdmissionProvider admission){
        Float ba0=0f,ba4=0f,ba8=0f;Integer duration=0;long present=0,possible=0;
        var admitted=new ArrayList<Option>();var unresolved=new ArrayList<Option>();var keys=new HashSet<Key>();var possibleKeys=new HashSet<Key>();
        for(var option:options){
            var definition=definitions.get(option.optionId());if(definition==null)throw new IllegalArgumentException("missing custom option "+option.optionId());
            var key=new Key(option.optionId(),option.ownerGroup());if(keys.contains(key))continue;
            var decision=Objects.requireNonNull(admission.admission(option,definition));
            if(decision==Admission.REJECTED)continue;
            long bit=featureBit(definition.featureRaw());boolean known=decision==Admission.ADMITTED&&!possibleKeys.contains(key);
            if(decision==Admission.ADMITTED){present|=bit;keys.add(key);admitted.add(option);}
            else {possible|=bit;possibleKeys.add(key);unresolved.add(option);}
            if(definition.gaugeTarget()==null)continue;
            switch(definition.gaugeTarget()){
                case "BA0"->ba0=known&&ba0!=null?definition.applyFloat(ba0,option.rawValue()):null;
                case "BA4"->ba4=known&&ba4!=null?definition.applyFloat(ba4,option.rawValue()):null;
                case "BA8"->ba8=known&&ba8!=null?definition.applyFloat(ba8,option.rawValue()):null;
                case "D3C"->duration=known&&duration!=null?definition.applyDuration(duration,option.rawValue()):null;
                default->throw new IllegalArgumentException("unknown gauge custom target");
            }
        }
        return new Resolved(true,skillIds,ba0,ba4,ba8,duration,new FeatureBank(present,~(possible&~present)),admitted,unresolved);
    }
    private static Library load(){
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/custom_gauge_options.json"))){
            if(stream==null)throw new IllegalStateException("missing source custom gauge carrier");
            JsonObject root=JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
            var src=root.getAsJsonObject("source");
            if(root.get("schemaVersion").getAsInt()!=1
                    ||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(src.get("binarySha256").getAsString())
                    ||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(src.get("skillSha256").getAsString())
                    ||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(src.get("optionSha256").getAsString()))throw new IllegalStateException("source custom gauge identity/domain drift");
            var definitions=new LinkedHashMap<Integer,Definition>();var profiles=new LinkedHashMap<Integer,Profile>();var relevant=new LinkedHashSet<Integer>();
            for(var entry:root.getAsJsonObject("definitions").entrySet()){
                var v=entry.getValue().getAsJsonObject();int id=v.get("optionId").getAsInt();if(id!=Integer.parseInt(entry.getKey()))throw new IllegalStateException("option key drift");
                definitions.put(id,new Definition(id,v.get("applyTypeRaw").getAsInt(),v.get("featureRaw").getAsInt(),
                        v.get("minimumRaw").getAsInt(),v.get("maximumRaw").getAsInt(),v.get("timing0Raw").getAsInt(),v.get("timing1Raw").getAsInt(),
                        v.get("gaugeTarget").isJsonNull()?null:v.get("gaugeTarget").getAsString()));
            }
            for(var entry:root.getAsJsonObject("profiles").entrySet()){
                var v=entry.getValue().getAsJsonObject();int id=v.get("skillId").getAsInt(),lastSlot=0;var options=new ArrayList<Option>();
                if(id!=Integer.parseInt(entry.getKey()))throw new IllegalStateException("custom skill key drift");
                for(var element:v.getAsJsonArray("options")){
                    var o=element.getAsJsonObject();int slot=o.get("slot").getAsInt(),optionId=o.get("optionId").getAsInt();
                    if(slot<=lastSlot||!definitions.containsKey(optionId))throw new IllegalStateException("source option order/definition drift");lastSlot=slot;
                    var auxiliary=new ArrayList<Integer>();o.getAsJsonArray("auxiliaryValuesRaw").forEach(x->auxiliary.add(x.getAsInt()));
                    options.add(new Option(id,slot,optionId,o.get("valueTypeRaw").getAsInt(),o.get("rawValue").getAsInt(),auxiliary));
                }
                boolean gauge=options.stream().anyMatch(o->definitions.get(o.optionId()).gaugeTarget()!=null
                        ||definitions.get(o.optionId()).featureRaw()==15||definitions.get(o.optionId()).featureRaw()==16);
                if(gauge!=v.get("gaugeRelevant").getAsBoolean())throw new IllegalStateException("gauge relevance drift");
                if(gauge)relevant.add(id);profiles.put(id,new Profile(id,v.get("name").getAsString(),gauge,options));
            }
            if(definitions.size()!=root.get("definitionCount").getAsInt()||profiles.size()!=root.get("profileCount").getAsInt()||relevant.size()!=root.get("gaugeRelevantProfileCount").getAsInt())throw new IllegalStateException("custom gauge count drift");
            return new Library(Map.copyOf(definitions),Map.copyOf(profiles),Set.copyOf(relevant));
        }catch(Exception error){throw new IllegalStateException("cannot load source custom gauge carrier",error);}
    }
    private static void byteValue(int value){if(value<0||value>255)throw new IllegalArgumentException("literal source byte required");}
}
