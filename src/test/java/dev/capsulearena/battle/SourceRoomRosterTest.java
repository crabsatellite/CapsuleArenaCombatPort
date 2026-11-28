package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceRoomRosterTest {
    @Test void onlyHostCanSelectThreeAiLevelsAndEveryChangeInvalidatesReadyRevision() {
        var hostId=UUID.randomUUID();var guestId=UUID.randomUUID();
        var room=new SourceRoomRoster(UUID.randomUUID(),hostId,11,180,10001,1);
        assertEquals(1,room.aiDifficulty());
        assertTrue(room.join(guestId,10001,1,room.revision()));
        assertTrue(room.ready(guestId,true,room.revision()));
        long old=room.revision();
        assertFalse(room.selectAiDifficulty(guestId,2,old));
        assertFalse(room.selectAiDifficulty(hostId,3,old));
        assertTrue(room.selectAiDifficulty(hostId,2,old));
        assertFalse(room.seat(guestId).ready());assertEquals(2,room.aiDifficulty());
        assertFalse(room.selectAiDifficulty(hostId,0,old));
        assertTrue(room.selectAiDifficulty(hostId,0,room.revision()));
    }
    private final UUID host=UUID.randomUUID(), guest=UUID.randomUUID();
    private SourceRoomRoster room() {return new SourceRoomRoster(UUID.randomUUID(),host,1,180,10001,1);}
    @Test void startRequiresOpposingReadyGuestAndHostAuthority() {
        var r=room();assertFalse(r.canStart());assertTrue(r.join(guest,10001,2,0));
        assertFalse(r.beginStart(host,1));assertTrue(r.ready(guest,true,1));
        assertFalse(r.beginStart(guest,2));assertTrue(r.beginStart(host,2));
        assertEquals(SourceRoomRoster.Phase.STARTING,r.phase());
        assertFalse(r.join(UUID.randomUUID(),10001,2,r.revision()));
        assertTrue(r.started(UUID.randomUUID()));assertFalse(r.select(host,10005,r.revision()));
    }
    @Test void staleIntentAndSelectionOrTeamChangeCannotRetainReadiness() {
        var r=room();assertTrue(r.join(guest,10001,2,0));assertTrue(r.ready(guest,true,1));
        assertFalse(r.select(guest,10005,1));assertTrue(r.seat(guest).ready());
        assertTrue(r.select(guest,10005,2));assertFalse(r.seat(guest).ready());
        assertTrue(r.ready(guest,true,3));assertTrue(r.team(guest,1,4));assertFalse(r.canStart());assertFalse(r.seat(guest).ready());
    }
    @Test void resultAndReplayAreBoundToRoundAndResetReady() {
        var r=room();r.join(guest,10001,2,0);r.ready(guest,true,1);r.beginStart(host,2);
        var first=UUID.randomUUID();assertTrue(r.started(first));assertFalse(r.results(UUID.randomUUID()));assertTrue(r.results(first));
        assertFalse(r.replay(guest,r.revision()));assertTrue(r.replay(host,r.revision()));assertNull(r.round());assertFalse(r.seat(guest).ready());
        assertFalse(r.results(first));r.ready(guest,true,r.revision());r.beginStart(host,r.revision());
        var second=UUID.randomUUID();assertTrue(r.started(second));assertFalse(r.results(first));assertTrue(r.results(second));
    }
    @Test void lobbyHostTransferAndBattleDisconnectHaveDifferentDisposition() {
        var r=room();r.join(guest,10001,2,0);r.ready(guest,true,1);assertTrue(r.leave(host,2));
        assertEquals(guest,r.host());assertFalse(r.seat(guest).ready());assertEquals(SourceRoomRoster.Phase.LOBBY,r.phase());
        assertTrue(r.join(host,10001,1,r.revision()));r.ready(host,true,r.revision());r.beginStart(guest,r.revision());r.started(UUID.randomUUID());
        assertTrue(r.leave(host,r.revision()));assertEquals(SourceRoomRoster.Phase.CLOSED,r.phase());assertFalse(r.replay(guest,r.revision()));
    }
    @Test void capacityUnknownModeAndAbortFailClosedWithoutDeletingSeats() {
        for(int mode:new int[]{0,2,5,12,13,14})assertThrows(IllegalArgumentException.class,() -> new SourceRoomRoster(UUID.randomUUID(),host,mode,180,10001,1));
        var r=room();for(int i=1;i<12;i++)assertTrue(r.join(UUID.randomUUID(),10001,2,r.revision()));
        assertFalse(r.join(guest,10001,2,r.revision()));assertFalse(r.leave(guest,r.revision()));assertEquals(12,r.seats().size());
        for(var s:r.seats())r.ready(s.pilot(),true,r.revision());assertTrue(r.beginStart(host,r.revision()));r.abortStart();
        assertEquals(12,r.seats().size());assertEquals(SourceRoomRoster.Phase.LOBBY,r.phase());assertTrue(r.seats().stream().noneMatch(SourceRoomRoster.Seat::ready));
    }
    @Test void leaderPracticeRoomRetainsRevisionReadyReplayAndModeIdentity() {
        assertEquals(java.util.List.of(1,3,6,7,9,11),SourceRoomRoster.supportedModes());
        var r=new SourceRoomRoster(UUID.randomUUID(),host,9,180,10001,1);
        assertEquals(9,r.mode());assertTrue(r.join(guest,10021,2,0));assertFalse(r.canStart());
        assertTrue(r.ready(guest,true,1));assertTrue(r.beginStart(host,2));var round=UUID.randomUUID();
        assertTrue(r.started(round));assertTrue(r.results(round));assertTrue(r.replay(host,r.revision()));
        assertEquals(9,r.mode());assertFalse(r.seat(guest).ready());assertNull(r.round());
    }
    @Test void nativeBaseBankArithmeticIsNotGuessedFromRank() {
        var bank=SourceRoomUnitBanks.bank("10001");assertEquals(2,bank.gradeByteRaw());assertEquals(334,bank.costWordRaw());
        assertEquals(3,bank.starByteRaw());assertEquals(12000,bank.fullHpRaw());assertNull(SourceRoomUnitBanks.bank("10000"));
        assertNull(SourceRoomUnitBanks.bank("legacy"));
    }
    @Test void explicitAiAdapterStartsSoloAndUsesAtMostSixHumanSeats() {
        var r=new SourceRoomRoster(UUID.randomUUID(),host,11,180,10001,1);
        assertTrue(r.canStart());assertFalse(r.team(host,2,0));assertFalse(r.join(guest,10001,2,0));
        for(int i=1;i<6;i++)assertTrue(r.join(UUID.randomUUID(),10001,1,r.revision()));
        assertFalse(r.join(guest,10001,1,r.revision()));assertFalse(r.canStart());
        for(var s:r.seats())r.ready(s.pilot(),true,r.revision());assertTrue(r.canStart());
        assertTrue(r.beginStart(host,r.revision()));var round=UUID.randomUUID();assertTrue(r.started(round));
        assertTrue(r.results(round));assertTrue(r.replay(host,r.revision()));assertFalse(r.canStart());
        assertThrows(IllegalArgumentException.class,()->new SourceRoomRoster(UUID.randomUUID(),host,11,180,10001,2));
    }
    @Test void personalTypeIsSeparateFromRawModeAndCannotBeChangedIntoTeams() {
        var r=new SourceRoomRoster(UUID.randomUUID(),host,1,180,10001,0);
        assertEquals(1,r.mode());assertEquals(1,r.roomType());assertTrue(r.personal());
        assertFalse(r.join(guest,10001,1,0));assertTrue(r.join(guest,10001,0,0));assertFalse(r.canStart());
        assertFalse(r.team(guest,2,r.revision()));assertTrue(r.ready(guest,true,r.revision()));assertTrue(r.canStart());
        assertTrue(r.beginStart(host,r.revision()));var authority=UUID.randomUUID();assertTrue(r.started(authority));
        assertTrue(r.results(authority));assertTrue(r.replay(host,r.revision()));assertTrue(r.personal());assertFalse(r.seat(guest).ready());
        for(int mode:new int[]{3,6,7,9})assertThrows(IllegalArgumentException.class,()->new SourceRoomRoster(UUID.randomUUID(),host,mode,180,10001,0));
    }
    @Test void gridAndTagRequireExplicitShipAndRetainOrderedDuplicateBanksAcrossReplay() {
        for(int mode:new int[]{6,7}) {
            var r=new SourceRoomRoster(UUID.randomUUID(),host,mode,180,10001,1);
            assertTrue(r.join(guest,10001,2,0));assertFalse(r.ready(guest,true,r.revision()));
            assertFalse(r.selectBank(host,2,10005,r.revision()));assertTrue(r.selectBank(host,1,10001,r.revision()));
            assertTrue(r.selectBank(host,2,10005,r.revision()));assertTrue(r.selectBank(host,3,10021,r.revision()));
            assertFalse(r.selectBank(host,4,10001,r.revision()));
            assertTrue(r.selectShip(guest,270001,r.revision()));assertTrue(r.ready(guest,true,r.revision()));assertFalse(r.canStart());
            assertTrue(r.selectShip(host,270002,r.revision()));assertTrue(r.canStart());
            var old=r.revision();assertTrue(r.selectBank(guest,0,10005,old));assertFalse(r.seat(guest).ready());
            assertFalse(r.selectShip(guest,270001,old));r.ready(guest,true,r.revision());r.beginStart(host,r.revision());
            var round=UUID.randomUUID();assertTrue(r.started(round));assertFalse(r.removeLastBank(host,r.revision()));
            assertTrue(r.results(round));assertTrue(r.replay(host,r.revision()));
            assertEquals(java.util.List.of(10001,10001,10005,10021),r.seat(host).banks());assertEquals(270002,r.seat(host).shipId());
            assertTrue(r.removeLastBank(host,r.revision()));assertEquals(java.util.List.of(10001,10001,10005),r.seat(host).banks());
        }
    }
}
