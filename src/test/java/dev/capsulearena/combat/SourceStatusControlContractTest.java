package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceStatusControlContractTest {
    @Test void sourceReloadFaultClearsAmmoAndProgressButNotCapacity() {
        var slot=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,10,20,4,1,1,java.util.Map.of());
        slot.consumeAmmo(); slot.tickReload(.25f);
        assertTrue(slot.getAmmoCurrent()>0);
        slot.clearFromSourceReloadInhibition();
        assertEquals(0,slot.getAmmoCurrent());assertEquals(0,slot.getReloadProgress());assertEquals(4,slot.getAmmoMax());
    }
    @Test void cameraAndGuardShareOnlyTheProvenFeature2Producer() throws Exception {
        var root=Path.of("src/main/java/dev/capsulearena");
        var mouse=Files.readString(root.resolve("client/camera/ArenaMouseInputController.java"));
        assertTrue(mouse.contains("g.getSourceCameraFeatureFlags()"));
        assertTrue(mouse.contains("!g.isSourceGuardInputBlocked()"));
        var entity=Files.readString(root.resolve("entity/UnitEntity.java"));
        assertTrue(entity.contains("originalGuardInputHeld && !isSourceGuardInputBlocked()"));
        var fsm=Files.readString(root.resolve("combat/AttackFSM.java"));
        assertTrue(fsm.contains("pendingGuard = false;"));
        assertTrue(fsm.contains("if (runtimeBridge.reloadInhibited(owner)) weaponSlots[i].clearFromSourceReloadInhibition()"));
    }
}
