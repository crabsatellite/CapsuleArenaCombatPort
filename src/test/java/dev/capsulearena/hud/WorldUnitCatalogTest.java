package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class WorldUnitCatalogTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    @Test void everyPackagedDefinitionAppearsExactlyOnceIncludingNonCatalogUnits() throws Exception {
        var world=SourceUnitCatalog.world();
        assertEquals(1111,world.entries().size());
        try(var stream=getClass().getResourceAsStream(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/unit-index.json"))) {
            var index=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream)).getAsJsonObject();
            var ids=new HashSet<Integer>(); index.getAsJsonArray("unitIds").forEach(i -> ids.add(i.getAsInt()));
            assertEquals(ids,world.entries().stream().map(SourceUnitCatalog.Entry::unitId).collect(java.util.stream.Collectors.toSet()));
        }
    }
    @Test void allPagesAndLastSlotProduceSourceCanvasDraws() {
        var world=SourceUnitCatalog.world();
        try(var panel=new SourceCatalogPanel(world,world.entries().stream().map(e -> new SourceCatalogPanel.Node(e,1)).toList())) {
            panel.showAdapterStatus(9); assertEquals(53,panel.pageCount());
            for(int page=0;page<panel.pageCount();page++) {
                if(page>0)assertTrue(panel.goToPage(page));
                for(var n:panel.visibleNodes()) assertNotNull(world.library().sprite(n.entry().sprite(1)));
                assertEquals(panel.visibleNodes().size(),panel.panel().draws().stream()
                        .filter(d -> d.widget().matches("UnitIcon[0-9]+")).count());
            }
            assertEquals(19,panel.visibleNodes().size());
            assertEquals(panel.visibleNodes().getLast().entry().unitId(),panel.activate("UnitIcon18"));
        }
    }
}
