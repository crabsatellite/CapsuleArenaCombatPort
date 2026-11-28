package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.data.UnitDefinition;
import dev.combatcontent.protocol.WeaponDocument;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponContentAdapterTest {
    @Test void everyPackagedEnabledWeaponProjectsTheExistingCommonParametersExactly() throws Exception {
        int units=0,weapons=0;
        try(var files=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))) {
            for(var path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()) {
                String id=path.getFileName().toString().replace(".json","");var unit=UnitDefinition.fromJson(id,Files.readString(path));
                assertNotNull(unit,id);units++;
                for(int slot=0;slot<4;slot++) {
                    var source=unit.getCombatWeapon(slot);if(source==null)continue;weapons++;
                    var doc=SourceWeaponContentAdapter.document(source);assertEquals(doc,WeaponDocument.decode(doc.encode()));
                    assertEquals(source.getDamage(),doc.damage(),id);assertEquals(source.getRange(),doc.reachBlocks(),id);
                    assertEquals(source.getAmmo(),doc.capacity(),id);assertEquals(source.getCooldownTicks(),doc.cooldownSteps(),id);
                    assertEquals(Math.max(1,Math.min(5,source.getComboMax())),doc.chainLength(),id);
                    assertEquals(source.getReloadTimeTicks(),(int)Math.ceil(doc.recovery().threshold()/doc.recovery().updatesPerStep()),id);
                }
            }
        }
        assertTrue(units>1000);assertTrue(weapons>3000);
        System.out.println("CONTENT_WEAPON_COMPATIBILITY units="+units+" weapons="+weapons);
    }
}
