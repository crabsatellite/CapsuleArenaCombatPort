package dev.capsulearena.combat;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Per-thread Visual C CRT random state shared by original runtime consumers.
 *
 * <p>The hash-pinned client routes both {@code srand} and {@code rand} through
 * {@code 0x00C8A68D}, then reads or writes the same per-thread-data field at
 * {@code +0x14}. The executable contains 12 direct reseed sites and 194 direct
 * random consumers. Keeping a private generator on every unit therefore
 * cannot reproduce the source call schedule even when the LCG itself is exact.</p>
 *
 * <p>Every original player owns a separate client process, so Minecraft cannot
 * map all pilots to its single authoritative server thread. The runtime adapter
 * instead keys the source main-thread stream by pilot session UUID; an unpiloted
 * test/NPC unit uses its own UUID. Consumers in one source session share a
 * stream while different source clients remain isolated. Live reseed timing and
 * the complete consumer schedule remain an original-client trace input.</p>
 */
public final class SourceCrtRandomStreams {
    private static final ConcurrentMap<UUID, StreamState> SESSIONS =
            new ConcurrentHashMap<>();

    private SourceCrtRandomStreams() {}

    public static Call next(UUID sessionId, Consumer consumer) {
        return state(sessionId).next(consumer);
    }

    /** Test/oracle entry point corresponding to a source {@code srand} call. */
    public static void seedSession(UUID sessionId, int seed) {
        state(sessionId).seed(seed);
    }

    public static int sessionSeed(UUID sessionId) {
        return state(sessionId).seed();
    }

    public static long sessionSequence(UUID sessionId) {
        return state(sessionId).sequence();
    }

    /** Prevent a completed pilot/test session from retaining its stream. */
    public static void clearSession(UUID sessionId) {
        if (sessionId != null) {
            SESSIONS.remove(sessionId);
        }
    }

    private static StreamState state(UUID sessionId) {
        if (sessionId == null) {
            throw new IllegalArgumentException("source CRT session must not be null");
        }
        return SESSIONS.computeIfAbsent(sessionId, ignored -> new StreamState());
    }

    public enum Consumer {
        MAP_SPECIAL_TARGET_SCALAR("original client 0x00674A60 -> 004088B0"),
        ATTACK_PACKET_SCALAR("original client 0x00694110"),
        FEATURE_16_CRITICAL_CHANCE("original client 0x006B26B3"),
        SPECIAL_RANGED_PRIMARY_TARGET("original client 0x006BC4E7"),
        SPECIAL_RANGED_SECONDARY_TARGET("original client 0x006BC61E"),
        SPECIAL_RANGED_PACKET_SCALAR("original client 0x006BCE60"),
        HOMING_MISS_RANGE_RESET("original client 0x0064D9C5"),
        SPLIT_MISSILE_DIFFUSE("original client 0x00653330"),
        FANG_FIRST_MISS_RANGE_RESET("original client 0x00487095"),
        FAKE_FUNNEL_RANDOM_WAIT("original client 0x00646710"),
        FUNNEL_TARGET_REACQUIRE("original client 0x00647BD1"),
        FUNNEL_WAYPOINT("original client 0x0063F800"),
        HIT_WORD_OFFSET("original client 0x006375C0 -> 004088B0"),
        CUSTOM_CRITICAL_EFFECT_OFFSET("original client 0x0069440A/0x00694428 -> 004088B0"),
        CUSTOM_CRITICAL_VIEWER_EFFECT_OFFSET("original client 0x00688ED9/0x00688EF5 -> 004088B0"),
        LUA_MATH_RANDOM("original client 0x00A70007 (Lua 5.0 math.random)"),
        SCRIPT_RANDOM_VALUE("original client 0x005003A3 (script RandomValue)"),
        FEATURE_20_CRITICAL_CHANCE("original client 0x006440C0 / 0x00693860 / 0x006A297B"),
        SCRIPT_ATTACK_PAUSE("original client 0x00657C9D (stock script attack pulse)"),
        SCRIPT_SHAKE_MOVE("original client 0x00654BC5 (stock alternating strafe)");

        private final String sourceCallSite;

        Consumer(String sourceCallSite) {
            this.sourceCallSite = sourceCallSite;
        }

        public String sourceCallSite() {
            return sourceCallSite;
        }
    }

    public record Call(long sequence, Consumer consumer, SourceAttackRandom.Roll roll) {}

    private static final class StreamState {
        private final SourceAttackRandom random = new SourceAttackRandom();
        private long sequence;

        private synchronized Call next(Consumer consumer) {
            if (consumer == null) {
                throw new IllegalArgumentException("source CRT consumer must not be null");
            }
            SourceAttackRandom.Roll roll = random.nextAttackScalar();
            sequence++;
            return new Call(sequence, consumer, roll);
        }

        private synchronized void seed(int seed) {
            random.seed(seed);
            sequence = 0L;
        }

        private synchronized int seed() {
            return random.seed();
        }

        private synchronized long sequence() {
            return sequence;
        }
    }
}
