package dev.capsulearena.combat;

import dev.capsulearena.data.ArenaStatAdapter;

/**
 * Source-backed bridge for combat-item {@code UseWeaponID} contacts.
 *
 * <p>The current client builds {@code REQ_USE_EQUIPITEM (0x094D)} in
 * {@code original client 0x006B1CF0}. Each contact carries the integer packet
 * damage produced at {@code 0x00693F00} and the selected base/final Stun.
 * Current {@code BattleServer.exe 0x004BFC30} resolves the item weapon and
 * forwards those fields through {@code 0x004A0300 -> 0x0047C240}. The latter
 * adds Stun to the same victim-side accumulator used by ordinary and actor
 * damage, and promotes the surviving target to source state 2 once the total
 * exceeds 999. This class authors the item request fields only; target
 * accumulation happens after damage admission in the shared runtime.</p>
 */
public final class SourceCombatItemWeaponRuntime {
    public static final float FEATURE_EIGHT_SCALAR =
            Float.intBitsToFloat(0x3F933333);

    private SourceCombatItemWeaponRuntime() {}

    public static float rangeBlocks(
            SourceCombatItemRegistry.UseWeaponProfile weapon) {
        if (weapon == null) return 0.0f;
        return ArenaCombatSpatialAdapter.toMinecraftRange(weapon.rangeRaw());
    }

    public static PacketDamage resolvePacketDamage(
            SourceCombatItemRegistry.UseWeaponProfile weapon,
            int sourceRandomRaw,
            boolean featureEightActive) {
        if (weapon == null) {
            throw new IllegalArgumentException("item weapon is required");
        }
        return resolvePacketDamage(
                weapon.damageRaw(), sourceRandomRaw, featureEightActive);
    }

    public static PacketDamage resolvePacketDamage(
            int sourceBasePacketDamage,
            int sourceRandomRaw,
            boolean featureEightActive) {
        if (sourceBasePacketDamage < 0) {
            throw new IllegalArgumentException(
                    "source packet damage must be non-negative");
        }
        float ordinary = SourceAttackRandom.scalarFromRaw(sourceRandomRaw);
        float applied = featureEightActive ? FEATURE_EIGHT_SCALAR : ordinary;
        int packet = SourceAttackRandom.truncatePacketDamage(
                sourceBasePacketDamage, applied);
        return new PacketDamage(
                sourceBasePacketDamage, packet, sourceRandomRaw,
                ordinary, applied, featureEightActive);
    }

    public static SourceHitReactionProfile freshTargetReaction(
            SourceCombatItemRegistry.UseWeaponProfile weapon,
            String impactEffectPath) {
        if (weapon == null) return SourceHitReactionProfile.UNRESOLVED;
        int comboIndex = 0;
        boolean finalCombo = comboIndex == Math.max(1, weapon.maxCombo()) - 1;
        int stun = finalCombo ? weapon.stunFinalRaw() : weapon.stunBaseRaw();
        return new SourceHitReactionProfile(
                weapon.weaponId(), WeaponHitType.fromSourceRaw(weapon.hitTypeRaw()),
                -1, weapon.stunBaseRaw(), weapon.stunFinalRaw(), stun,
                SourceUnitHurtState.NORMAL,
                comboIndex, finalCombo, weapon.pushDistanceRaw(),
                impactEffectPath,
                "client-item-request-0x094d-common-server-stun-input-source-backed",
                finalCombo?2:1,SourceHitReactionProfile.CommandSource.IMMEDIATE_COMBO);
    }

    public record PacketDamage(
            int packetDamageBefore,
            int packetDamageAfter,
            int sourceRandomRaw,
            float ordinaryScalar,
            float appliedScalar,
            boolean maximized) {
        public float minecraftPacketDamage() {
            return ArenaStatAdapter.toMinecraftDamage(packetDamageAfter);
        }
    }
}
