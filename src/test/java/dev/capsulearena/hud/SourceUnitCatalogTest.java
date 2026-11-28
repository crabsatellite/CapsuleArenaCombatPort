package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitCatalogTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    private static SourceCatalogPanel create() {
        var catalog=SourceUnitCatalog.bundled();
        return new SourceCatalogPanel(catalog,catalog.entries().stream().map(e -> new SourceCatalogPanel.Node(e,0)).toList());
    }
    @Test void currentCatalogGraphicsResolveBothLiteralNodeBranchesWithoutReplacingCanvas() {
        var catalog=SourceUnitCatalog.bundled();assertEquals(791,catalog.entries().size());
        assertEquals(9,catalog.library().dialogIds().size());
        var original=SourceUiLibrary.bundled();
        assertEquals(original.dialog("1338"),catalog.library().dialog("1338"));
        for (var e:catalog.entries()) {
            assertNotNull(catalog.library().sprite(e.sprite(0)));assertNotNull(catalog.library().sprite(e.sprite(2)));
            assertEquals(e.nonzeroNodeFlagSprite(),e.sprite(-1));
            if (!e.labelSprite().isEmpty()) assertEquals(122,catalog.library().sprite(e.labelSprite()).frames().getFirst().width());
        }
        assertEquals(5,catalog.entries().stream().filter(e -> !e.missingGlyphs().isEmpty()).count());
        assertThrows(IllegalArgumentException.class,() -> original.withGraphics(new com.google.gson.JsonObject()));
    }
    @Test void twentyOneSlotPaginationCancelsOldPressClearsEmptyTailAndPreservesSelectedIdentity() {
        try (var catalog=create()) {
            assertEquals(38,catalog.pageCount());assertEquals(21,catalog.visibleNodes().size());
            var panel=catalog.panel();var v=SourceUiPanel.fit(1024,768);var w=panel.dialog().widget("UnitIcon0");
            assertTrue(panel.press(v,w.x()+5,w.y()+5));assertEquals("UnitIcon0",panel.pressed());
            assertTrue(catalog.goToPage(1));assertEquals("",panel.release(v,w.x()+5,w.y()+5));
            int selected=catalog.activate("UnitIcon0");assertEquals(catalog.visibleNodes().getFirst().entry().unitId(),selected);
            assertEquals(1,panel.draws().stream().filter(d -> d.widget().startsWith("UnitSelectedIcon")).count());
            assertTrue(catalog.goToPage(37));assertEquals(14,catalog.visibleNodes().size());
            assertEquals(14,panel.draws().stream().filter(d -> d.widget().matches("UnitIcon[0-9]+" )).count());
            assertFalse(panel.draws().stream().anyMatch(d -> d.widget().equals("UnitNameStatic20") || d.widget().equals("UnitIcon20")));
            assertEquals(selected,catalog.selectedUnit());assertFalse(catalog.goToPage(38));assertFalse(catalog.goToPage(-1));
        }
    }
    @Test void nativeTypeOneOnlyGetsExplicitInteractionAndCannotReleaseAcrossScreensOrRebindings() {
        var lib=SourceUnitCatalog.bundled().library();var v=SourceUiPanel.fit(1024,768);
        try (var plain=new SourceUiPanel(lib,"1338");var catalog=create()) {
            var w=plain.dialog().widget("UnitIcon0");double x=w.x()+5,y=w.y()+5;
            assertEquals("",plain.hit(v,x,y));assertEquals("UnitIcon0",catalog.panel().hit(v,x,y));
            catalog.panel().press(v,x,y);catalog.panel().bindSprites("UnitIcon0",List.of());
            assertEquals("",catalog.panel().release(v,x,y));catalog.close();
            assertEquals(0,catalog.activate("UnitIcon0"));assertTrue(catalog.panel().draws().isEmpty());
        }
    }
    @Test void rawNodeFlagSelectsGraphicNotSelectionOverlayAndStatusDoesNotUseMinecraftFont() {
        var source=SourceUnitCatalog.bundled();var first=source.entries().getFirst();
        try (var zero=new SourceCatalogPanel(source,List.of(new SourceCatalogPanel.Node(first,0)));
             var nonzero=new SourceCatalogPanel(source,List.of(new SourceCatalogPanel.Node(first,3)))) {
            assertEquals(0,zero.selectedUnit());assertEquals(0,nonzero.selectedUnit());
            zero.showAdapterStatus(7);assertTrue(zero.panel().draws().stream().anyMatch(d -> d.widget().equals("CollectStatic1")));
            assertFalse(zero.panel().draws().stream().anyMatch(d -> d.widget().equals("UnitSelectedIcon0")));
            zero.activate("UnitIcon0");assertEquals(first.unitId(),zero.selectedUnit());assertEquals(0,nonzero.selectedUnit());
            assertThrows(IllegalArgumentException.class,()->zero.showAdapterStatus(99));
        }
    }
}
