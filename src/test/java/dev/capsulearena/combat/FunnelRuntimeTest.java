package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FunnelRuntimeTest {
    @Test
    void repeatedDeploymentKeepsPreviousActorsAndRejectsOnlyTheSameNativeKey() {
        var runtime = new FunnelRuntime();
        var first = new SourceFunnelDeployment.Key("14004", 2, 0);
        assertTrue(runtime.recordActor(first, 12));
        assertFalse(runtime.recordActor(first, 13));
        assertTrue(runtime.recordActor(new SourceFunnelDeployment.Key("14004", 2, 1), 13));
        assertTrue(runtime.recordActor(new SourceFunnelDeployment.Key("14005", 2, 0), 14));
        assertTrue(runtime.recordActor(new SourceFunnelDeployment.Key("14004", 1, 0), 15));
        assertEquals(4, runtime.size());
        runtime.retain(id -> id != 12);
        assertFalse(runtime.contains(first));
        assertEquals(3, runtime.size());
        assertTrue(runtime.recordActor(first, 16));
        runtime.clear();
        assertFalse(runtime.hasBegun());
    }

    @Test
    void requestIndexCountsUpButLiteralModelNodeCountsDownWithRemainingAmmo() {
        assertEquals(0, SourceFunnelDeployment.requestIndex(6, 6));
        assertEquals(5, SourceFunnelDeployment.requestIndex(6, 1));
        assertEquals(-1, SourceFunnelDeployment.requestIndex(6, 0));
        assertEquals(-1, SourceFunnelDeployment.requestIndex(6, 7));
        assertEquals("FUNNEL6", SourceFunnelDeployment.node("14004", 2, 6));
        assertEquals("FUNNEL1", SourceFunnelDeployment.node("14004", 2, 1));
        assertEquals("", SourceFunnelDeployment.node("14004", 2, 0));
        assertEquals(List.of("FUNNEL5", "FUNNEL6"),
                SourceFunnelDeployment.hiddenNodes("14004", 2, 4, 6));
        assertEquals(6, SourceFunnelDeployment.hiddenNodes("14004", 2, 0, 6).size());
        assertFalse(SourceFunnelDeployment.hiddenNodes("14004", 2, 0, 6).contains("R03-hand"));
    }
}
