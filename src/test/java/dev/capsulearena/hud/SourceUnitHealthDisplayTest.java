package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import dev.capsulearena.hud.SourceUnitHealthDisplay.*;

class SourceUnitHealthDisplayTest {
    private static State state(boolean friendly) {
        return new State(1,true,friendly,false,false,false,false,1,false,false);
    }
    private static View view() {
        return new View(new Point(0,0,0),new Point(1,0,0),new Point(0,1,0),new Point(0,0,1),
                new Point(5,10,3),6,1500,.7853982f,1);
    }
    private static List<Quad> plan(boolean friendly,float hp) {
        return SourceUnitHealthDisplay.compile(state(friendly),hp,100,view());
    }
    @Test void literalAtlasRectsAndLiveWidthCropTogether() {
        var enemy=plan(false,100);var ally=plan(true,100);var half=plan(false,50);
        assertEquals(2,enemy.size());assertEquals("frame",enemy.get(0).part());
        assertEquals(763/1024f,enemy.get(0).v0());assertEquals(804/1024f,ally.get(0).v0());
        assertEquals(852/1024f,enemy.get(1).v0());assertEquals(882/1024f,ally.get(1).v0());
        assertEquals(100/1024f,enemy.get(1).u1());assertEquals(55.5f/1024f,half.get(1).u1());
        double fullWidth=enemy.get(1).corners().get(3).x()-enemy.get(1).corners().get(0).x();
        double halfWidth=half.get(1).corners().get(3).x()-half.get(1).corners().get(0).x();
        assertEquals(fullWidth/2,halfWidth,1e-6);
        assertEquals(enemy.get(1).corners().get(0),half.get(1).corners().get(0));
    }
    @Test void literalPivotsAndCommonMaximumDetermineWorldAnchor() {
        var quads=plan(false,100);double scale=SourceUnitHealthDisplay.displayScale(1500,.7853982f);
        // Model record MAXY is10; no subtraction of a guessed model minimum.
        // 6872DB..6872E5 zero [ebp-80/-7C/-78]; 687379 passes that
        // vector to FRAME. (-15,-8) belongs to the separate initial FILL.
        assertEquals(1.5,quads.get(0).corners().get(0).y(),1e-6);
        assertEquals(.45,quads.get(0).corners().get(0).x(),1e-6);
        assertEquals(.45+44*scale/40,quads.get(1).corners().get(0).x(),1e-6);
        var frameTop=quads.get(0).corners().get(0);var frameBottom=quads.get(0).corners().get(2);
        var fillTop=quads.get(1).corners().get(0);var fillBottom=quads.get(1).corners().get(2);
        assertTrue(fillTop.x()>frameTop.x() && fillBottom.x()<frameBottom.x());
        assertTrue(fillTop.y()<frameTop.y() && fillBottom.y()>frameBottom.y());
        assertEquals(.45,quads.get(1).corners().get(0).z(),1e-6);
        var v=view();var large=new View(v.origin(),v.right(),v.up(),v.forward(),
                new Point(5,20,3),6,1500,v.fovRadians(),1);
        assertEquals(1.5,SourceUnitHealthDisplay.compile(state(false),100,100,large).get(0)
                .corners().get(0).y()-quads.get(0).corners().get(0).y(),1e-6);
    }
    @Test void cameraDepthFovAndClampAreNotFixedScreenPixels() {
        assertEquals(2/1.8f,SourceUnitHealthDisplay.displayScale(1500,.7853982f),1e-6);
        assertEquals(4/1.8f,SourceUnitHealthDisplay.displayScale(1500,2*.7853982f),1e-6);
        assertEquals(1/1.8f,SourceUnitHealthDisplay.displayScale(100,.01f),1e-6);
        assertEquals(4/1.8f,SourceUnitHealthDisplay.displayScale(100000,.7853982f),1e-6);
        assertThrows(IllegalArgumentException.class,()->SourceUnitHealthDisplay.displayScale(100,0));
    }
    @Test void nativeVisibilityDistinguishesAllyEnemyStealthAndSpecialStates() {
        assertTrue(SourceUnitHealthDisplay.visible(state(false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(3,true,true,false,false,false,false,1,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(4,true,false,false,false,false,false,1,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,false,false,true,false,false,0,false,false)));
        assertTrue(SourceUnitHealthDisplay.visible(new State(1,true,true,false,true,false,false,.2f,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,true,true,true,false,false,.2f,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,false,false,false,true,false,1,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,false,false,false,false,true,.1f,false,false)));
        assertTrue(SourceUnitHealthDisplay.visible(new State(1,true,false,false,false,false,true,.11f,false,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,false,false,false,false,true,.11f,true,false)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,true,false,false,false,false,false,1,false,true)));
        assertFalse(SourceUnitHealthDisplay.visible(new State(1,false,true,false,false,false,false,1,false,false)));
    }
    @Test void emptyAndInvalidHealthHaveNoInventedFill() {
        assertTrue(SourceUnitHealthDisplay.compile(state(false),1,0,view()).isEmpty());
        assertTrue(SourceUnitHealthDisplay.compile(state(false),Float.NaN,100,view()).isEmpty());
        var zero=plan(false,0).get(1);assertEquals(zero.u0(),zero.u1());
        assertEquals(zero.corners().get(0),zero.corners().get(3));
        assertEquals(plan(false,100).get(1),plan(false,200).get(1));
    }
    @Test void overlappingDifferentBoundsInvertOriginOrderButUseAnchoredQueueDepth() {
        var right=new Point(1,0,0);var up=new Point(0,.8,.6);var forward=new Point(0,-.6,.8);
        var high=new View(new Point(0,0,30),right,up,forward,new Point(5,100,3),6,960,.7853982f,1);
        var low=new View(new Point(0,0,25),right,up,forward,new Point(5,10,3),6,800,.7853982f,1);
        assertTrue(high.depthRaw()>low.depthRaw());
        assertEquals(618,SourceUnitHealthDisplay.frameDepth(high),.001);
        assertEquals(782,SourceUnitHealthDisplay.frameDepth(low),.001);
        assertTrue(SourceUnitHealthDisplay.frameDepth(high)<SourceUnitHealthDisplay.frameDepth(low));
    }
}
