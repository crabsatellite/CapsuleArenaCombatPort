package dev.capsulearena.combat;

/**
 * The damage packets a captured special carries. A melee strike forms one at the contact that
 * captures its target (0x6C6B20): from the weapon's integer damage D (weapon +0x6C) and one draw
 * r of 0x4088B0 over the VC {@code rand} stream (r = 0.9 + 0.25 * rand / 32767, the ordinary
 * packet scalar), the packet is trunc(D * r) (+0x9AC); a class-2 weapon with Feature 13 active
 * multiplies it by CUnit+0xCA8 and truncates again. A ranged special (0x6BC9C0) forms one per
 * accepted target from an attenuated base and its own draw, then Feature 13 likewise. Neither
 * takes an attack/defence factor, affinity, combat-item maximizer or Feature-16 critical.
 *
 * <p>The x87 runs at 24-bit precision on this thread, so every product is a single-precision
 * product of exact operands, truncated by {@code _ftol2} (0xC7BFE0).</p>
 */
public final class SourceSpecialStrikePacket {
    private SourceSpecialStrikePacket() {}

    /** trunc(D * r): the sampled packet (+0x9AC before Feature 13). */
    public static int sampled(int weaponDamageRaw, float scalar) {
        if (weaponDamageRaw < 0 || weaponDamageRaw >= 1 << 24 || !Float.isFinite(scalar) || scalar < 0.0f)
            throw new IllegalArgumentException("invalid special strike packet input");
        return (int) ((float) weaponDamageRaw * scalar);
    }

    /**
     * The per-target base of a ranged special's packets (0x6BC9C0, MissileDamageProc), from the
     * count of targets the server accepted: (115 - 15k) * D / 100 in integer arithmetic, k the
     * count clamped to 0..4, or 1 when custom Feature 12 (the E98/E9C bank) is present.
     */
    public static float missileBase(int weaponDamageRaw, int acceptedTargets, boolean customFeature12) {
        if (weaponDamageRaw < 0 || weaponDamageRaw > 1_000_000 || acceptedTargets < 0)
            throw new IllegalArgumentException("invalid special missile packet input");
        int attenuated = customFeature12 ? 1 : Math.min(acceptedTargets, 4);
        return (float) ((115 - 15 * attenuated) * weaponDamageRaw / 100);
    }

    /** trunc(r * base): one accepted target's packet, with its own scalar draw. */
    public static int missilePacket(float base, float scalar) {
        if (!Float.isFinite(base) || base < 0.0f || !Float.isFinite(scalar) || scalar < 0.0f)
            throw new IllegalArgumentException("invalid special missile packet input");
        return (int) (scalar * base);
    }

    /** trunc(CUnit+0xCA8 * sampled): the Feature-13 packet. */
    public static int awakened(int sampledRaw, float fatalMultiplier) {
        if (sampledRaw < 0 || sampledRaw >= 1 << 24 || !Float.isFinite(fatalMultiplier) || fatalMultiplier < 0.0f)
            throw new IllegalArgumentException("invalid special strike Feature-13 input");
        return (int) (fatalMultiplier * (float) sampledRaw);
    }
}
