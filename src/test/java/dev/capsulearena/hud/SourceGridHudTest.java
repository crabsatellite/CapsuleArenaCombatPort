package dev.capsulearena.hud;
import dev.capsulearena.battle.SourceGridView;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class SourceGridHudTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    private static SourceGridView view(boolean dead,int active){var id=UUID.randomUUID();return new SourceGridView(id,id,id,1,1,active,4,false,dead,1,3,0,270001,List.of(
            new SourceGridView.Bank(10001,0,1001),new SourceGridView.Bank(10005,1001,1001),
            new SourceGridView.Bank(10001,500,1001),new SourceGridView.Bank(10001,1001,1001)));}
    @Test void nativeDeadBranchDoesNotBorrowTagShipCooldownOrHpTints(){
        var h=SourceGridHud.bundled();var v=view(true,1);
        assertEquals(0,SourceGridHud.state(v,0));assertEquals(2,SourceGridHud.state(v,1));
        var draws=h.draws(v);assertEquals(14,draws.size());
        assertFalse(draws.stream().anyMatch(d->d.widget().contains("ship")));
        assertFalse(draws.stream().anyMatch(d->d.widget().equals("grid-bank-1-hp-fill")));
        assertEquals(0xB40A0A0A,draws.stream().filter(d->d.widget().equals("grid-bank-1-portrait")).findFirst().orElseThrow().argb());
        assertEquals(0xFFFFFFFF,draws.stream().filter(d->d.widget().equals("grid-bank-0-portrait")).findFirst().orElseThrow().argb());
        assertEquals(50,draws.stream().filter(d->d.widget().equals("grid-bank-2-hp-fill")).findFirst().orElseThrow().width());
        assertTrue(h.draws(view(false,1)).isEmpty());assertTrue(h.draws(null).isEmpty());
    }
    @Test void logicalCanvasFitsWithoutPhysicalPixelAssumptions(){
        for(var size:new double[][]{{640,360},{426.666,320},{533.333,240}}){
            var fit=SourceUiPanel.fit(size[0],size[1]);
            for(var d:SourceGridHud.bundled().draws(view(true,0))){
                assertTrue(fit.x()+d.x()*fit.scale()>=0);assertTrue(fit.y()+d.y()*fit.scale()>=0);
                assertTrue(fit.x()+(d.x()+d.width())*fit.scale()<=size[0]);assertTrue(fit.y()+(d.y()+d.height())*fit.scale()<=size[1]);
            }
        }
    }
}
