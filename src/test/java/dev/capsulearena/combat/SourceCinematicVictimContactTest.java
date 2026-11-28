package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCinematicVictimContactTest {
    private static SourceCinematicVictimContact.Decision decision(int spawn,boolean protectedAttack,int status,int captor,int sender,int move){
        return SourceCinematicVictimContact.decide(new SourceCinematicVictimContact.Input(spawn,protectedAttack,status,captor,sender,move));
    }
    @Test void capturedSameAttackerQueuesSeparateControllersAndControlZeroHurtWithoutHpOrStun(){
        var plan=decision(2,false,4,20,20,1);
        assertEquals("native-captured0C-HurtInit-control0",plan.disposition());
        assertTrue(plan.queueVerticalWait());assertTrue(plan.queueAttackReady());assertTrue(plan.enterMovementHurt());
        assertEquals("hurt_special",plan.action());assertEquals(0,plan.retainSameControl());
        assertEquals(1,plan.initialRate());assertEquals(.1f,plan.blendSeconds());
        assertEquals(0,plan.hpDelta());assertEquals(0,plan.stunDelta());
        var receipt=new com.google.gson.Gson().toJsonTree(plan).getAsJsonObject();
        assertEquals(0,receipt.get("hpDelta").getAsInt());
        assertEquals("hurt_special",receipt.get("action").getAsString());
        assertEquals(0,receipt.get("retainSameControl").getAsInt());
    }
    @Test void noSpawnActiveSpecialAndWrongCaptorCannotBorrowAnotherSession(){
        assertEquals("source-EC4-zero",decision(0,false,4,20,20,1).disposition());
        assertEquals("source-Attack9B0-protected",decision(2,true,4,20,20,1).disposition());
        assertEquals("source-other-captor",decision(2,false,4,30,20,1).disposition());
        assertEquals("source-other-captor",decision(2,false,4,-1,20,1).disposition());
        for(int status:List.of(0,2,3,6,7))assertFalse(decision(2,false,status,20,20,1).enterMovementHurt());
        assertEquals("source-normal-victim-branch-open",decision(2,false,1,20,20,1).disposition());
    }
    @Test void existingNativeDownOwnersStillResetControllersButDoNotReenterMovementHurt(){
        for(int state:List.of(12,13)){
            var plan=decision(2,false,4,20,20,state);
            assertTrue(plan.queueAttackReady());assertTrue(plan.queueVerticalWait());
            assertFalse(plan.enterMovementHurt());assertEquals("",plan.action());
        }
    }
    private static SourceActionTiming.Plan plan(){
        return SourceActionTiming.resolveSampled(new SourceActionTiming.Profile(
                "0209","hurt_special","3159",List.of()),11,1);
    }
    @Test void identicalAniOnNewContactReentersAndOnlyExactRedeliveryIsSuppressed(){
        var cursor=new SourceCinematicVictimContact.Cursor();var owner=UUID.randomUUID();var victim=UUID.randomUUID();
        var first=new SourceCinematicVictimContact.Key(owner,7,-1000000,victim,100);
        assertTrue(cursor.admit(first,plan()));
        assertEquals(0,cursor.sample(100,0).frame());assertEquals(5,cursor.sample(110,0).frame());
        assertFalse(cursor.admit(first,plan()));assertEquals(5,cursor.sample(108,0).frame());
        var second=new SourceCinematicVictimContact.Key(owner,7,-1000001,victim,124);
        assertTrue(cursor.admit(second,plan()));assertEquals(2,cursor.generation());
        assertEquals(0,cursor.sample(124,0).frame());assertEquals(.75f,cursor.sample(124,.5f).frame(),1e-6);
        assertFalse(cursor.admit(new SourceCinematicVictimContact.Key(owner,7,-999999,victim,123),plan()));
    }
    @Test void specialHurtTerminalHoldsAndAnewEpochDoesNotInheritTheOldFrame(){
        var cursor=new SourceCinematicVictimContact.Cursor();var owner=UUID.randomUUID();var victim=UUID.randomUUID();
        cursor.admit(new SourceCinematicVictimContact.Key(owner,7,-1000000,victim,100),plan());
        assertEquals(10,cursor.sample(140,0).frame());assertEquals(10,cursor.sample(200,1).frame());
        cursor.admit(new SourceCinematicVictimContact.Key(owner,8,-1000002,victim,0),plan());
        assertEquals(0,cursor.sample(0,0).frame());
        assertThrows(IllegalArgumentException.class,()->cursor.sample(0,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->cursor.sample(-1,0));
    }
    @Test void everyPackagedUnitHasAnExactSupportedHurtSpecialCarrier()throws Exception{
        int units=0;
        try(var files=Files.list(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units")))){
            for(var path:files.filter(p->p.toString().endsWith(".json")).toList()){
                var root=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                String unit=path.getFileName().toString().replace(".json","");
                var profile=SourceReactionTimeline.get(unit,"hurt_special");
                assertNotNull(profile,unit);assertTrue(profile.supportedClock(),unit);
                assertEquals("hurt_special",profile.action());
                assertEquals(root.get("model").getAsString(),profile.model(),unit);
                assertEquals(root.getAsJsonObject("runtimeResources").getAsJsonObject("animations")
                        .get("hurt_special").getAsString(),(ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/")+profile.animation()+".ani",unit);
                var clock=SourceActionTiming.resolveSampled(profile.sourceControls(),profile.frames(),1);
                assertNotNull(clock,unit);assertEquals(0,clock.delayedFrameAtSourceUpdates(0));
                assertEquals(profile.frames()-1,clock.delayedFrameAtSourceUpdates(clock.terminalSourceUpdate()),unit);
                units++;
            }
        }
        assertEquals(1111,units);
    }
}
