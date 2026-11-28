package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.util.*;
/** Natural single-shot FX birth audit, attributed to the literal weapon and firing OBS resources. */
public final class ArenaSingleShotClientChecks {
    private static final Map<String,Integer> expected=new LinkedHashMap<>(),observed=new LinkedHashMap<>();
    private static final Map<String,Integer> expectedRestores=new LinkedHashMap<>();
    private record Tracked(dev.capsulearena.vfx.ArenaEffect effect,long restores,long resets) {}
    private static final Map<Integer,Tracked> tracked=new LinkedHashMap<>();
    private static final JsonArray births=new JsonArray(),frames=new JsonArray();
    private static UnitEntity owner;private static int ammoBefore;
    private ArenaSingleShotClientChecks(){}
    private static String path(String raw){return raw==null?"":raw.replace('\\','/').toLowerCase(Locale.ROOT).replaceFirst("^.*fxrs/",(ContentIdentity.root()+"/fxrs/"));}
    private static void expect(String raw){String p=path(raw);if(!p.isBlank())expected.merge(p,1,Integer::sum);}
    public static void begin(UnitEntity g,int slot){
        end();expected.clear();observed.clear();expectedRestores.clear();tracked.clear();births.asList().clear();frames.asList().clear();owner=g;
        ammoBefore=g.getSyncedWeaponHudAmmoCurrent(slot);var def=g.getUnitDefinition();var weapon=def.getCombatWeapon(slot);
        expect(weapon.getSourceProfile().muzzleEffectPath());expect(weapon.getSourceProfile().impactEffectPath());
        var model=ArenaModelManager.getModel(def.getModelLocation());var store=model.getObsDataStore();
        String action=weapon.getSourceObsAction("range_fire");if(action==null||action.isBlank())action="atk0"+(slot+1)+"_stay";
        var obs=store.getAnimation(action);if(obs==null)throw new IllegalStateException("missing source firing OBS action "+action);
        var nodes=def.getRuntimeWeaponAttachmentNodesForSlot(slot);
        for(var e:obs.getEventsBetweenFrames(-1,Integer.MAX_VALUE)) {
            if((e.rawEventType==2||e.rawEventType==6)&&nodes.contains(e.boneName)) {
                String resource=obs.getResourcePath(e.effectSlotIndex());if(resource==null)resource=store.getResourcePath(e.effectSlotIndex());
                if(resource==null)throw new IllegalStateException("unresolved source shot resource "+e.effectSlotIndex());
                expect(resource);
                if(e.rawEventType==6)expectedRestores.merge(path(resource),1,Integer::sum);
            }
        }
        var manager=ArenaEffectManager.getInstance();
        for(int id:manager.getEffectsForEntity(g.getId())) {
            var effect=manager.getEffect(id);
            if(effect!=null&&expected.containsKey(path(effect.def.sourcePath)))
                tracked.put(id,new Tracked(effect,effect.getSourceForcedRestoreCount(),effect.getSourceExplicitResetCount()));
        }
        ArenaEffectManager.getInstance().setBirthObserver(ArenaSingleShotClientChecks::birth);
    }
    private static void birth(ArenaEffectManager.Birth b){
        String p=path(b.path());if(!expected.containsKey(p)||b.parent()>=0&&b.parent()!=owner.getId())return;
        observed.merge(p,1,Integer::sum);var row=new JsonObject();row.addProperty("path",p);row.addProperty("effectId",b.id());
        var effect=ArenaEffectManager.getInstance().getEffect(b.id());
        if(effect!=null)tracked.put(b.id(),new Tracked(effect,effect.getSourceForcedRestoreCount(),effect.getSourceExplicitResetCount()));
        row.addProperty("parent",b.parent());row.addProperty("tick",Minecraft.getInstance().level.getGameTime());row.addProperty("nano",System.nanoTime());
        row.addProperty("actionSequence",owner.getCombatActionSequence());births.add(row);
    }
    public static void observe(){
        if(owner==null)return;var draw=dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(owner);if(draw==null)return;
        var row=new JsonObject();row.addProperty("tick",Minecraft.getInstance().level.getGameTime());row.addProperty("actionSequence",draw.sequence());
        row.addProperty("ani",draw.animation()==null?"":draw.animation().toString());row.addProperty("frame",draw.frame());row.addProperty("rewinds",draw.rewinds());frames.add(row);
    }
    public static JsonObject result(int minimumAmmo){
        var restores=new LinkedHashMap<String,Integer>();long resetCalls=0;
        for(var entry:tracked.values()) {
            long count=entry.effect().getSourceForcedRestoreCount()-entry.restores();
            if(count>0)restores.merge(path(entry.effect().def.sourcePath),Math.toIntExact(count),Integer::sum);
            resetCalls+=entry.effect().getSourceExplicitResetCount()-entry.resets();
        }
        var r=new JsonObject();r.addProperty("passed",ammoBefore-minimumAmmo==1&&expected.equals(observed)
                &&expectedRestores.equals(restores)&&resetCalls==0);
        r.add("expectedForcedRestores",new Gson().toJsonTree(expectedRestores));
        r.add("observedForcedRestores",new Gson().toJsonTree(restores));r.addProperty("explicitResetCalls",resetCalls);
        r.addProperty("ammoConsumed",ammoBefore-minimumAmmo);r.add("expected",new Gson().toJsonTree(expected));r.add("observed",new Gson().toJsonTree(observed));
        r.add("births",births.deepCopy());r.add("animationFrames",frames.deepCopy());return r;
    }
    public static void end(){ArenaEffectManager.getInstance().setBirthObserver(null);owner=null;}
}
