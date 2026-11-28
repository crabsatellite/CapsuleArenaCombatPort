package dev.capsulearena.combat;

import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceFunnelActorProfileTest {
    @Test void readySearchUsesNativeStaggerAndQuarterClockNotEveryUpdate() {
        var profile=SourceFunnelActorProfile.forWeapon(29027);
        assertEquals(-40,SourceFunnelActorProfile.readyEntrySourceUpdates(5));
        assertFalse(profile.readyAcquireDue(4,0));assertTrue(profile.readyAcquireDue(5,0));
        assertFalse(profile.readyAcquireDue(19,1));assertTrue(profile.readyAcquireDue(20,1));
        assertFalse(profile.readyAcquireDue(-32,0)); // signed division truncates towardzero.
    }
    @Test
    void currentFunnelCorpusAndUnit14004JoinAreLiteral() {
        assertEquals(78, SourceFunnelActorProfile.all().size());
        SourceFunnelActorProfile unit14004 = SourceFunnelActorProfile.forWeapon(42072);
        assertEquals(198001, unit14004.resolvedActorRecordId());
        assertFalse(unit14004.fallbackActorUsed());
        assertEquals(60, unit14004.speedRateRaw());
        assertEquals(2900, unit14004.rangeRaw());
        assertEquals("mdrs\\1883.mod", unit14004.modelPath());
        assertEquals(10.0f, unit14004.scaleRaw());
        assertEquals(60, unit14004.contactLimit());
        assertEquals(15, unit14004.moveQuarterDurationSourceUpdates());
        assertEquals(60, unit14004.moveDurationSourceUpdates());
        assertFalse(unit14004.movingDurationExpired(15));
        assertFalse(unit14004.movingDurationExpired(60));
        assertTrue(unit14004.movingDurationExpired(61));
        assertFalse(unit14004.needsTimedWaypoint(4, 0));
        assertTrue(unit14004.needsTimedWaypoint(5, 0));
        assertFalse(unit14004.needsTimedWaypoint(19, 1));
        assertTrue(unit14004.needsTimedWaypoint(20, 1));
        assertFalse(SourceFunnelActorProfile.forWeapon(45377).movingDurationExpired(1000));
        assertEquals(3, unit14004.attackLimit());
        assertEquals(7, unit14004.attackPointMinecraftTicks());
        assertEquals(20, unit14004.attackPointSourceUpdates());
    }

    @Test
    void missingCurrentActorConsumesAuthenticatedFallback() {
        SourceFunnelActorProfile fallback = SourceFunnelActorProfile.forWeapon(45308);
        assertEquals(198058, fallback.requestedActorRecordId());
        assertEquals(198001, fallback.resolvedActorRecordId());
        assertTrue(fallback.fallbackActorUsed());
        assertEquals("mdrs\\1883.mod", fallback.modelPath());
    }

    @Test
    void funnelIdSelectsItsLiteralActorModelSlot() {
        SourceFunnelActorProfile unit16022 = SourceFunnelActorProfile.forWeapon(45024);
        assertEquals("mdrs\\2098.mod", unit16022.modelPathForFunnelId(0));
        assertEquals("mdrs\\2099.mod", unit16022.modelPathForFunnelId(1));
        assertEquals("mdrs\\2098.mod", unit16022.modelPathForFunnelId(2));
        assertEquals("mdrs\\2099.mod", unit16022.modelPathForFunnelId(3));
        assertEquals("mdrs\\2098.mod", unit16022.modelPathForFunnelId(5));

        SourceFunnelActorProfile unit16034 = SourceFunnelActorProfile.forWeapon(45185);
        assertEquals("mdrs\\3213.mod", unit16034.modelPathForFunnelId(1));
        assertEquals("mdrs\\3212.mod", unit16034.modelPathForFunnelId(2));
        assertEquals("mdrs\\3214.mod", unit16034.modelPathForFunnelId(5));
    }

    @Test
    void extendedModelsConsumeLiteralMultiEventsAndSoundAndEmptyLinkedAction() {
        var doublePulse = SourceFunnelActorProfile.forWeapon(28824).actionForFunnelId(0);
        assertEquals(java.util.List.of(7, 12), doublePulse.attackFrames());
        assertEquals(java.util.List.of(5, 8), doublePulse.attackTicks());
        assertEquals(java.util.List.of(14, 24), java.util.stream.IntStream.range(0, 2)
                .mapToObj(doublePulse::sourceUpdatesAt).toList());
        var multiPulse = SourceFunnelActorProfile.forWeapon(29027).actionForFunnelId(0);
        assertEquals(java.util.List.of(8, 10, 12, 14, 16), multiPulse.attackFrames());
        assertEquals(java.util.List.of(6, 7, 8, 10, 11), multiPulse.attackTicks());
        assertEquals(java.util.List.of(16, 20, 24, 28, 32), java.util.stream.IntStream.range(0, 5)
                .mapToObj(multiPulse::sourceUpdatesAt).toList());
        assertEquals("sdrs\\0039.zsd", multiPulse.soundPath());
        assertEquals("sdrs\\0056.zsd", SourceFunnelActorProfile.forWeapon(28993).actionForFunnelId(0).soundPath());
        var linked = SourceFunnelActorProfile.forWeapon(45585).actionForFunnelId(0);
        assertTrue(linked.attackFrames().isEmpty());
        assertTrue(linked.attackTicks().isEmpty());
        assertEquals("", linked.soundPath());
        assertEquals(0, SourceFunnelActorProfile.forWeapon(45585).attackPointSourceUpdates());
        SourceFunnelActorProfile.all().values().forEach(profile -> {
            for (int id = 0; id < 6; id++) {
                var action = profile.actionForFunnelId(id);
                org.junit.jupiter.api.Assertions.assertNotNull(action);
                for (int event = 0; event < action.attackFrames().size(); event++) {
                    assertEquals(action.attackFrames().get(event) * 2, action.sourceUpdatesAt(event));
                }
            }
        });
    }

    @Test
    void normalShootingUsesReadyTimerAndPreviousAnimationTailReceipt() {
        var unit14004 = SourceFunnelActorProfile.forWeapon(42072);
        assertEquals(60, unit14004.shootingDurationSourceUpdates());
        assertEquals(120, SourceFunnelActorProfile.forWeapon(45585).shootingDurationSourceUpdates());
        SourceFunnelActorProfile.all().values().forEach(profile -> {
            for (int id = 0; id < 6; id++) {
                var action = profile.actionForFunnelId(id);
                assertEquals(20, action.animationTerminalFrame());
                assertEquals(40, action.terminalSourceUpdates());
                assertFalse(action.shootingTailReceiptAvailable(40));
                assertTrue(action.shootingTailReceiptAvailable(41));
            }
        });
    }

    @Test
    void objectEntryPreadvancesTenUpdatesWithoutSkippingAnyReachableAttackPoint() {
        assertEquals(10, SourceFunnelActorProfile.SPECIAL_OBJECT_ENTRY_ANIMATE_UPDATES);
        SourceFunnelActorProfile.all().values().forEach(profile -> {
            for (int id = 0; id < 6; id++) {
                var action = profile.actionForFunnelId(id);
                for (int event = 0; event < action.attackFrames().size(); event++)
                    assertTrue(action.sourceUpdatesAt(event) > SourceFunnelActorProfile.SPECIAL_OBJECT_ENTRY_ANIMATE_UPDATES);
            }
        });
        assertEquals(6, SourceFunnelActorProfile.forWeapon(29027).actionForFunnelId(0).sourceUpdatesAt(0)
                - SourceFunnelActorProfile.SPECIAL_OBJECT_ENTRY_ANIMATE_UPDATES);
    }

    @Test
    void weapon621CallbacksHaveAnExplicitDispositionAcrossTheWholeActorCorpus() {
        assertEquals("645bd89b1c0b0c07a747f67e8315a2adf29b69c2ff66e7ea83753b1a213b9ac6",OriginalNames.sha256(SourceFunnelActorProfile.forWeapon(28397).rangedScriptFunction()),"weapon 28397 funnel callback");
        for(int weapon:new int[]{42057,42060})assertEquals("c4af0fb10623db3830b2be7ed250bebf91b364d5cabea5546fa625f501bdd72d",OriginalNames.sha256(SourceFunnelActorProfile.forWeapon(weapon).rangedScriptFunction()),"weapon "+weapon+" funnel callback");
        assertEquals(3,SourceFunnelActorProfile.all().values().stream().filter(p->!p.rangedScriptFunction().isBlank()).count());
        assertEquals(75,SourceFunnelActorProfile.all().values().stream().filter(p->p.rangedScriptFunction().isBlank()).count());
    }

    @Test
    void rawSixLocksTheSubsequentLookInsteadOfDelayingTheAttackPoint() {
        assertEquals(14,SourceFunnelActorProfile.forWeapon(42072).directionLockSourceUpdateForFunnelId(0));
        assertEquals(6,SourceFunnelActorProfile.forWeapon(28824).directionLockSourceUpdateForFunnelId(0));
        // Linked-only model 6110 has no synthetic lock or attack.
        for(var p:SourceFunnelActorProfile.all().values())for(int id=0;id<6;id++) {
            if(p.modelPathForFunnelId(id).endsWith("6110.mod"))assertEquals(-1,p.directionLockSourceUpdateForFunnelId(id));
        }
    }

    @Test
    void acquireGatesCoverEveryProfileStateStolenAndOriginalOwnerFlag() {
        int combinations = 0, admitted = 0;
        for (var profile : SourceFunnelActorProfile.all().values()) {
            for (var state : SourceFunnelState.values()) {
                for (boolean stolen : new boolean[]{false, true}) {
                    for (boolean local : new boolean[]{false, true}) {
                        boolean expected = profile.actorTypeRaw() == 2 && !stolen && !local
                                && state != SourceFunnelState.MISSION_COMPLETE;
                        assertEquals(expected, profile.admitsNativeTargetAcquire(stolen, local, state));
                        combinations++;
                        if (expected) admitted++;
                    }
                }
            }
        }
        assertEquals(2496, combinations);
        assertEquals(98, admitted); // 14 type2 weapons * seven non-MissionComplete states.
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> SourceFunnelActorProfile.forWeapon(45068).admitsNativeTargetAcquire(false, false, null));
    }
}
