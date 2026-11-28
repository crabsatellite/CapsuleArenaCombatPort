package dev.capsulearena.combat;

import dev.capsulearena.movement.SourceCustomGaugeRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The custom-option attack critical (custom feature 1).
 *
 * <p>Client: the unit's one-shot flag (CUnit+0xD30) is 1 from the CUnit constructor (0x680830,
 * 0x681496), so a unit starts spent. 0x693F00, the packet builder of ordinary, Multi and actor
 * hits, multiplies the packet by 1.3f (0xE71BF8) when feature 1 is present (0x411170(1)), the
 * flag is 0, the weapon's AttackStyle (+0x69) is 1 and the victim is a unit (IsKindOf 7); it then
 * sets the flag and shows the custom-critical effect at the victim (0x6942C4..0x694490), its offsets drawn x
 * then y. It also sends the peers message 0x2763 (0x64F2A0); each peer shows the same effect with
 * offsets from its own rand, drawn y then x (0x4C2B20 -> unit message 0x70, 0x688DE0..0x688F07).</p>
 *
 * <p>Server: after applying an attacker's ordinary (0xA4F) or actor (0xA2A) hit to another unit
 * (0x4A0300), each of the attacker's feature-1 options rolls {@code rand()%1000 < value}
 * (0x466720; its delay, DelayTime, is 0 for every current option) and on success sends
 * PT_NTF_CUSTOM_SKILL_INVOKE 0x4CA (0x477390), which clears the client's flag
 * (0x4CA200 -> 0x4111E0).</p>
 */
public final class SourceCustomCritical {
    public static final int FEATURE = 1;
    /** 0xE71BF8. */
    public static final float MULTIPLIER = 1.3f;
    /** The effect it shows (engine resource effect {@code customCritical}). */
    public static String effect() { return dev.capsulearena.content.SourceEngineResources.get().effect("customCritical"); }
    /** 0x694376: the effect's scale vector (0.8, 0.8, 0.8). */
    public static final float EFFECT_SCALE = 0.8f;
    /** 0x6943F1/0x694415: 0x4088B0 ranges for the effect's x and y offsets, in source units. */
    private static final float OFFSET_X_LOW = -80f, OFFSET_X_HIGH = 80f;
    private static final float OFFSET_Y_LOW = -30f, OFFSET_Y_HIGH = 80f;
    /** BattleServer's own CRT; one stream per session, as for the other server rolls. */
    private static final ConcurrentMap<UUID, SourceAttackRandom> SERVER_STREAMS = new ConcurrentHashMap<>();

    private SourceCustomCritical() {}

    /** The values (per mille) of the admitted feature-1 options, in their loaded order. */
    public static List<Integer> chances(SourceCustomGaugeRegistry.Resolved resolved) {
        var result = new ArrayList<Integer>();
        if (resolved == null) return result;
        for (var option : resolved.admitted()) {
            var definition = SourceCustomGaugeRegistry.definition(option.optionId());
            if (definition != null && definition.featureRaw() == FEATURE) result.add(option.rawValue());
        }
        return result;
    }

    /** BattleServer 0x466720: a negative value never fires; otherwise rand()%1000 < value. */
    public static boolean serverRearms(int rawRand, int value) {
        if (rawRand < 0 || rawRand > SourceAttackRandom.RAND_MAX)
            throw new IllegalArgumentException("raw rand must be in [0,32767]");
        return value >= 0 && rawRand % 1000 < value;
    }

    /** 0x4088B0(a, b): a + f32(rand / 32767.0) * |b - a|, each product single precision. */
    public static float range(int rawRand, float low, float high) {
        if (rawRand < 0 || rawRand > SourceAttackRandom.RAND_MAX)
            throw new IllegalArgumentException("raw rand must be in [0,32767]");
        if (low == high) return low;
        float fraction = (float) (rawRand / 32767.0);
        float width = Math.abs(high - low);
        float offset = fraction * width;
        return low + offset;
    }

    public static float effectOffsetX(int rawRand) { return range(rawRand, OFFSET_X_LOW, OFFSET_X_HIGH); }
    public static float effectOffsetY(int rawRand) { return range(rawRand, OFFSET_Y_LOW, OFFSET_Y_HIGH); }

    public static int nextServerRand(UUID sessionId) {
        if (sessionId == null) throw new IllegalArgumentException("server session must not be null");
        return SERVER_STREAMS.computeIfAbsent(sessionId, ignored -> new SourceAttackRandom()).nextAttackScalar().rawValue();
    }

    public static void seedServerSessionForTest(UUID sessionId, int seed) {
        if (sessionId == null) throw new IllegalArgumentException("server session must not be null");
        SERVER_STREAMS.computeIfAbsent(sessionId, ignored -> new SourceAttackRandom()).seed(seed);
    }

    public static void clearSession(UUID sessionId) {
        if (sessionId != null) SERVER_STREAMS.remove(sessionId);
    }
}
