package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceAutoFormPresentationTest {
    private static SourceAutoFormPresentation.Envelope entry(int n){return new SourceAutoFormPresentation.Envelope(n,100,
            SourceTransformActionTimeline.get("17017",false),3.28f);}
    @Test void coalescedStartAndAdvancedServerSnapshotsCannotEraseFirstFrame(){
        var p=new SourceAutoFormPresentation();p.receive(entry(1));p.receive(entry(1));
        var start=p.draw(1200.75);assertEquals(0,start.sourceUpdates());assertEquals(0,start.frame());assertEquals("17018",start.body());
        var next=p.draw(1200.75+1.0/3);assertEquals(1,next.sourceUpdates(),1e-9);assertEquals(1.64f,next.frame(),1e-5);
        assertEquals(next,p.draw(1200.5),"partial rollover cannot rewind local model");
    }
    @Test void serverEndBeforeAnyRenderRetainsExactAniAndRequiresRealTerminalDraw(){
        var p=new SourceAutoFormPresentation();p.receive(entry(1));p.serverReleased();p.beforeDraw();assertNotNull(p.envelope());
        assertEquals(0,p.draw(9000).frame());p.beforeDraw();assertNotNull(p.envelope());
        var end=p.draw(9002);assertTrue(end.terminal());assertEquals(5,end.frame());p.beforeDraw();assertNull(p.envelope());
        p.receive(entry(1));assertNull(p.envelope(),"same event id cannot replay after completion");
    }
    @Test void returnKeepsTheSourceBodyUntilItsOwnClipFinishesThenReleasesWithoutServerMutation(){
        var p=new SourceAutoFormPresentation();var profile=SourceTransformActionTimeline.get("17018",true);
        p.receive(new SourceAutoFormPresentation.Envelope(2,200,profile,3.28f));p.serverReleased();
        assertEquals("17018",p.draw(45).body());assertEquals("change_ms",p.sample().action());
        assertEquals(5,p.draw(47).frame());p.beforeDraw();assertNull(p.envelope());
        p.receive(entry(1));assertNull(p.envelope(),"older packet must not replace newer return");
    }
    @Test void allCurrentType1DirectedClocksKeepLiteralProfileRateAndTerminal(){
        for(var form:SourceType1SkillState.forms()){
            var pair=SourceFormDeployment.constructorForm(form.unitId());
            var first=SourceTransformActionTimeline.get(pair,false);assertNotNull(first);
            var second=SourceTransformActionTimeline.get(first.target(),true);assertNotNull(second);
            for(var profile:new SourceTransformActionTimeline.Profile[]{first,second})for(float rate:new float[]{.5f,1,3.28f}){
                var p=new SourceAutoFormPresentation();p.receive(new SourceAutoFormPresentation.Envelope(1,0,profile,rate));
                assertEquals(0,p.draw(1000).frame());
                int terminal=profile.plan(rate).terminalSourceUpdate();
                for(int update=1;update<=terminal;update++){
                    var sample=p.draw(1000+update/3.0);
                    assertEquals(SourceTransformActionTimeline.frameAtSourceUpdates(profile,rate,update),sample.frame(),1e-3,form.unitId());
                    assertEquals(profile.commitBeforeAnimation()?profile.target():profile.source(),sample.body());
                }
            }
        }
    }
    @Test void cancelDoesNotReplayAndNewerNotificationStartsItsOwnModelClock(){
        var p=new SourceAutoFormPresentation();p.receive(entry(1));p.draw(10);p.cancel();p.receive(entry(1));assertNull(p.envelope());
        p.receive(entry(2));assertEquals(0,p.draw(10000).frame());
        assertThrows(IllegalArgumentException.class,()->p.draw(Double.NaN));
    }
    @Test void lateJoinSnapshotDoesNotBecomeANewAutomaticCommand(){
        var p=new SourceAutoFormPresentation();p.baselineNotification(8);p.receive(entry(8));assertNull(p.envelope());
        p.receive(entry(7));assertNull(p.envelope());p.receive(entry(9));assertEquals(0,p.draw(123).frame());
    }
}
