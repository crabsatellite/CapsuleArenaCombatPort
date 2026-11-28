package dev.capsulearena.combat;

import dev.combatcontent.protocol.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContentWeaponSlotTest {
    @Test void externalFolderInputsDriveTheSameSlotAndItsOnlyCapacityAccumulator() throws Exception {
        var spec=FolderPack.load(Path.of("framework/content-protocol/examples/weapon-training")).weapons().get(new ContentId("example:training_blaster"));
        var behavior=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,99,5,3,10,1,Map.of("range_fire","example"));
        var slot=WeaponSlot.fromContent(spec,behavior);
        assertSame(spec,slot.contentSpecification());assertEquals(12,slot.getAmmoMax());assertEquals(7.5f,slot.getDamageForCombo(0));
        assertEquals(60,slot.getRangeForCombo(0));assertEquals(7,slot.cooldownTicks);assertEquals(120,slot.reloadTimeTicks);
        assertEquals(behavior.getAnimationId("range_fire"),slot.getAnimationId("range_fire"));
        slot.consumeAmmo();for(int i=0;i<119;i++)slot.tickReload();assertEquals(11,slot.getAmmoCurrent());assertEquals(119,slot.getReloadProgress());
        slot.tickReload();assertEquals(12,slot.getAmmoCurrent());assertEquals(0,slot.getReloadProgress());
        assertEquals(3,behavior.getAmmoCurrent(),"uninstalled behavior template did not acquire resource ownership");
    }
    @Test void incompatibleHostTimeOrChainsAreNotSilentlyRoundedOrClamped() {
        var behavior=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,1,1,1,1,Map.of());var id=new ContentId("example:rejected");
        assertThrows(IllegalArgumentException.class,()->WeaponSlot.fromContent(new WeaponDocument(id,1,1,1,.01,1,1,WeaponDocument.Recovery.none()),behavior));
        assertThrows(IllegalArgumentException.class,()->WeaponSlot.fromContent(new WeaponDocument(id,1,1,1,.05,1,6,WeaponDocument.Recovery.none()),behavior));
        assertThrows(IllegalArgumentException.class,()->WeaponSlot.fromContent(new WeaponDocument(id,1,1,1,.05,1,1,WeaponDocument.Recovery.none()),WeaponSlot.disabled()));
    }
}
