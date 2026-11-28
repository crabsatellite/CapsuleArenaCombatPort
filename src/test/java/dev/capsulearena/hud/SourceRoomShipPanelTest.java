package dev.capsulearena.hud;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceRoomShipPanelTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    @Test void all27NativePicturesAreIndependentlySelectableAcrossTwoPages() {
        var p=new SourceRoomShipPanel();assertEquals(270001,p.activate("UnitIcon0"));assertEquals(270021,p.activate("UnitIcon20"));
        assertTrue(p.panel().draws().stream().anyMatch(d->d.texture().endsWith("tag-ui/7140.png")));
        assertEquals(0,p.activate("PageRightBtn"));assertEquals(1,p.page());assertEquals(270022,p.activate("UnitIcon0"));
        assertEquals(270027,p.activate("UnitIcon5"));assertEquals(0,p.activate("UnitIcon6"));assertEquals(0,p.activate("PageRightBtn"));
        p.activate("PageLeftBtn");assertEquals(0,p.page());assertEquals(270001,p.activate("UnitIcon0"));
    }
}
