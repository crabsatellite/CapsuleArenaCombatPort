package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.data.*;
import dev.combatcontent.protocol.ActorDocument;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceActorContentAdapterTest {
    @Test void allPackagedFormsRetainExactHealthStatsMotionAndNamedWeaponInputs()throws Exception {
        int count=0,weapons=0;
        try(var files=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var file:files.filter(p->p.toString().endsWith(".json")).sorted().toList()){
                String id=file.getFileName().toString().replace(".json","");var source=UnitDefinition.fromJson(id,Files.readString(file));assertNotNull(source,id);
                var compiled=SourceActorContentAdapter.definition(source);var actor=compiled.actor();var m=source.getSourceMovementProfile();
                assertEquals(actor,ActorDocument.decode(actor.encode()));assertEquals(source.getHp(),actor.maximumHealth(),id);
                assertEquals(source.getAttack(),actor.attack(),id);assertEquals(source.getDefense(),actor.defense(),id);
                assertEquals(m.runSpeedBlocksPerTick(),actor.motion().runBlocksPerStep(),id);assertEquals(m.motionRateRaw(),actor.motion().animationRate(),id);
                assertEquals(m.boostGaugeMaximum(),actor.motion().boostCapacity(),id);assertEquals(m.boostIncreasePerSecond(),actor.motion().boostRegenerationPerSecond(),id);
                for(int slot=0;slot<4;slot++){
                    var weapon=source.getCombatWeapon(slot);String name="slot."+slot;
                    if(weapon==null)assertFalse(actor.weapons().containsKey(name));
                    else {weapons++;assertEquals(SourceWeaponContentAdapter.document(weapon),compiled.weapons().get(name),id);}
                }count++;
            }
        }
        assertEquals(1111,count);assertEquals(4158,weapons);System.out.println("ACTOR_COMMON_PROJECTION forms="+count+" weapons="+weapons);
    }
}
