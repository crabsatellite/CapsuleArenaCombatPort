package dev.capsulearena.data;

import dev.combatcontent.protocol.*;
import dev.combatcontent.bridge.ActorDocuments;
import dev.capsulearena.combat.SourceWeaponContentAdapter;
import dev.capsulearena.combat.SourceEquipmentSkillRegistry;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private source-form projection. Original tables, modifiers and behavior bindings stay outside the protocol. */
public final class SourceActorContentAdapter {
    private static final Map<UnitDefinition,ActorDocuments.Definition> CACHE=new LinkedHashMap<>(256,.75f,true);
    private SourceActorContentAdapter() {}
    public static ActorDocuments.Definition definition(UnitDefinition source) {
        synchronized(CACHE){var known=CACHE.get(source);if(known!=null)return known;}
        var m=Objects.requireNonNull(source.getSourceMovementProfile(),"source actor movement not resolved");
        var motion=new ActorDocument.Motion(.05,m.runSpeedBlocksPerTick(),m.boostSpeedBlocksPerTick(),m.quickStepSpeedBlocksPerTick(),m.motionRateRaw(),m.boostGaugeMaximum(),m.boostIncreasePerSecond(),m.boostDecreasePerSecond());
        var weapons=new TreeMap<String,WeaponDocument>();var refs=new TreeMap<String,ContentId>();
        for(int slot=0;slot<4;slot++){var weapon=source.getCombatWeapon(slot);if(weapon==null)continue;var doc=SourceWeaponContentAdapter.document(weapon);String name="slot."+slot;weapons.put(name,doc);refs.put(name,doc.id());}
        var id=new ContentId("compat:actor/"+FolderPack.sha256(source.getUnitId().getBytes(StandardCharsets.UTF_8)));
        var result=new ActorDocuments.Definition(new ActorDocument(id,source.getHp(),source.getAttack(),source.getDefense(),motion,refs),weapons);
        synchronized(CACHE){var known=CACHE.get(source);if(known!=null)return known;CACHE.put(source,result);while(CACHE.size()>256)CACHE.remove(CACHE.keySet().iterator().next());}
        return result;
    }
    public static ActorDocument.Motion resolvedMotion(SourceEquipmentSkillRegistry.ResolvedMovement m) {
        return new ActorDocument.Motion(.05,m.runSpeedBlocksPerTick(),m.boostSpeedBlocksPerTick(),m.quickStepSpeedBlocksPerTick(),m.motionRateRaw(),m.boostGaugeMaximum(),m.boostIncreasePerSecond(),m.boostDecreasePerSecond());
    }
}
