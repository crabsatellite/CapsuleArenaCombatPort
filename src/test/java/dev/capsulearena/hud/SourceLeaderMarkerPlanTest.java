package dev.capsulearena.hud;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import dev.capsulearena.hud.SourceLeaderMarkerPlan.*;
class SourceLeaderMarkerPlanTest {
    private static State state(boolean friendly,float ec){return new State(true,1,friendly,false,false,false,false,1,false,false,ec);}
    @Test void literalZeroPivotTwoUnscaledSizesAndNativeOffsets(){
        var q=SourceLeaderMarkerPlan.bundled().quads(state(true,1),new Point(10,20,30),new Point(1,0,0),new Point(0,1,0),new Point(0,0,1),new Point(20,30,10),6);
        assertEquals(2,q.size());assertEquals("lower",q.getFirst().id());
        var a=q.getFirst();var p=a.corners().getFirst();
        assertEquals(11.8,p.x(),1e-8);assertEquals(25.75,p.y(),1e-8);assertEquals(31.5,p.z(),1e-8);
        assertEquals(164*.7/40,a.corners().get(3).x()-p.x(),1e-6);
        assertEquals(-70*.7/40,a.corners().get(1).y()-p.y(),1e-6);
        assertEquals(7,q.get(1).corners().getFirst().x(),1e-8);assertEquals(35.75,q.get(1).corners().getFirst().y(),1e-8);
        assertEquals(0xFFFFFFFF,a.argb());
    }
    @Test void relationUvsAndModelEcDoNotUseHurtStealthAlpha(){
        var h=SourceLeaderMarkerPlan.bundled();var origin=new Point(0,0,0);var size=new Point(20,30,10);
        var a=h.quads(state(true,.5f),origin,new Point(1,0,0),new Point(0,1,0),new Point(0,0,1),size,6);
        var b=h.quads(state(false,.5f),origin,new Point(1,0,0),new Point(0,1,0),new Point(0,0,1),size,10.2f);
        assertNotEquals(a.getFirst().u0(),b.getFirst().u0());assertEquals(127,a.getFirst().argb()>>>24);
        assertEquals(a.getFirst().corners().get(3).x()-a.getFirst().corners().getFirst().x(),b.getFirst().corners().get(3).x()-b.getFirst().corners().getFirst().x(),1e-8);
    }
    @Test void sourceVisibilityOwnerVersusObserverAndSpecialNotGenericStealth(){
        assertFalse(SourceLeaderMarkerPlan.visible(new State(true,3,true,false,false,false,false,1,false,false,1)));
        assertFalse(SourceLeaderMarkerPlan.visible(new State(true,4,true,false,false,false,false,1,false,false,1)));
        assertTrue(SourceLeaderMarkerPlan.visible(new State(true,1,true,false,true,true,true,0,true,true,1)));
        assertFalse(SourceLeaderMarkerPlan.visible(new State(true,1,true,true,true,false,false,1,false,false,1)));
        assertFalse(SourceLeaderMarkerPlan.visible(new State(true,1,false,false,false,false,true,.1f,false,false,1)));
        assertTrue(SourceLeaderMarkerPlan.visible(new State(true,1,false,false,false,false,true,.10001f,false,false,1)));
        assertFalse(SourceLeaderMarkerPlan.visible(new State(true,1,false,false,false,false,true,1,true,false,1)));
    }
}
