package dev.capsulearena.combat;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Current BattleServer Feature-7 warp selection plus the Minecraft map adapter. */
public final class SourceCombatItemWarpRuntime {
    public static final int NORMAL_SLOT_COUNT = 12;
    public static final double MINECRAFT_RING_RADIUS_BLOCKS = 12.0;
    private static final ConcurrentMap<UUID, SourceAttackRandom> SERVER_STREAMS =
            new ConcurrentHashMap<>();

    private SourceCombatItemWarpRuntime() {}

    /**
     * Current BattleServer {@code 0x004C1491/0x004C14AE}: ordinary modes use
     * {@code rand()%12}; modes 5/8/10 choose one of two side-specific slots.
     */
    public static int selectSourceSlot(int rawRand, int battleModeRaw, int sideRaw) {
        if (rawRand < 0 || rawRand > SourceAttackRandom.RAND_MAX) {
            throw new IllegalArgumentException("raw server rand must be in [0,32767]");
        }
        if (battleModeRaw == 5 || battleModeRaw == 8 || battleModeRaw == 10) {
            if (sideRaw < 1 || sideRaw > 2) {
                throw new IllegalArgumentException("source side must be 1 or 2");
            }
            return rawRand % 2 - 2 + sideRaw * 2;
        }
        return rawRand % NORMAL_SLOT_COUNT;
    }

    /**
     * Normal Minecraft combat has no original map spawn table, so the authenticated
     * 0..11 carrier is mapped onto a fixed global-axis ring around the affected
     * entity. This is deliberately a named spatial adapter, not a claimed
     * original-map coordinate.
     */
    public static HorizontalOffset minecraftOffset(int sourceSlot) {
        if (sourceSlot < 0 || sourceSlot >= NORMAL_SLOT_COUNT) {
            throw new IllegalArgumentException("invalid warp slot");
        }
        double radians = sourceSlot * Math.PI * 2.0 / NORMAL_SLOT_COUNT;
        return new HorizontalOffset(
                Math.cos(radians) * MINECRAFT_RING_RADIUS_BLOCKS,
                Math.sin(radians) * MINECRAFT_RING_RADIUS_BLOCKS);
    }

    /** Exact VC CRT recurrence; seed/cross-request schedule remains differential-open. */
    public static Sample nextNormalSlot(UUID sessionId) {
        return nextSlot(sessionId, 0, 1);
    }

    public static Sample nextSlot(UUID sessionId, int mode, int side) {
        if (sessionId == null) {
            throw new IllegalArgumentException("warp server session must not be null");
        }
        SourceAttackRandom.Roll roll = SERVER_STREAMS
                .computeIfAbsent(sessionId, ignored -> new SourceAttackRandom())
                .nextAttackScalar();
        return new Sample(roll.rawValue(), selectSourceSlot(roll.rawValue(), mode, side));
    }

    public static void seedSessionForTest(UUID sessionId, int seed) {
        if (sessionId == null) throw new IllegalArgumentException("session must not be null");
        SERVER_STREAMS.computeIfAbsent(sessionId, ignored -> new SourceAttackRandom())
                .seed(seed);
    }

    public static void clearSession(UUID sessionId) {
        if (sessionId != null) SERVER_STREAMS.remove(sessionId);
    }

    public record Sample(int rawRand, int sourceSlot) {}

    public record HorizontalOffset(double x, double z) {
        public double length() {
            return Math.sqrt(x * x + z * z);
        }
    }
}
