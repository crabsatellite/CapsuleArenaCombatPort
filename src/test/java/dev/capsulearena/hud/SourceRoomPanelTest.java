package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;
import dev.capsulearena.battle.SourceRoomView;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceRoomPanelTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    private final UUID host=UUID.randomUUID(),guest=UUID.randomUUID();
    private SourceRoomView snapshot(int phase,boolean ready) {
        return new SourceRoomView(UUID.randomUUID(),2,host,1,phase,1,0,
                List.of(new SourceRoomView.Seat(host,10001,1,false),new SourceRoomView.Seat(guest,10005,2,ready)));
    }
    private static boolean draws(SourceUiPanel p,String name) {return p.draws().stream().anyMatch(d -> d.widget().equals(name));}
    @Test void overlappingButtonsAreBoundToAuthorityAndPhase() {
        try(var owner=SourceRoomPanel.lobby(snapshot(0,false),host);var unready=SourceRoomPanel.lobby(snapshot(0,false),guest);
            var ready=SourceRoomPanel.lobby(snapshot(0,true),guest);var result=SourceRoomPanel.lobby(snapshot(3,true),host)) {
            assertTrue(draws(owner,"StartBtn"));assertFalse(draws(owner,"ReadyBtn"));assertFalse(draws(owner,"CancelBtn"));
            assertTrue(draws(unready,"ReadyBtn"));assertFalse(draws(unready,"StartBtn"));assertFalse(draws(unready,"CancelBtn"));
            assertTrue(draws(ready,"CancelBtn"));assertFalse(draws(ready,"ReadyBtn"));
            assertTrue(draws(result,"StartBtn"));assertFalse(draws(result,"UnitChangeBtn"));
            assertTrue(result.draws().stream().anyMatch(d -> d.texture().contains("winner-1.png")));
        }
    }
    @Test void disabledUnportedControlsAndSourceCatalogIdentityAreExplicit() {
        try(var p=SourceRoomPanel.lobby(snapshot(0,false),host)) {
            assertFalse(draws(p,"QuestBtn"));assertFalse(draws(p,"ItemChangeBtn"));assertFalse(draws(p,"BattleItem3DRender"));
            var e=SourceUnitCatalog.bundled().entry(10001);var frame=SourceUnitCatalog.bundled().library().sprite(e.sprite(1)).frames().getFirst();
            var texture=SourceUnitCatalog.bundled().library().texture(frame.texturePath()).resource();
            assertTrue(p.draws().stream().anyMatch(d -> d.widget().equals("UnitRanderBackIcon") && d.texture().equals(texture)));
            var portrait=p.draws().stream().filter(d -> d.widget().equals("UnitRanderBackIcon")).findFirst().orElseThrow();
            var widget=p.dialog().widget("UnitRanderBackIcon");var root=p.dialog().root();
            assertTrue(portrait.width()<=widget.width() && portrait.height()<=widget.height());
            assertTrue(portrait.x()>=root.x()+widget.x() && portrait.y()>=root.y()+widget.y());
            assertTrue(portrait.y()+portrait.height()<=root.y()+widget.y()+widget.height());
            assertEquals(frame.u0(),portrait.u0());assertEquals(frame.u1(),portrait.u1());
        }
    }
    @Test void setupHasExplicitAuthenticatedPublicModesAndNoFakeMap() {
        try(var p=SourceRoomPanel.setup(3,2,2,true)) {
            assertTrue(p.draws().stream().anyMatch(d -> d.texture().contains("join-3.png")));
            assertTrue(p.draws().stream().anyMatch(d -> d.texture().contains("team-2.png")));
            assertFalse(draws(p,"MiniMapIcon"));assertFalse(draws(p,"PasswordIcon"));assertFalse(draws(p,"LeagueMapStatic"));
        }
        try(var p=SourceRoomPanel.setup(9,1,0,false)) {
            assertTrue(p.draws().stream().anyMatch(d -> d.texture().contains("new-9.png")));
        }
    }
    @Test void periodicRoomRefreshRetainsCanvasButRealRevisionOrPhaseDoesNot() {
        var first=snapshot(3,true);
        var refresh=new SourceRoomView(first.room(),first.revision(),first.host(),first.mode(),3,1,9,first.seats());
        assertTrue(first.sameCanvas(refresh)); // status9 result notification -> periodic0
        assertFalse(first.sameCanvas(new SourceRoomView(first.room(),first.revision()+1,first.host(),1,3,1,0,first.seats())));
        assertFalse(first.sameCanvas(new SourceRoomView(first.room(),first.revision(),first.host(),1,0,1,0,first.seats())));
        assertFalse(first.sameCanvas(new SourceRoomView(first.room(),first.revision(),first.host(),9,3,1,0,first.seats())));
        assertFalse(first.sameCanvas(new SourceRoomView(first.room(),first.revision(),first.host(),1,3,2,0,first.seats())));
        var lobby=snapshot(0,false);
        assertFalse(lobby.sameCanvas(new SourceRoomView(lobby.room(),lobby.revision(),lobby.host(),1,0,1,2,lobby.seats())));
    }
    @Test void personalResultUsesViewerRankInsteadOfRedTeamWinner() {
        var s=new SourceRoomView(UUID.randomUUID(),3,host,1,3,0,0,List.of(
                new SourceRoomView.Seat(host,10001,0,false,List.of(10001),0,3,1,0,1),
                new SourceRoomView.Seat(guest,10001,0,true,List.of(10001),0,0,0,1,2)),1);
        try(var owner=SourceRoomPanel.lobby(s,host);var opponent=SourceRoomPanel.lobby(s,guest)) {
            assertTrue(owner.draws().stream().anyMatch(d->d.texture().contains("personal-rank-1.png")));
            assertTrue(opponent.draws().stream().anyMatch(d->d.texture().contains("personal-rank-2.png")));
            assertFalse(owner.draws().stream().anyMatch(d->d.texture().contains("winner-0.png")));
        }
        assertFalse(s.sameCanvas(new SourceRoomView(s.room(),s.revision(),host,1,3,0,0,s.seats(),2)));
    }
}
