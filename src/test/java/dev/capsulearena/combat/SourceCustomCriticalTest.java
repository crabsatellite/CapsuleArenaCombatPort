package dev.capsulearena.combat;

import dev.capsulearena.movement.SourceCustomGaugeRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCustomCriticalTest {
    @Test void serverRollFiresBelowTheValueAndNeverForZeroOrNegative() {
        assertTrue(SourceCustomCritical.serverRearms(109, 110));
        assertFalse(SourceCustomCritical.serverRearms(110, 110));
        assertTrue(SourceCustomCritical.serverRearms(1109, 110), "rand()%1000");
        assertFalse(SourceCustomCritical.serverRearms(0, 0));
        assertFalse(SourceCustomCritical.serverRearms(0, -1));
        assertThrows(IllegalArgumentException.class, () -> SourceCustomCritical.serverRearms(32768, 110));
    }

    @Test void effectOffsetsSpanTheNativeRanges() {
        assertEquals(-80f, SourceCustomCritical.effectOffsetX(0));
        assertEquals(80f, SourceCustomCritical.effectOffsetX(SourceAttackRandom.RAND_MAX));
        assertEquals(-30f, SourceCustomCritical.effectOffsetY(0));
        assertEquals(80f, SourceCustomCritical.effectOffsetY(SourceAttackRandom.RAND_MAX));
        float fraction = (float) (16384 / 32767.0);
        assertEquals(-80f + fraction * 160f, SourceCustomCritical.effectOffsetX(16384));
    }

    @Test void chancesComeFromTheAdmittedFeatureOneOptions() {
        assertEquals(List.of(110), SourceCustomCritical.chances(SourceCustomGaugeRegistry.resolve(List.of(30274))));
        assertEquals(List.of(70), SourceCustomCritical.chances(SourceCustomGaugeRegistry.resolve(List.of(30482))));
        assertEquals(List.of(0), SourceCustomCritical.chances(SourceCustomGaugeRegistry.resolve(List.of(30031))));
        assertEquals(List.of(110, 70), SourceCustomCritical.chances(SourceCustomGaugeRegistry.resolve(List.of(30274, 30482))));
        assertEquals(List.of(), SourceCustomCritical.chances(SourceCustomGaugeRegistry.resolve(List.of())));
    }

    @Test void theCriticalIsTheLastFactorOfThePacket() {
        var precision = SourceNormalDamagePacket.Precision.D3D24;
        assertEquals(1300, SourceNormalDamagePacket.finish(1000, 1f, 1f, 0, SourceCustomCritical.MULTIPLIER, false, precision));
        float value = 777f * 0.97f; value = value * 1.5f; value = value * 1.3f;
        assertEquals((int) value, SourceNormalDamagePacket.finish(777, 0.97f, 1f, 1, 1.3f, false, precision));
    }

    @Test void theServerStreamIsTheVcRecurrencePerSession() {
        var session = UUID.randomUUID();
        SourceCustomCritical.seedServerSessionForTest(session, 1);
        assertEquals(41, SourceCustomCritical.nextServerRand(session));
        SourceCustomCritical.clearSession(session);
    }
}
