package dev.capsulearena.combat;

/**
 * Source-backed original damage formula helpers.
 *
 * <p>The client-side damage packet path in {@code client/chunk_013.c}
 * {@code CUnit::OnNetworkDamageReceived} computes:
 *
 * <pre>
 * final = packetDamage * typeAffinity * (1 + (attackerAttack - defenderDefense) * 0.01)
 * </pre>
 *
 * <p>That path applies more situational multipliers for attack subtypes and
 * skills. This class owns the shared stat/type portion used by the Minecraft
 * combat bridge.
 */
public final class ArenaDamageFormula {
    private ArenaDamageFormula() {}

    public static float compute(float packetDamage, int attackerAttack, int defenderDefense,
                                float typeAffinity) {
        float statScale = 1.0f + (attackerAttack - defenderDefense) * 0.01f;
        return Math.max(0.0f, packetDamage * typeAffinity * statScale);
    }
}
