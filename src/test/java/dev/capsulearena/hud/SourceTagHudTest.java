package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import dev.capsulearena.battle.SourceTagView;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceTagHudTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    private static SourceTagView view(int charges,boolean admission,boolean deck){
        var id=UUID.randomUUID();return new SourceTagView(id,id,id,0,1,0,charges,admission,0,true,270001,deck,List.of(
            new SourceTagView.Bank(10001,500,1001),new SourceTagView.Bank(10005,1001,1001),
            new SourceTagView.Bank(10001,0,1001),new SourceTagView.Bank(10001,1001,1001)));
    }
    @Test void nativeDeckStatesNeverUseBoostHpOrRemainingChargesAsReadiness(){
        var v=view(0,false,true);assertEquals(0,SourceTagHud.state(v,0));assertEquals(1,SourceTagHud.state(v,1));assertEquals(2,SourceTagHud.state(v,2));
        assertEquals(1,SourceTagHud.state(view(3,false,false),0));
        assertFalse(v.selectable(1));assertEquals(50,SourceTagHud.hpWidth(v.banks().get(0)));
        assertEquals(0,SourceTagHud.hpWidth(v.banks().get(2)));assertEquals(101,SourceTagHud.hpWidth(v.banks().get(3)));
        assertEquals(0,SourceTagHud.hpWidth(new SourceTagView.Bank(10001,1,1001)));
    }
    @Test void realSourcePortraitDomainAndNegativeUvHaveNoCatalogOrGenericFallback(){
        var h=SourceTagHud.bundled();assertEquals(1072,h.units().size());assertFalse(h.units().contains("10000"));
        var d=h.draws(view(3,true,true),true);assertEquals(17,d.size());
        var p=d.stream().filter(x->x.widget().equals("tag-bank-0-portrait")).findFirst().orElseThrow();
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/tag-ui/3352.png"),p.texture());assertEquals(-1f/128,p.v0());assertEquals(92,p.width());assertEquals(92,p.height());
        var inactive=d.stream().filter(x->x.widget().equals("tag-bank-1-portrait")).findFirst().orElseThrow();assertEquals(0xB4646464,inactive.argb());
        var dead=d.stream().filter(x->x.widget().equals("tag-bank-2-portrait")).findFirst().orElseThrow();assertEquals(0xB40A0A0A,dead.argb());
        assertTrue(h.draws(view(3,true,true),false).isEmpty());
    }
    @Test void literalStaggerAndShipDimStateStayInsideDynamicThreeAspectViewports(){
        var draws=SourceTagHud.bundled().draws(view(3,true,true),true);
        var a=draws.stream().filter(x->x.widget().equals("tag-bank-0-portrait")).findFirst().orElseThrow();
        var b=draws.stream().filter(x->x.widget().equals("tag-bank-1-portrait")).findFirst().orElseThrow();assertEquals(83,b.x()-a.x());assertEquals(49,b.y()-a.y());
        assertEquals(0xB40A0A0A,draws.stream().filter(x->x.widget().equals("tag-ship-picture")).findFirst().orElseThrow().argb());
        for(double[] arrangement:List.of(new double[]{1280,720,2},new double[]{1280,960,3},new double[]{1600,720,3})){
            var v=SourceUiPanel.fit(arrangement[0]/arrangement[2],arrangement[1]/arrangement[2]);
            for(var d:draws){assertTrue(v.contains(v.x()+d.x()*v.scale(),v.y()+d.y()*v.scale()));assertTrue(v.contains(v.x()+(d.x()+d.width())*v.scale(),v.y()+(d.y()+d.height())*v.scale()));}
        }
    }
}
