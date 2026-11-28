package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCinematicMissileMotionTest {
    @Test void arrivalWordUsesSourceMaximumYAtFullOnePointOneHeightNotCombatHalfHeight(){
        var common=new dev.capsulearena.format.SourceModelCommonBounds.Bounds(-1,-10,-1,1,100,1);
        assertEquals(220,dev.capsulearena.format.SourceModelCommonBounds.wordOffsetY(common,2),1e-12);
        assertEquals(2.2,dev.capsulearena.format.SourceModelCommonBounds.wordOffsetY(common,2)/100,1e-12);
    }
    @Test void terminalSoundRequiresLocalOwnerNotAnInventedVictim(){
        assertTrue(SourceCinematicDeliverySound.admission(true,"sdrs\\0160.zsd"));
        assertFalse(SourceCinematicDeliverySound.admission(false,"sdrs\\0160.zsd"));
        assertFalse(SourceCinematicDeliverySound.admission(true,""));
        var owner=java.util.UUID.randomUUID();var object=java.util.UUID.randomUUID();
        var event=new SourceCinematicDeliverySound.Contact(2,owner,42010,1,"sdrs\\0160.zsd",object,77,100,5,8);
        assertEquals(-1,event.targetId());assertFalse(event.livingMobExtension());assertEquals(object,event.callerUuid());
    }
    private static final SourceCinematicMissileMotion.Vector P=new SourceCinematicMissileMotion.Vector(10,20,30),F=new SourceCinematicMissileMotion.Vector(0,0,1);
    @Test void expiryChecksBeforeMoveAndKeepsLiteralOvershoot(){
        var s=SourceCinematicMissileMotion.launch(P,F,90,100,0,2,2,999,999);
        var a=SourceCinematicMissileMotion.advance(s);assertFalse(a.selfMessage2());assertEquals(10,a.state().remaining());assertEquals(120,a.state().position().z());
        var b=SourceCinematicMissileMotion.advance(a.state());assertFalse(b.selfMessage2());assertEquals(-80,b.state().remaining());assertEquals(210,b.state().position().z());
        var c=SourceCinematicMissileMotion.advance(b.state());assertTrue(c.notifyOwner28());assertTrue(c.selfMessage2());assertEquals(b.state().position(),c.state().position());assertEquals(3,c.state().updates());
        var d=SourceCinematicMissileMotion.advance(c.state());assertFalse(d.notifyOwner28());assertFalse(d.selfMessage2());assertSame(c.state(),d.state());
    }
    @Test void ownerRangeAddsUseSigned16AndTheSelectedRangeTypeNotProjectileSpeed(){
        assertEquals(98,SourceCinematicMissileMotion.launch(P,F,90,100.75f,65535,0,2,-1,999).remaining());
        assertEquals(102,SourceCinematicMissileMotion.launch(P,F,90,100.75f,65535,0,3,-1,3).remaining());
        assertEquals(99.75f,SourceCinematicMissileMotion.launch(P,F,90,100.75f,65535,2,3,999,999).remaining());
        assertEquals(99,SourceCinematicMissileMotion.launch(P,F,90,100.75f,65535,0,1,999,999).remaining());
    }
    @Test void zeroDistanceCanExpireImmediatelyAndZeroSpeedIsNotInventedIntoMotion(){
        var zero=SourceCinematicMissileMotion.launch(P,F,80,0,0,2,2,0,0);assertTrue(SourceCinematicMissileMotion.advance(zero).notifyOwner28());
        var still=SourceCinematicMissileMotion.launch(P,F,0,3,0,2,2,0,0);
        for(int i=0;i<10;i++){var result=SourceCinematicMissileMotion.advance(still);assertFalse(result.selfMessage2());assertEquals(P,result.state().position());still=result.state();}
        assertEquals(3,still.remaining());
    }
}
