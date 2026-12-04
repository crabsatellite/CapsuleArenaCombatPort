package dev.capsulearena.combat;

import java.util.HashMap;
import java.util.Map;

/** Minecraft-only deployment arrangement, not native spawn admission. An item
 * selecting an alternate-only form must initialize the same two owned models
 * and banks as its unique authenticated reciprocal pair. No names, static
 * GridData+131 projection, timer or missing-animation fallback selects it. */
public final class SourceFormDeployment {
    private static final Map<String,String> ALTERNATE_ORIGINS=resolve();
    private SourceFormDeployment(){}
    public static String constructorForm(String selected){return ALTERNATE_ORIGINS.getOrDefault(selected,selected);}
    public static boolean alternateAtDeployment(String selected){return ALTERNATE_ORIGINS.containsKey(selected);}
    public static Map<String,String> alternateOrigins(){return ALTERNATE_ORIGINS;}
    private static Map<String,String> resolve(){
        var result=new HashMap<String,String>();
        for(var forward:SourceTransformActionTimeline.profiles().values()){
            if(forward.bank()!=0||SourceTransformActionTimeline.get(forward.target(),false)!=null)continue;
            var reverse=SourceTransformActionTimeline.get(forward.target(),true);
            var selected=SourceWeaponBank.definition(forward.target());
            var origin=SourceWeaponBank.definition(forward.source());
            if(reverse==null||!reverse.target().equals(forward.source())||selected==null||origin==null
                    ||!selected.alternateFormId().equals(forward.source())||!origin.alternateFormId().equals(forward.target())
                    ||!forward.carrier().equals(forward.target())||!reverse.carrier().equals(forward.target())
                    ||!forward.model().equals(reverse.model())||!forward.commitBeforeAnimation()||reverse.commitBeforeAnimation())continue;
            if(result.putIfAbsent(forward.target(),forward.source())!=null)
                throw new IllegalStateException("ambiguous alternate-only deployment lineage "+forward.target());
        }
        // The original content holds 220 alternate-only forms; imported unit catalogues add theirs.
        var original=dev.capsulearena.data.SourceUnitCount.originalUnitIds();
        if(!original.isEmpty()&&(result.keySet().stream().filter(original::contains).count()!=220||!"12027".equals(result.get("12028"))))
            throw new IllegalStateException("alternate-only deployment source corpus drift");
        return Map.copyOf(result);
    }
}
