package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceHitWordTest {
    @Test void shieldCrashIsAnAcceptedPositiveToZeroCapacityEventNotAGuardStun(){
        assertTrue(SourceHitWord.shieldCrashTransition(1,0,true));
        assertFalse(SourceHitWord.shieldCrashTransition(0,0,true));
        assertFalse(SourceHitWord.shieldCrashTransition(1,1,true));
        assertFalse(SourceHitWord.shieldCrashTransition(1,0,false));
        assertEquals(110008,SourceHitWord.select(0,false,false,true,1,1));
    }
    @Test void explicitCallbackScaleBypassesDistanceFovAndCinematicRosterIsExclusive(){
        assertEquals(1.5f,SourceHitWord.scaleWithOverride(100000,100000,.5f,false,1.5f));
        assertEquals(.45f,SourceHitWord.scaleWithOverride(100000,100000,.5f,true,1.5f),1e-6);
        assertEquals(SourceHitWord.scale(1500,1000,.7853982f,false),SourceHitWord.scaleWithOverride(1500,1000,.7853982f,false,0));
        var roster=java.util.Set.of(1,2);assertTrue(SourceHitWord.cinematicEligible(roster,1,2));
        assertFalse(SourceHitWord.cinematicEligible(roster,3,2));assertFalse(SourceHitWord.cinematicEligible(roster,1,3));
    }
    @Test void directMapAndRushWordsRequireLiteralTargetStatusOne(){
        for(int state=-1;state<=7;state++)assertEquals(state==1,SourceHitWord.statusOneDirectWordAllowed(state));
    }
    @Test void ordinaryWordsRequireNormalStatusOrAnOwnedCinematicVictim(){
        for (var status : SourceUnitHurtState.values()) {
            assertEquals(status == SourceUnitHurtState.NORMAL,
                    SourceHitWord.ordinaryContactWordAllowed(status, false), status.name());
            assertEquals(status == SourceUnitHurtState.NORMAL || status == SourceUnitHurtState.SPECIAL_HURT,
                    SourceHitWord.ordinaryContactWordAllowed(status, true), status.name());
        }
    }
    @Test void ordinaryPacketAndWordBothConsumeTheNativeSampleInsteadOfConstantOne(){
        var low=SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(0,100,100,1100,41);
        assertEquals(990,low.packetDamageAfter());assertEquals(110001,SourceHitWord.select(0,false,false,false,low.appliedScalar(),1));
        var high=SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(0,100,100,1100,32694);
        assertEquals(1264,high.packetDamageAfter());assertEquals(110002,SourceHitWord.select(0,false,false,false,high.appliedScalar(),1));
    }
    @Test void sourceWorldOffsetsReflectXAndUseTheSharedSpatialScale(){
        assertEquals(new SourceHitWord.Offset(-1,2,0),SourceHitWord.minecraftOffset(40,80));
        assertEquals(new SourceHitWord.Offset(.25,-.5,0),SourceHitWord.minecraftOffset(-10,-20));
    }
    @Test void threeSubstepHistoryRetainsTheExactCriticalPulseBoundary(){
        var motion=new SourceHitWord.Motion(2,1);var history=new SourceHitWord.FrameHistory(motion);
        history.advance(-10,40);history.advance(0,0);history.advance(0,0);
        assertEquals(6,history.sample(0).sourceUpdates());assertEquals(1f,history.sample(0).scale());
        assertEquals(7,history.sample(1f/3).sourceUpdates());assertEquals(1.8f,history.sample(1f/3).scale());
        assertEquals(1.8f,history.sample(2f/3).scale());assertEquals(1.8f,history.sample(1).scale());
        assertNotEquals(1f+(1.8f-1f)/3,history.sample(1f/3).scale(),1e-5);
    }
    @Test void terminalTickStillContainsItsLastAliveSourceSubsteps(){
        var history=new SourceHitWord.FrameHistory(new SourceHitWord.Motion(2,1));
        while(!history.terminal())history.advance(0,0);
        assertTrue(history.sample(0).alive());assertFalse(history.sample(1).alive());
        assertEquals(0f,history.sample(1).alpha());
        assertThrows(IllegalArgumentException.class,()->history.sample(Float.NaN));
    }
    @Test void corpusUsesFourOriginalAtlasesAndFullGeometryNotPixelWidths(){
        assertEquals(16,SourceHitWordRegistry.profiles().size());
        var p=SourceHitWordRegistry.get(110001);assertEquals(34f,p.widthRaw());assertEquals(61,p.widthPixels());
        assertEquals((ContentIdentity.namespace()+":textures/"+ContentIdentity.root()+"/hud/3038.png"),SourceHitWordRegistry.get(110007).texture());
        assertEquals(4,SourceHitWordRegistry.profiles().stream().map(SourceHitWordRegistry.Profile::texture).distinct().count());
    }
    @Test void selectorPreservesNativePriorityAndWeakIds(){
        assertEquals(110006,SourceHitWord.select(3,true,true,true,2,.5f));
        assertEquals(110015,SourceHitWord.select(3,false,true,true,2,.5f));
        assertEquals(110016,SourceHitWord.select(0,false,false,true,1,.5f));
        assertEquals(110005,SourceHitWord.select(3,false,false,false,1,.5f));
        assertEquals(110001,SourceHitWord.select(0,false,false,false,1,1));
        assertEquals(110002,SourceHitWord.select(0,false,false,false,1.01f,1));
        assertEquals(110014,SourceHitWord.select(2,false,false,false,1,.5f));
    }
    @Test void cameraScaleUsesWorldDistanceFovAndScopedBranch(){
        assertEquals(2f,SourceHitWord.scale(1500,1000,.7853982f,false),1e-6);
        assertEquals(.6f,SourceHitWord.scale(1500,1000,.7853982f,true),1e-6);
        assertEquals(4f,SourceHitWord.scale(1500,1000,1.5707964f,false),1e-6);
        assertEquals(10f,SourceHitWord.scale(1500,100000,.7853982f,false));
    }
    @Test void bounceAddsOffsetsOnceAndUsesClampedSourcePolynomial(){
        var m=new SourceHitWord.Motion(0,1);m.update(4,-3);assertEquals(4,m.xRaw());assertEquals(-3,m.yRaw());
        m.update(999,999);assertEquals(4,m.xRaw());assertEquals(-2.61f,m.yRaw(),1e-5);
        for(int i=0;i<18;i++)m.update(0,0);float peak=m.yRaw();
        m.update(0,0);assertTrue(m.alpha()<1);assertEquals(peak,m.yRaw());
        for(int i=0;i<100;i++)m.update(0,0);assertFalse(m.alive());
    }
    @Test void criticalPulseWaitsThenScalesAndEndsWithoutAnInventedTtl(){
        var m=new SourceHitWord.Motion(2,1);m.update(-10,40);
        for(int i=0;i<5;i++)m.update(0,0);assertEquals(1,m.scale());
        m.update(0,0);assertEquals(1.8f,m.scale());
        for(int i=0;i<100;i++)m.update(0,0);assertFalse(m.alive());
    }
}
