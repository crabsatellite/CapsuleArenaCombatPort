package dev.capsulearena.movement;

import java.util.List;
import java.util.UUID;
import dev.capsulearena.combat.SourceActionTiming;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpActionRuntimeTest {
    private final UUID pilot=UUID.fromString("00000000-0000-0000-0000-000000000001");
    private SourceActionTiming.Profile profile(){return new SourceActionTiming.Profile("0209","jump_01","0622",List.of());}
    @Test void realContactTailRetainsJumpAcrossModelWritersButLandingEndsIt(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),4,2);
        for(int step=0;step<4;step++){
            jump.beginSourceUpdate();jump.finishAfterAttack(true,true);
            jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),false);
        }
        assertEquals(SourceGaugeRuntime.Truth.YES,jump.jump48MembershipBeforeMove());
        jump.beginSourceUpdate();assertEquals(SourceGaugeRuntime.Truth.YES,jump.jump48MembershipBeforeMove());
        jump.replaceOrdinaryBoostAction("boost-forward-literal");jump.finishAfterAttack(false,true);
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove(),"no current contact tail yet");
        jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),false);
        assertThrows(IllegalStateException.class,()->jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),false));
        jump.loseStartAnimationProvenance("WAIT wrapper");
        assertEquals(SourceGaugeRuntime.Truth.YES,jump.jump48MembershipBeforeMove());
        jump.beginSourceUpdate();jump.finishAfterAttack(false,true);
        assertThrows(IllegalStateException.class,()->jump.finishOrdinaryContact(jump.snapshot().epoch()+1,jump.snapshot().sourceStep(),false));
        jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),true);
        assertFalse(jump.snapshot().available());assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());
        assertThrows(IllegalStateException.class,()->jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),false));
    }
    /** 6D5BB0 on the jump key's release: jump_04 takes B0 (6D6490 keeps it until its own
     * status-1 receipt while the key stays up), a lookup miss writes handle 0 into B0, and
     * unknown gates leave the epoch unknown. */
    @Test void theReleaseOneShotHoldsB0UntilItsTerminalAndALookupMissClearsIt(){
        var release=new SourceActionTiming.Profile("0209","jump_04","0700",List.of());
        var play=SourceJumpActionRuntime.ReleaseWrite.play(release,3);
        // Played: B0 holds jump_04 until its terminal, then jump_02 replaces it.
        var jump=new SourceJumpActionRuntime();jump.admit("18001",pilot,profile(),4,2);
        for(int step=0;step<20&&jump.snapshot().current()!=SourceJumpActionRuntime.JUMP;step++){
            jump.beginSourceUpdate();jump.finishAfterAttack(true,true,play);
        }
        assertEquals(SourceJumpActionRuntime.JUMP,jump.snapshot().current());
        assertEquals(0,jump.snapshot().dispatchHandle(),"a held key clears B0 after 6D5BB0");
        assertNull(jump.lastReleaseWrite(),"no release while the key is held");
        jump.beginSourceUpdate();jump.finishAfterAttack(false,true,play);
        assertEquals(SourceJumpActionRuntime.ReleaseWrite.Kind.PLAY,jump.lastReleaseWrite());
        var played=jump.snapshot();
        assertEquals("0700",played.animation());assertTrue(played.dispatchHandle()!=0&&played.rawStartRetained());
        int updates=0;
        while(jump.snapshot().dispatchHandle()!=0&&updates<20){
            jump.beginSourceUpdate();jump.finishAfterAttack(false,true,play);updates++;
            assertNull(jump.lastReleaseWrite(),"the release is one edge");
        }
        assertEquals(4,updates,"jump_04's 3 frames at rate 1 finish after 4 updates");
        jump.beginSourceUpdate();jump.finishAfterAttack(false,true,play);
        assertFalse(jump.snapshot().rawStartRetained(),"with B0 clear, jump_02 replaces the one-shot");

        // A lookup miss writes handle 0 into B0 and changes no slot. (Jump leaves START only on
        // jump_01's terminal, which keeps reporting, so B0 would clear this update anyway.)
        var missing=new SourceJumpActionRuntime();missing.admit("10001",pilot,profile(),4,2);
        for(int step=0;step<20&&missing.snapshot().pending()!=SourceJumpActionRuntime.JUMP;step++){
            missing.beginSourceUpdate();missing.finishAfterAttack(true,true);
        }
        missing.beginSourceUpdate();
        missing.finishAfterAttack(false,true,SourceJumpActionRuntime.ReleaseWrite.MISSING_WRITE);
        assertEquals(SourceJumpActionRuntime.JUMP,missing.snapshot().current());
        assertEquals(0,missing.snapshot().dispatchHandle(),"handle 0 replaces jump_01's in B0");
        assertTrue(missing.snapshot().rawStartRetained(),"no slot changes on the miss");


        // Unknown gates on the release leave the epoch unknown.
        var unknown=new SourceJumpActionRuntime();unknown.admit("10001",pilot,profile(),4,2);
        for(int step=0;step<20&&unknown.snapshot().current()!=SourceJumpActionRuntime.JUMP;step++){
            unknown.beginSourceUpdate();unknown.finishAfterAttack(true,true);
        }
        unknown.beginSourceUpdate();
        unknown.finishAfterAttack(false,true,SourceJumpActionRuntime.ReleaseWrite.UNKNOWN_WRITE);
        assertFalse(unknown.snapshot().available());
    }
    @Test void coldAndLookupMissAreUnknownRatherThanNativeIdle(){
        var jump=new SourceJumpActionRuntime();assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());
        jump.admit("10001",pilot,null,0,1);assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());
    }
    @Test void exactStartIsNegativeButPendingCandidateNeedsTheLaterContactWriterReceipt(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),4,2);
        assertEquals(SourceGaugeRuntime.Truth.NO,jump.jump48MembershipBeforeMove());
        for(int step=0;step<4;step++){
            jump.beginSourceUpdate();assertEquals(SourceGaugeRuntime.Truth.NO,jump.jump48MembershipBeforeMove(),"model terminal has not yet been consumed by Jump");
            jump.finishAfterAttack(true,true);
        }
        assertEquals(SourceGaugeRuntime.Truth.YES,jump.derivedJump48Candidate());
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove(),"general contact may replace terminal-pending48 after Jump");
        jump.beginSourceUpdate();assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());
        jump.finishAfterAttack(true,true);assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove(),"unmodeled6D6490 can queue20/5C");
        jump.invalidate("owner-lost");assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());
    }
    @Test void unmodeledMovementWriterLosesMembershipWithoutInventingAnAnimationTerminal(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,1);jump.advanceSourceUpdate();
        var before=jump.snapshot();jump.loseStartMembershipProvenance("unresolved-raw-model-write");
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.jump48MembershipBeforeMove());assertEquals(before,jump.snapshot());
        jump.advanceSourceUpdate();assertTrue(jump.snapshot().available());assertFalse(jump.snapshot().terminalObserved());
        jump.admit("10001",pilot,profile(),16,1);assertEquals(SourceGaugeRuntime.Truth.NO,jump.jump48MembershipBeforeMove(),"only a new exact owned epoch reestablishes knowledge");
    }
    @Test void startTerminalQueuesJumpButItsExecutedBodyStillHasNoGaugeCall(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,2.6400001f);
        assertNull(jump.lastExecutedMember());
        while(jump.snapshot().effectiveState()!=3){
            jump.advanceSourceUpdate();assertEquals(0x34,jump.lastExecutedMember());
            assertEquals(SourceGaugeRuntime.Truth.NO,jump.continuousGaugeCall());
        }
        assertEquals(3,jump.snapshot().pending());assertEquals(2,jump.snapshot().current());
        jump.advanceSourceUpdate();assertEquals(0x48,jump.lastExecutedMember());
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,jump.continuousGaugeCall(),"actual Jump still needs raw B6, not a fabricated positive");
        jump.invalidate("owner-replaced");assertNull(jump.lastExecutedMember());
    }
    @Test void exactBoundClockRatherThanEightMinecraftTicksOwnsJumpMembership(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,2.6400001f);
        assertEquals(2,jump.snapshot().effectiveState());
        int advances=0;while(jump.snapshot().effectiveState()!=3&&advances<100){jump.advanceSourceUpdate();advances++;}
        assertEquals(13,advances);assertTrue(jump.snapshot().terminalObserved());
        assertEquals(13,jump.snapshot().firstTerminalSourceStep());
        assertEquals(2,jump.snapshot().current());assertEquals(3,jump.snapshot().pending());
        jump.advanceSourceUpdate();assertEquals(3,jump.snapshot().current());assertEquals(0,jump.snapshot().pending());
        assertTrue(jump.snapshot().rawStartRetained(),"6D6490 loop check precedes B0 clearing");
        jump.advanceSourceUpdate();assertFalse(jump.snapshot().rawStartRetained());
    }
    @Test void wrongEpochHandleStatusOwnerFormAndAnimationCannotPromote(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,1);
        jump.advanceSourceUpdate();jump.beginSourceUpdate();var s=jump.snapshot();
        for(var bad:List.of(
                new SourceJumpActionRuntime.Terminal(s.epoch()+1,s.handle(),s.unit(),pilot,s.model(),s.animation(),1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle()+1,s.unit(),pilot,s.model(),s.animation(),1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),"10002",pilot,s.model(),s.animation(),1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),s.unit(),new UUID(0,2),s.model(),s.animation(),1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),s.unit(),pilot,"0190",s.animation(),1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),s.unit(),pilot,s.model(),"0661",1),
                new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),s.unit(),pilot,s.model(),s.animation(),0)))
            assertFalse(jump.observeTerminal(bad));
        assertEquals(2,jump.snapshot().effectiveState());
        jump.finishAfterAttack(false,true);
    }
    @Test void earlyPhysicalReleaseDoesNotAddATerminalPredicateAndRateCommandsAreConsumed(){
        var profile=new SourceActionTiming.Profile("fixture","jump_01","literal",
                List.of(new SourceActionTiming.Control(1,0,17,4)));
        var jump=new SourceJumpActionRuntime();jump.admit("fixture",pilot,profile,16,1);
        int updates=0;while(jump.snapshot().effectiveState()!=3&&updates<100){jump.advanceSourceUpdate();updates++;}
        assertEquals(10,updates);assertEquals(4,jump.snapshot().rate());
        // There is no held/ground condition to fake or keep latched in this API.
        assertTrue(jump.snapshot().terminalObserved());
    }
    @Test void lookupMissCannotBorrowStandingAnimationOrManufactureAClock(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,null,0,1);
        for(int n=0;n<300;n++)assertNull(jump.advanceSourceUpdate());
        assertFalse(jump.snapshot().available());assertEquals(0,jump.snapshot().handle());
        assertFalse(jump.snapshot().terminalObserved());assertEquals(0,jump.snapshot().sourceUpdate());
    }
    @Test void invalidationRejectsStaleTerminalsAndDoesNotResetEpochAllocator(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,1);
        var s=jump.snapshot();jump.invalidate("owner-lost");
        assertFalse(jump.boundTo("10001",pilot));
        jump.admit("10001",pilot,profile(),16,1);
        assertTrue(jump.snapshot().epoch()>s.epoch());
        assertFalse(jump.observeTerminal(new SourceJumpActionRuntime.Terminal(s.epoch(),s.handle(),s.unit(),pilot,s.model(),s.animation(),1)));
    }
    @Test void rangeReplacementRetainsJumpEpochAndDefersOldHandleReceiptToNextSourceUpdate(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,1);
        jump.advanceSourceUpdate();var start=jump.snapshot();jump.beginSourceUpdate();jump.replaceRawAction("2925",false);
        assertEquals(2,jump.snapshot().effectiveState(),"Attack N captured Start before replacement delivery");
        assertNull(jump.finishAfterAttack(false,true));assertEquals(2,jump.snapshot().effectiveState());
        jump.beginSourceUpdate();
        assertEquals(2,jump.snapshot().effectiveState(),"Attack N+1 still sees Start before Jump consumes staged receipt");
        var oldEnd=jump.finishAfterAttack(false,true);assertNotNull(oldEnd);
        assertEquals(start.epoch(),oldEnd.epoch());assertEquals(start.handle(),oldEnd.handle());
        assertEquals(3,jump.snapshot().effectiveState());assertEquals(2,jump.snapshot().current());
        assertEquals(3,jump.snapshot().effectiveState(),"Attack N+2 sees pending-first Jump before dispatcher promotion");
        jump.advanceSourceUpdate();assertEquals(3,jump.snapshot().current());
    }
    @Test void sameClipControlOneAndLookupMissDoNotInventReplacementEnd(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),16,1);
        jump.advanceSourceUpdate();jump.beginSourceUpdate();
        jump.replaceRawAction("0622",true);jump.replaceRawAction(null,false);jump.finishAfterAttack(false,true);
        for(int i=0;i<2;i++)assertNull(jump.advanceSourceUpdate());
        assertEquals(2,jump.snapshot().effectiveState());assertEquals(1.5f,jump.snapshot().frame());
        assertThrows(IllegalStateException.class,()->jump.replaceRawAction("2925",false));
    }
    private SourceActionTiming.Profile landingProfile(){return new SourceActionTiming.Profile("0209","jump_03","0624",List.of());}
    /** Start has ended and a held key has let Jump request jump_02 (B0 cleared). */
    private SourceJumpActionRuntime airborne(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),4,2);
        for(int n=0;n<100&&(jump.snapshot().current()!=SourceJumpActionRuntime.JUMP||jump.snapshot().rawStartRetained());n++){
            jump.beginSourceUpdate();jump.finishAfterAttack(true,true);
        }
        assertEquals(SourceJumpActionRuntime.JUMP,jump.snapshot().current());assertFalse(jump.snapshot().rawStartRetained());
        return jump;
    }
    @Test void landingOverTheJumpLoopPlaysJump03ToItsOwnTerminalThenEndsTheEpoch(){
        var jump=airborne();long airborneEpoch=jump.snapshot().epoch();
        jump.queueLanding(landingProfile(),16,2.6400001f);
        assertEquals(SourceJumpActionRuntime.LANDING,jump.snapshot().effectiveState());
        assertEquals(SourceJumpActionRuntime.JUMP,jump.snapshot().current(),"the next dispatch runs the landing's init");
        assertFalse(jump.snapshot().terminalObserved());assertEquals(-1,jump.snapshot().firstTerminalSourceStep());
        assertEquals(SourceGaugeRuntime.Truth.NO,jump.jump48MembershipBeforeMove());
        int updates=0;
        while(jump.snapshot().effectiveState()==SourceJumpActionRuntime.LANDING&&updates<100){
            jump.advanceSourceUpdate();updates++;
            if(updates==1){
                var s=jump.snapshot();
                assertEquals(SourceJumpActionRuntime.LANDING,s.current());assertEquals(airborneEpoch+1,s.epoch());
                assertEquals(s.epoch(),s.handle());assertEquals("0624",s.animation());assertEquals(0,s.frame());
                assertEquals(0x5C,jump.lastExecutedMember());
            }
        }
        assertEquals(13,updates,"the same clock as a Start of equal frames and rate");
        assertEquals(SourceJumpActionRuntime.GROUND,jump.snapshot().pending());assertTrue(jump.snapshot().available());
        assertEquals(SourceGaugeRuntime.Truth.NO,jump.jump48MembershipBeforeMove());
        jump.advanceSourceUpdate();
        assertFalse(jump.snapshot().available());assertEquals("source-jump-landing-complete",jump.snapshot().disposition());
    }
    @Test void aModelWriterDuringTheLandingEndsItWithTheNextUpdate(){
        var jump=airborne();jump.queueLanding(landingProfile(),16,1);
        jump.advanceSourceUpdate();
        jump.beginSourceUpdate();jump.replaceRawAction("2925",false);jump.finishAfterAttack(false,true);
        assertEquals(SourceJumpActionRuntime.LANDING,jump.snapshot().effectiveState(),"the old jump_03 report reaches the next update");
        jump.beginSourceUpdate();jump.finishAfterAttack(false,true);
        assertEquals(SourceJumpActionRuntime.GROUND,jump.snapshot().pending());
        jump.advanceSourceUpdate();assertFalse(jump.snapshot().available());
    }
    @Test void landingOverARetainedEndedStartReadsItsReceiptInTheSameDispatch(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),4,2);
        for(int n=0;n<100&&jump.snapshot().current()!=SourceJumpActionRuntime.JUMP;n++){
            jump.beginSourceUpdate();jump.finishAfterAttack(false,false);
        }
        assertTrue(jump.snapshot().rawStartRetained(),"B39=0 kept jump_01");
        jump.queueLanding(landingProfile(),16,1);
        jump.beginSourceUpdate();jump.finishAfterAttack(false,true);
        assertEquals(SourceJumpActionRuntime.LANDING,jump.snapshot().current());
        assertEquals(SourceJumpActionRuntime.GROUND,jump.snapshot().pending());assertFalse(jump.snapshot().rawStartRetained());
        jump.advanceSourceUpdate();assertFalse(jump.snapshot().available());
    }
    @Test void landingIsRequestedOnlyByTheAirborneStateWithItsOwnClock(){
        var start=new SourceJumpActionRuntime();start.admit("10001",pilot,profile(),4,2);
        assertThrows(IllegalStateException.class,()->start.queueLanding(landingProfile(),16,1));
        var jump=airborne();
        assertThrows(IllegalArgumentException.class,()->jump.queueLanding(profile(),16,1),"jump_01 is not the landing");
        assertThrows(IllegalArgumentException.class,()->jump.queueLanding(new SourceActionTiming.Profile("0209","jump_03","0624",
                List.of(new SourceActionTiming.Control(1,0,12,5))),16,1),"an unclocked control");
        assertThrows(IllegalArgumentException.class,()->jump.queueLanding(landingProfile(),0,1));
        jump.queueLanding(landingProfile(),16,1);
        assertThrows(IllegalStateException.class,()->jump.queueLanding(landingProfile(),16,1),"already requested");
        jump.beginSourceUpdate();jump.replaceRawAction("2925",false);
        assertFalse(jump.snapshot().available(),"a writer before the landing's init is not modelled");
        assertEquals("raw-writer-before-landing-init",jump.snapshot().disposition());
    }
    @Test void naturalTerminalIsVisibleAfterAttackForEachSourceSubstep(){
        for(int terminalSubstep=0;terminalSubstep<3;terminalSubstep++){
            var jump=new SourceJumpActionRuntime();jump.admit("10001",pilot,profile(),terminalSubstep+4,2);
            for(int step=1;step<=terminalSubstep+4;step++){
                jump.beginSourceUpdate();assertEquals(2,jump.snapshot().effectiveState());jump.finishAfterAttack(false,true);
            }
            assertEquals(3,jump.snapshot().pending());jump.beginSourceUpdate();
            assertEquals(3,jump.snapshot().effectiveState());assertEquals(2,jump.snapshot().current());
            jump.finishAfterAttack(false,false);assertEquals(3,jump.snapshot().current());
            jump.beginSourceUpdate();jump.finishAfterAttack(false,false);
            assertTrue(jump.snapshot().rawStartRetained(),"Range B39=0 cannot request jump_02");
        }
    }
    @Test void directAirStateEntrySupportsLandingJump03ToGround(){
        var jump=new SourceJumpActionRuntime();
        jump.admitAirState("90004",pilot);
        assertTrue(jump.snapshot().available());
        assertEquals(SourceJumpActionRuntime.JUMP,jump.snapshot().current());
        assertFalse(jump.snapshot().rawStartRetained());
        jump.beginSourceUpdate();
        jump.finishAfterAttack(false,true);
        assertEquals(SourceJumpActionRuntime.JUMP,jump.snapshot().current());
        jump.queueLanding(landingProfile(),8,1f);
        assertEquals(SourceJumpActionRuntime.LANDING,jump.snapshot().effectiveState());
        int updates=0;
        while(jump.snapshot().effectiveState()==SourceJumpActionRuntime.LANDING&&updates<32){
            jump.advanceSourceUpdate();updates++;
        }
        assertTrue(updates>0&&updates<32);
        assertEquals(SourceJumpActionRuntime.GROUND,jump.snapshot().pending());
        jump.advanceSourceUpdate();
        assertFalse(jump.snapshot().available());
        assertEquals("source-jump-landing-complete",jump.snapshot().disposition());
    }
}
