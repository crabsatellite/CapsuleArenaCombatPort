package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** CSkill Type2 admission/release material commands, independent of form-model
 * pointer swaps. Other visual types/ZFX producers and original pixels stay open. */
public final class SourceSkillMaterialState {
    private static final Map<Integer,Integer> TYPES=load();
    public static final SourceModelMaterialState.Colour EMISSION=new SourceModelMaterialState.Colour(.6f,0,0,255);
    private List<Integer> active=List.of();
    private final java.util.Set<Long> initializedBanks=new HashSet<>();
    private long admissions,releases;
    public static boolean hasMaterialProducer(int skill){return TYPES.getOrDefault(skill,-1)==2;}
    public record Snapshot(List<Integer> active,long admissions,long releases,int initializedBanks) { }
    public Snapshot snapshot(){return new Snapshot(active,admissions,releases,initializedBanks.size());}
    public void clear(){active=List.of();initializedBanks.clear();admissions=releases=0;}
    public void synchronize(List<Integer> activeSkillIds,SourceModelAppearanceBank bank){
        List<Integer> next=activeSkillIds.stream().filter(SourceSkillMaterialState::hasMaterialProducer).distinct().toList();
        List<Integer> removed=active.stream().filter(id->!next.contains(id)).toList();
        List<Integer> added=next.stream().filter(id->!active.contains(id)).toList();
        for(var entry:bank.loadedEntries()){
            boolean first=initializedBanks.add(entry.id());
            for(int ignored:removed)apply(entry.materials(),false);
            for(int ignored:added)apply(entry.materials(),true);
            // Native setup normally loads both banks before CSkill admission.
            // Asset reload may replace a bank during an already active latch.
            if(first&&added.isEmpty())for(int ignored:next)apply(entry.materials(),true);
        }
        releases+=removed.size();admissions+=added.size();active=next;
    }
    static void apply(SourceModelMaterialState material,boolean activation){
        // Literal i0..4 and i9..min(count,13)-1;6E7800 maps i to index i+1.
        // Invalid host indexes are rejected, never clamped/remapped to a bone.
        for(int i=0;i<5;i++)write(material,i+1,activation);
        for(int i=9;i<Math.min(material.size(),13);i++)write(material,i+1,activation);
    }
    private static void write(SourceModelMaterialState material,int index,boolean activation){
        if(activation)material.writeSkillEmission(index,EMISSION);else material.restoreSkillMaterial(index);
    }
    private static Map<Integer,Integer> load(){
        String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/skill_materials.json");
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(path)){
            if(stream==null)throw new IllegalStateException("missing source skill material carrier");
            var root=JsonParser.parseString(new String(stream.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
            if(root.get("schemaVersion").getAsInt()!=1||!dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceExeSha256").getAsString()))
                throw new IllegalStateException("skill material source identity differs");
            var types=new HashMap<Integer,Integer>();
            for(var e:root.getAsJsonObject("profiles").entrySet()){
                var p=e.getValue().getAsJsonObject();int id=Integer.parseInt(e.getKey());
                if(p.get("skillId").getAsInt()!=id)throw new IllegalStateException("skill material id differs");
                types.put(id,p.get("visualTypeRaw").getAsInt());
            }
            return Map.copyOf(types);
        }catch(Exception e){throw new IllegalStateException("source skill materials unavailable",e);}
    }
}
