package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceFormPresentationCommandTest {
    private static SourceFormPresentationCommand command(long sequence, String source, boolean bank) {
        return SourceFormPresentationCommand.create(sequence,123,
                SourceTransformActionTimeline.get(source,bank),2.44f,1,7,3,false);
    }
    @Test void allExactProfilesRoundtripWithoutGuessingBodyOrAni() {
        assertEquals(624,SourceTransformActionTimeline.profiles().size());
        for(var profile:SourceTransformActionTimeline.profiles().values()) {
            var c=SourceFormPresentationCommand.create(8,100,profile,1.64f,2,5,9,true);
            assertEquals(c,SourceFormPresentationCommand.decode(c.encode()));
            assertEquals(profile,c.envelope().profile());
            assertEquals(profile.commitBeforeAnimation()?profile.target():profile.source(),c.envelope().body());
        }
    }
    @Test void manualEndBeforeFirstDrawStillOwnsZeroIntermediateAndLiteralTerminal() {
        var c=command(1,"10066",false);var p=new SourceAutoFormPresentation();p.receive(c.envelope());
        p.serverReleased();p.beforeDraw();assertEquals(0,p.draw(100).frame());
        assertTrue(p.draw(100+1.0/3).frame()>0);
        assertTrue(p.sample().frame()<5);
        assertEquals(5,p.draw(102).frame());assertTrue(p.sample().terminal());
        p.beforeDraw();assertNull(p.envelope());p.receive(c.envelope());assertNull(p.envelope());
    }
    @Test void automaticAndManualCommandsShareOneOrderedModelWriter() {
        var p=new SourceAutoFormPresentation();p.receive(command(3,"10066",false).envelope());
        p.draw(100);p.receive(command(4,"10021",false).envelope());
        assertEquals(0,p.draw(101).frame());assertEquals(4,p.sample().notification());
        p.receive(command(3,"10066",false).envelope());assertEquals("10043",p.envelope().body());
    }
    @Test void initialStateSnapshotIsNotANewModelStart() {
        var p=new SourceAutoFormPresentation();p.baselineNotification(8);p.receive(command(8,"10066",false).envelope());
        assertNull(p.envelope());p.receive(command(9,"10066",false).envelope());assertEquals(0,p.draw(3000).frame());
    }
    @Test void newAttackOrItemPreemptsButTheAutomaticTriggeringAttackDoesNot() {
        var c=command(1,"10066",false);
        assertFalse(c.replacedBy(7,3,true));assertTrue(c.replacedBy(8,3,true));assertTrue(c.replacedBy(7,4,false));
        assertFalse(c.replacedBy(8,3,false),"return to idle does not claim a replacement attack");
        var auto=SourceFormPresentationCommand.create(2,123,c.envelope().profile(),2.44f,1,7,3,true);
        assertFalse(auto.replacedBy(8,3,false),"automatic triggering attack release is not a manual admission");
    }
    @Test void substitutedBodyAniAndUnknownBankAreRefused() {
        var c=command(1,"10066",false);
        assertThrows(IllegalArgumentException.class,()->new SourceFormPresentationCommand(1,1,123,
                c.source(),c.target(),c.carrier(),c.action(),"0209",c.animation(),c.initialRate(),1,7,3,false));
        assertThrows(IllegalArgumentException.class,()->new SourceFormPresentationCommand(1,1,123,
                c.source(),c.target(),c.carrier(),"change_ms",c.model(),c.animation(),c.initialRate(),1,7,3,false));
        assertNull(SourceFormPresentationCommand.decode(""));
    }
    @Test void completedCulledCommandCannotReplayWhenTheCameraReturns() {
        var p=new SourceAutoFormPresentation();var c=command(1,"10066",false);
        p.receive(c.envelope(),100);p.serverReleased();p.beforeDraw(500,false);
        assertNull(p.envelope());p.receive(c.envelope(),501);assertNull(p.envelope());
        p.receive(command(2,"10066",false).envelope(),600);p.draw(600);
        p.serverReleased();
        p.beforeDraw(900,false);assertNull(p.envelope(),"partially seen old animation must not flash its old body after culling");
    }
    @Test void continuousWorldRenderingRetainsTerminalEvenAcrossAnActualFrameStall() {
        var p=new SourceAutoFormPresentation();p.receive(command(1,"10066",false).envelope(),100);
        p.serverReleased();p.beforeDraw(500,true);assertEquals(0,p.draw(500).frame());
        p.beforeDraw(900,true);assertNotNull(p.envelope());assertEquals(5,p.draw(900).frame());
        p.beforeDraw(901,true);assertNull(p.envelope());
    }
    @Test void nonWorldPreviewCannotStartAdvanceOrConsumeTheCommand() {
        var p=new SourceAutoFormPresentation();p.receive(command(1,"10066",false).envelope(),100);p.serverReleased();
        assertEquals(0,p.nonWorldSample().frame());assertNull(p.sample());
        assertEquals(0,p.draw(500).frame(),"preview did not latch a world epoch");
        assertEquals(p.sample(),p.nonWorldSample());assertFalse(p.nonWorldSample().terminal());
        p.beforeDraw(900,true);assertNotNull(p.envelope(),"non-world preview did not claim terminal");
        assertTrue(p.draw(900).terminal());p.beforeDraw();assertNull(p.envelope());
    }
}
