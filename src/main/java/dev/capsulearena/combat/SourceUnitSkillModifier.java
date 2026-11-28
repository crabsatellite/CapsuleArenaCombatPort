package dev.capsulearena.combat;

import java.util.List;

/**
 * Current-client unit-skill reductions copied from loader-selected {@code 0253.gdt}.
 *
 * <p>{@code original client 0x006CF330} copies source floats at
 * {@code +0x134..+0x14C} to active-effect {@code +0x34..+0x4C}.
 * {@code 0x006CA820} resets the target fields and {@code 0x006CB2B0}
 * subtracts every active effect in list order with a per-effect clamp.
 * Activation type 0 is unconditional; {@code 0x0066E290} activates types
 * 1 and 2 when truncated current HP percent is at most {@code +0x9C}.
 * Type 6 has no local switch gate once its NPC/link producer has created the
 * skill object; producer selection remains a separate source-owned concern.</p>
 */
public record SourceUnitSkillModifier(
        int skillId,
        int activationTypeRaw,
        int activationValueRaw,
        float beamHitReduction,
        float projectileHitReduction,
        float meleeDeliveryReduction,
        float rangedDeliveryReduction,
        float sniperDeliveryReduction,
        float globalDamageReduction,
        float stunReduction) {

    public SourceUnitSkillModifier {
        if (skillId <= 0) throw new IllegalArgumentException("skillId must be positive");
        if (activationTypeRaw != 0 && activationTypeRaw != 1
                && activationTypeRaw != 2 && activationTypeRaw != 6) {
            throw new IllegalArgumentException(
                    "unsupported current-client unit-skill activation type: "
                            + activationTypeRaw);
        }
        float[] values = {
                beamHitReduction, projectileHitReduction, meleeDeliveryReduction,
                rangedDeliveryReduction, sniperDeliveryReduction,
                globalDamageReduction, stunReduction
        };
        boolean any = false;
        for (float value : values) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException(
                        "source unit-skill modifiers must be finite");
            }
            any |= value != 0.0f;
        }
        if (!any) throw new IllegalArgumentException("unit skill has no supported reduction");
    }

    public boolean isActive(float health, float maximumHealth) {
        if (activationTypeRaw == 0 || activationTypeRaw == 6) return true;
        if (!Float.isFinite(health) || !Float.isFinite(maximumHealth)
                || maximumHealth <= 0.0f) return false;
        int currentPercent = (int) (Math.max(0.0f, health) * 100.0f / maximumHealth);
        return currentPercent <= activationValueRaw;
    }

    public static Resolved resolve(
            List<SourceUnitSkillModifier> modifiers,
            float health,
            float maximumHealth) {
        return resolveSelected(modifiers.stream().filter(m->m.isActive(health,maximumHealth)).toList());
    }

    /** Production CSkill producer already decided activation, including latches. */
    public static Resolved resolveSelected(List<SourceUnitSkillModifier> modifiers) {
        float beam = 1.0f;
        float projectile = 1.0f;
        float melee = 1.0f;
        float ranged = 1.0f;
        float sniper = 1.0f;
        float global = 1.0f;
        float stun = 1.0f;
        for (SourceUnitSkillModifier modifier : modifiers) {
            beam = Math.clamp(beam - modifier.beamHitReduction(), 0.2f, 4.0f);
            projectile = Math.clamp(
                    projectile - modifier.projectileHitReduction(), 0.2f, 4.0f);
            melee = Math.clamp(melee - modifier.meleeDeliveryReduction(), 0.2f, 4.0f);
            ranged = Math.clamp(ranged - modifier.rangedDeliveryReduction(), 0.2f, 4.0f);
            sniper = Math.clamp(sniper - modifier.sniperDeliveryReduction(), 0.2f, 4.0f);
            global = Math.clamp(global - modifier.globalDamageReduction(), 0.6f, 4.0f);
            stun = Math.clamp(stun - modifier.stunReduction(), 0.2f, 1.0f);
        }
        return new Resolved(beam, projectile, melee, ranged, sniper, global, stun);
    }

    public record Resolved(
            float beamHitMultiplier,
            float projectileHitMultiplier,
            float meleeDeliveryMultiplier,
            float rangedDeliveryMultiplier,
            float sniperDeliveryMultiplier,
            float globalDamageMultiplier,
            float stunMultiplier) {
    }
}
