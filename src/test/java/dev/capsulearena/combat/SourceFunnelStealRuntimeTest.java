package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceFunnelStealRuntimeTest {
    @Test void productionFeatureGateConsumesSelectedIdsNotHpOrPresence() {
        assertFalse(SourceFunnelStealRuntime.hasSelectedFeature39(java.util.List.of(70036)));
        assertTrue(SourceFunnelStealRuntime.hasSelectedFeature39(java.util.List.of(70090)));
        assertFalse(SourceFunnelStealRuntime.hasSelectedFeature39(java.util.List.of()));
    }
    @Test
    void stolenImpactRevalidatesTheRemappedPilotAndNativeRecordNotTransferRange() {
        assertTrue(SourceFunnelStealRuntime.admitsStolenHit(2, true, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(4, true, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(2, false, 1, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(2, true, 0, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(2, true, 2, true, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(2, true, 1, false, true));
        assertFalse(SourceFunnelStealRuntime.admitsStolenHit(2, true, 1, true, false));
    }
    @Test
    void feature39CorpusAndCurrentPlayableCarriersAreLiteral() {
        assertEquals(Set.of(70090, 70270, 70283),
                SourceFunnelStealRuntime.all().keySet());
        SourceFunnelStealRuntime.Profile skill70090 =
                SourceFunnelStealRuntime.forSkill(70090);
        assertEquals(39, skill70090.featureRaw());
        assertEquals(2, skill70090.activationTypeRaw());
        assertEquals(70, skill70090.activationValueRaw());
        assertEquals(Set.of(10073, 10074, 10106, 10107),
                skill70090.currentPackagedUnitIds());
        assertEquals(Set.of(10074, 10107),
                SourceFunnelStealRuntime.currentEligiblePackagedUnitIds());
        assertFalse(SourceFunnelStealRuntime.isClientEligibleUnitId(10073));
        assertTrue(SourceFunnelStealRuntime.isClientEligibleUnitId(10074));
    }

    @Test
    void feature39UsesTruncatedHpPercentAndStrictRadius() {
        assertFalse(SourceFunnelStealRuntime.hasActiveFeature39(
                List.of(70036, 70090), 71.0f, 100.0f));
        assertTrue(SourceFunnelStealRuntime.hasActiveFeature39(
                List.of(70036, 70090), 70.9f, 100.0f));
        assertTrue(SourceFunnelStealRuntime.canTransfer(
                2, false, false, true, true, true, true, 1199.999));
        assertFalse(SourceFunnelStealRuntime.canTransfer(
                2, false, false, true, true, true, true, 1200.0));
        assertFalse(SourceFunnelStealRuntime.canTransfer(
                2, true, false, true, true, true, true, 1.0));
        assertFalse(SourceFunnelStealRuntime.canTransfer(
                4, false, false, true, true, true, true, 1.0));
        assertFalse(SourceFunnelStealRuntime.canTransfer(
                2, false, false, true, true, false, true, 1.0));
    }
}
