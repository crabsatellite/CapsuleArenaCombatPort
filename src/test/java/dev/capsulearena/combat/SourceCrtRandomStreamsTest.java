package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceCrtRandomStreamsTest {
    @Test
    void combatConsumersInOnePilotSessionAdvanceOneSharedCrtStream() {
        UUID pilotSession = UUID.randomUUID();
        SourceCrtRandomStreams.seedSession(pilotSession, 1);

        SourceCrtRandomStreams.Call packet = SourceCrtRandomStreams.next(pilotSession,
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR);
        SourceCrtRandomStreams.Call critical = SourceCrtRandomStreams.next(pilotSession,
                SourceCrtRandomStreams.Consumer.FEATURE_16_CRITICAL_CHANCE);

        assertEquals(1L, packet.sequence());
        assertEquals(41, packet.roll().rawValue());
        assertEquals(2L, critical.sequence());
        assertEquals(18_467, critical.roll().rawValue());
        assertEquals(0xC823F683, SourceCrtRandomStreams.sessionSeed(pilotSession));
        SourceCrtRandomStreams.clearSession(pilotSession);
    }

    @Test
    void differentPilotSessionsRetainIndependentSourceClientState() {
        UUID firstPilot = UUID.randomUUID();
        UUID secondPilot = UUID.randomUUID();
        SourceCrtRandomStreams.seedSession(firstPilot, 1);
        SourceCrtRandomStreams.seedSession(secondPilot, 7);
        SourceCrtRandomStreams.Call first = SourceCrtRandomStreams.next(firstPilot,
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR);
        SourceCrtRandomStreams.Call second = SourceCrtRandomStreams.next(secondPilot,
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR);

        assertEquals(41, first.roll().rawValue());
        assertEquals(61, second.roll().rawValue());
        assertEquals(0x003D7AAE, SourceCrtRandomStreams.sessionSeed(secondPilot));
        assertEquals(0x0029E2C0, SourceCrtRandomStreams.sessionSeed(firstPilot));
        assertEquals(1L, SourceCrtRandomStreams.sessionSequence(firstPilot));
        assertEquals(1L, SourceCrtRandomStreams.sessionSequence(secondPilot));
        SourceCrtRandomStreams.clearSession(firstPilot);
        SourceCrtRandomStreams.clearSession(secondPilot);
    }

    @Test
    void homingMissRangeResetConsumesTheSharedVisualCStream() {
        UUID pilotSession = UUID.randomUUID();
        SourceCrtRandomStreams.seedSession(pilotSession, 1);

        SourceCrtRandomStreams.Call miss = SourceCrtRandomStreams.next(
                pilotSession,
                SourceCrtRandomStreams.Consumer.HOMING_MISS_RANGE_RESET);

        assertEquals(41, miss.roll().rawValue());
        assertEquals(1041, miss.roll().rawValue() % 1000 + 1000);
        assertEquals("original client 0x0064D9C5",
                miss.consumer().sourceCallSite());
        SourceCrtRandomStreams.clearSession(pilotSession);
    }

    @Test
    void fangFirstMissRangeResetUsesItsAuthenticatedConsumerSite() {
        UUID pilotSession = UUID.randomUUID();
        SourceCrtRandomStreams.seedSession(pilotSession, 1);
        SourceCrtRandomStreams.Call miss = SourceCrtRandomStreams.next(
                pilotSession,
                SourceCrtRandomStreams.Consumer.FANG_FIRST_MISS_RANGE_RESET);
        assertEquals(1041, miss.roll().rawValue() % 1000 + 1000);
        assertEquals("original client 0x00487095",
                miss.consumer().sourceCallSite());
        SourceCrtRandomStreams.clearSession(pilotSession);
    }
}
