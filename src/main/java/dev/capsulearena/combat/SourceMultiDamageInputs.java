package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Existing selected-CS producer; independent client fields, not server SkillPart aliases. */
public final class SourceMultiDamageInputs {
    private record Option(String key,int value,int minimum,int maximum) {}
    public record Values(float power1,float power2,float power3,int pierce2,int pierce3,int shieldModifier) {
        public float power(int range){return range==1?power1:range==2?power2:range==3?power3:1;}
        public int pierce(int range){return range==2?pierce2:range==3?pierce3:0;}
    }
    private static final Map<Integer,List<Option>> PROFILES=load();
    private SourceMultiDamageInputs() {}
    public static Values resolve(List<Integer> skills) {
        float[] power={1,1,1};int[] pierce={0,0};int shield=0;
        for(int skill:skills) {
            var options=PROFILES.get(skill);if(options==null)throw new IllegalArgumentException("unknown source damage-input CS");
            for(var o:options) {
                if(o.key().startsWith("power")){int i=o.key().charAt(5)-'1';double scale=(double).001f;
                    power[i]=(float)((double)power[i]+o.value()*scale);
                    power[i]=Math.clamp(power[i],(float)(1+o.minimum()*scale),(float)(1+o.maximum()*scale));
                } else if(o.key().startsWith("pierce")){int i=o.key().charAt(6)-'2';
                    pierce[i]=Math.clamp((pierce[i]+o.value())&255,o.minimum()&255,o.maximum()&255);
                } else if(o.key().equals("shieldModifier"))shield=(short)(shield+(short)o.value());
                else throw new IllegalStateException("unknown source damage input");
            }
        }
        return new Values(power[0],power[1],power[2],pierce[0],pierce[1],shield);
    }
    private static Map<Integer,List<Option>> load() {
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/multi_damage_inputs.json");
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if(input==null)throw new IllegalStateException("missing "+path);
            var root=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            var result=new HashMap<Integer,List<Option>>();
            for(var entry:root.getAsJsonObject("profiles").entrySet()) {
                var values=new ArrayList<Option>();for(var item:entry.getValue().getAsJsonArray()) {var o=item.getAsJsonObject();
                    values.add(new Option(o.get("key").getAsString(),o.get("value").getAsInt(),o.get("minimum").getAsInt(),o.get("maximum").getAsInt()));}
                result.put(Integer.parseInt(entry.getKey()),List.copyOf(values));
            }
            return Map.copyOf(result);
        }catch(Exception e){throw new IllegalStateException("source damage inputs unavailable",e);}
    }
}
