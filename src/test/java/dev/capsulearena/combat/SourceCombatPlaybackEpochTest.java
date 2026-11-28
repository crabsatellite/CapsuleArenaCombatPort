package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceCombatPlaybackEpochTest {
    @Test void freshOrdinaryRawPlaySurvivesEqualSnapshotWithoutRestartingRetainedOrForeignClocks(){
        var same=new SourceCombatPlaybackEpoch.Command("RANGE_ATTACK",2,"range_fire","2931","0209","atk03_stay",16);
        assertFalse(SourceCombatPlaybackEpoch.changes(same,same,false));
        assertTrue(SourceCombatPlaybackEpoch.freshOrdinaryRangePlay(AttackState.RANGE_ATTACK,true,8,9));
        assertFalse(SourceCombatPlaybackEpoch.freshOrdinaryRangePlay(AttackState.RANGE_ATTACK,true,9,9),"control1/rate write is not a fresh play");
        assertFalse(SourceCombatPlaybackEpoch.freshOrdinaryRangePlay(AttackState.RANGE_ATTACK,false,8,9),"unowned raw state cannot restart");
        assertFalse(SourceCombatPlaybackEpoch.freshOrdinaryRangePlay(AttackState.MELEE_ATTACK,true,8,9),"ordinary Range frontier must not replace melee retention");
    }

    @Test void logicalComboCanAdvanceWithoutRestartingTheRetainedRawSlot() {
        var raw = new SourceCombatPlaybackEpoch.Command(
                "MELEE_ATTACK", 2, "stay2", "10993",
                "1477", "atk01_stay02", 21);
        assertFalse(SourceCombatPlaybackEpoch.changes(raw, raw, false));
        assertTrue(SourceCombatEpoch.changes(
                new SourceCombatEpoch.Command(
                        "MELEE_ATTACK", 1, 2, "stay2", "10993"),
                new SourceCombatEpoch.Command(
                        "MELEE_ATTACK", 2, 2, "stay3", "10993"),
                false));
    }

    @Test void differentAniStateSlotOrReactionCreatesANewRawGeneration() {
        var a = new SourceCombatPlaybackEpoch.Command(
                "MELEE_ATTACK", 2, "stay2", "10993",
                "1477", "atk01_stay02", 21);
        assertTrue(SourceCombatPlaybackEpoch.changes(a,
                new SourceCombatPlaybackEpoch.Command(
                        "MELEE_ATTACK", 2, "stay5", "10994",
                        "1477", "atk01_stay05", 31), false));
        assertTrue(SourceCombatPlaybackEpoch.changes(a,
                new SourceCombatPlaybackEpoch.Command(
                        "IDLE", 2, "idle", "", "", "", 0), false));
        assertTrue(SourceCombatPlaybackEpoch.changes(a,
                new SourceCombatPlaybackEpoch.Command(
                        "MELEE_ATTACK", 1, "stay2", "10993",
                        "1477", "atk01_stay02", 21), false));
        assertTrue(SourceCombatPlaybackEpoch.changes(a,
                new SourceCombatPlaybackEpoch.Command(
                        "MELEE_ATTACK", 2, "stay2", "10993",
                        "1477", "atk01_stay03", 21), false));
        assertTrue(SourceCombatPlaybackEpoch.changes(a, a, true));
    }
}
