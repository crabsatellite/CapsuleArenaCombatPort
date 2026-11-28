package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRespawnHudTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    @Test void sourceElapsedFractionAndOriginalSpriteBind() {
        assertTrue(SourceRespawnHud.draws(false,140,70).isEmpty());
        assertEquals(0, SourceRespawnHud.progress(140,140));
        assertEquals(.5f,SourceRespawnHud.progress(140,70));
        assertEquals(1,SourceRespawnHud.progress(140,0));
        var half = SourceRespawnHud.draws(true,140,70);
        var fill = half.stream().filter(d -> d.widget().equals("RespawnGageIcon0")).findFirst().orElseThrow();
        assertEquals(178,fill.width()); assertEquals(14,fill.height());
        assertEquals(334,fill.x()); assertEquals(581,fill.y());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/source-ui/7956.png"),fill.texture());
        assertEquals(0.556640625f,fill.u0()); assertEquals(0.904296875f,fill.u1());
        assertFalse(half.stream().anyMatch(d -> d.widget().equals("RespawnGageIcon1")));
        assertTrue(SourceRespawnHud.draws(true,140,0).stream().anyMatch(d -> d.widget().equals("RespawnGageIcon1")));
    }
}
