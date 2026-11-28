package dev.capsulearena.combat;

import dev.capsulearena.data.ArenaStatAdapter;

import java.util.Arrays;
import java.util.List;

/**
 * Current-client per-weapon-slot attack modifiers joined through
 * {@code 0253.gdt +0x11C -> 0212.gdt (GridData type 79)}.
 *
 * <p>{@code original client 0x006CF330} copies the four six-value banks into the
 * active-effect object. {@code 0x006CB2B0} then accumulates them in list order:
 * damage as int32, range as int16, reload additions clamped to [-1, 10], and
 * combo playback additions clamped to [0.01, 2]. The same accumulator publishes
 * {@code 0253.gdt +0x130} through {@code CUnit+0xC90} as a global playback
 * multiplier addition. {@code CUnit+0xE34}, toggled by transform function
 * {@code 0x006798F0}, selects the standard or alternate three-value bank.</p>
 */
public final class SourceAttackSkillModifier {
    private final int skillId;
    private final int activationTypeRaw;
    private final int activationValueRaw;
    private final int auxProfileId;
    private final float globalPlaybackRateAdd;
    private final int[] standardDamageAddRaw;
    private final int[] alternateDamageAddRaw;
    private final int[] standardRangeAddRaw;
    private final int[] alternateRangeAddRaw;
    private final float[] standardReloadRateAdd;
    private final float[] alternateReloadRateAdd;
    private final float[] standardPlaybackRateAdd;
    private final float[] alternatePlaybackRateAdd;

    public SourceAttackSkillModifier(
            int skillId,
            int activationTypeRaw,
            int activationValueRaw,
            int auxProfileId,
            float globalPlaybackRateAdd,
            int[] standardDamageAddRaw,
            int[] alternateDamageAddRaw,
            int[] standardRangeAddRaw,
            int[] alternateRangeAddRaw,
            float[] standardReloadRateAdd,
            float[] alternateReloadRateAdd,
            float[] standardPlaybackRateAdd,
            float[] alternatePlaybackRateAdd) {
        if (skillId <= 0) throw new IllegalArgumentException("skillId must be positive");
        if (activationTypeRaw != 0 && activationTypeRaw != 1
                && activationTypeRaw != 2 && activationTypeRaw != 4 && activationTypeRaw != 6) {
            throw new IllegalArgumentException(
                    "unsupported current-client attack-skill activation type: "
                            + activationTypeRaw);
        }
        if (!Float.isFinite(globalPlaybackRateAdd)) {
            throw new IllegalArgumentException("global playback addition must be finite");
        }
        this.skillId = skillId;
        this.activationTypeRaw = activationTypeRaw;
        this.activationValueRaw = activationValueRaw;
        this.auxProfileId = auxProfileId;
        this.globalPlaybackRateAdd = globalPlaybackRateAdd;
        this.standardDamageAddRaw = copyTriplet(standardDamageAddRaw, "standard damage");
        this.alternateDamageAddRaw = copyTriplet(alternateDamageAddRaw, "alternate damage");
        this.standardRangeAddRaw = copyTriplet(standardRangeAddRaw, "standard range");
        this.alternateRangeAddRaw = copyTriplet(alternateRangeAddRaw, "alternate range");
        this.standardReloadRateAdd = copyFiniteTriplet(
                standardReloadRateAdd, "standard reload");
        this.alternateReloadRateAdd = copyFiniteTriplet(
                alternateReloadRateAdd, "alternate reload");
        this.standardPlaybackRateAdd = copyFiniteTriplet(
                standardPlaybackRateAdd, "standard playback");
        this.alternatePlaybackRateAdd = copyFiniteTriplet(
                alternatePlaybackRateAdd, "alternate playback");
    }

    /** An active Type-13 effect with no literal attack fields still participates in clamp order. */
    public static SourceAttackSkillModifier inert(
            int skillId, int activationTypeRaw, int activationValueRaw) {
        return new SourceAttackSkillModifier(
                skillId, activationTypeRaw, activationValueRaw, 0, 0.0f,
                new int[3], new int[3], new int[3], new int[3],
                new float[3], new float[3], new float[3], new float[3]);
    }

    public static SourceAttackSkillModifier reloadEffect(int id, float[] reloadRates) {
        return new SourceAttackSkillModifier(id, 6, 0, 0, 0.0f,
                new int[3], new int[3], new int[3], new int[3],
                reloadRates, reloadRates, new float[3], new float[3]);
    }

    public int skillId() { return skillId; }
    public int activationTypeRaw() { return activationTypeRaw; }
    public int activationValueRaw() { return activationValueRaw; }
    public int auxProfileId() { return auxProfileId; }
    public float globalPlaybackRateAdd() { return globalPlaybackRateAdd; }

    public int[] standardDamageAddRaw() { return standardDamageAddRaw.clone(); }
    public int[] alternateDamageAddRaw() { return alternateDamageAddRaw.clone(); }
    public int[] standardRangeAddRaw() { return standardRangeAddRaw.clone(); }
    public int[] alternateRangeAddRaw() { return alternateRangeAddRaw.clone(); }
    public float[] standardReloadRateAdd() { return standardReloadRateAdd.clone(); }
    public float[] alternateReloadRateAdd() { return alternateReloadRateAdd.clone(); }
    public float[] standardPlaybackRateAdd() { return standardPlaybackRateAdd.clone(); }
    public float[] alternatePlaybackRateAdd() { return alternatePlaybackRateAdd.clone(); }

    public boolean isActive(float health, float maximumHealth) {
        if (activationTypeRaw == 0 || activationTypeRaw == 6) return true;
        if (activationTypeRaw == 4) return false; // Activation requires the authoritative match decision.
        if (!Float.isFinite(health) || !Float.isFinite(maximumHealth)
                || maximumHealth <= 0.0f) return false;
        int currentPercent = (int) (Math.max(0.0f, health) * 100.0f / maximumHealth);
        return currentPercent <= activationValueRaw;
    }

    /** Resolve one selected normal weapon slot while retaining active-effect list order. */
    public static Resolved resolve(
            List<SourceAttackSkillModifier> modifiers,
            float health,
            float maximumHealth,
            boolean alternateBank,
            int weaponSlotIndex) {
        return resolveSelected(modifiers.stream().filter(m->m!=null && m.isActive(health,maximumHealth)).toList(),
                alternateBank,weaponSlotIndex);
    }

    /** Consume already-active effect records; don't re-test HP after a latch. */
    public static Resolved resolveSelected(List<SourceAttackSkillModifier> modifiers,
                                           boolean alternateBank,int weaponSlotIndex) {
        if (weaponSlotIndex < 0 || weaponSlotIndex > 2) {
            throw new IllegalArgumentException(
                    "normal weapon slot index must be in [0,2]");
        }
        int slot = weaponSlotIndex;
        int damageAddRaw = 0;
        short rangeAddRaw = 0;
        float reloadAdd = 0.0f;
        float comboPlayback = 1.0f;
        float globalPlaybackAdd = 0.0f;
        int activeEffectCount = 0;
        for (SourceAttackSkillModifier modifier : modifiers) {
            if (modifier == null) continue;
            activeEffectCount++;
            int[] damageBank = alternateBank
                    ? modifier.alternateDamageAddRaw : modifier.standardDamageAddRaw;
            int[] rangeBank = alternateBank
                    ? modifier.alternateRangeAddRaw : modifier.standardRangeAddRaw;
            float[] reloadBank = alternateBank
                    ? modifier.alternateReloadRateAdd : modifier.standardReloadRateAdd;
            float[] playbackBank = alternateBank
                    ? modifier.alternatePlaybackRateAdd : modifier.standardPlaybackRateAdd;
            damageAddRaw += damageBank[slot];
            rangeAddRaw = (short) (rangeAddRaw + rangeBank[slot]);
            reloadAdd = Math.clamp(reloadAdd + reloadBank[slot], -1.0f, 10.0f);
            comboPlayback = Math.clamp(
                    comboPlayback + playbackBank[slot], 0.01f, 2.0f);
            // 0x006CB2B0 clamps the addition accumulator after every active
            // effect, including a zero-valued one, before adding it to base 1.0.
            globalPlaybackAdd = Math.clamp(
                    globalPlaybackAdd + modifier.globalPlaybackRateAdd, 0.01f, 2.0f);
        }
        return new Resolved(
                damageAddRaw,
                rangeAddRaw,
                reloadAdd,
                comboPlayback,
                1.0f + globalPlaybackAdd,
                activeEffectCount);
    }

    public record Resolved(
            int damageAddRaw,
            int rangeAddRaw,
            float reloadRateAdd,
            float slotPlaybackMultiplier,
            float globalPlaybackMultiplier,
            int activeEffectCount) {
        public float minecraftDamageAdd() {
            return damageAddRaw * ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC;
        }

        public float minecraftRangeAdd() {
            return rangeAddRaw * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
        }

        /** 0x0068D860 caps the complete ordinary rate at 1.6 times weapon AttackSpeed. */
        public float effectiveOrdinaryPlaybackRate(float weaponAttackSpeed) {
            return effectiveOrdinaryPlaybackRate(weaponAttackSpeed, 1.0f);
        }

        /** Includes the custom CUnit+0xC94/+0xC98/+0xC9C RangeType multiplier. */
        public float effectiveOrdinaryPlaybackRate(
                float weaponAttackSpeed, float customRangeMultiplier) {
            if (!Float.isFinite(weaponAttackSpeed) || weaponAttackSpeed <= 0.0f) {
                return 1.0f;
            }
            if (!Float.isFinite(customRangeMultiplier)
                    || customRangeMultiplier <= 0.0f) {
                customRangeMultiplier = 1.0f;
            }
            float multiplier = slotPlaybackMultiplier
                    * globalPlaybackMultiplier * customRangeMultiplier;
            return Math.min(weaponAttackSpeed * 1.6f, weaponAttackSpeed * multiplier);
        }
    }

    private static int[] copyTriplet(int[] values, String label) {
        if (values == null || values.length != 3) {
            throw new IllegalArgumentException(label + " must contain exactly three values");
        }
        return Arrays.copyOf(values, values.length);
    }

    private static float[] copyFiniteTriplet(float[] values, String label) {
        if (values == null || values.length != 3) {
            throw new IllegalArgumentException(label + " must contain exactly three values");
        }
        float[] result = Arrays.copyOf(values, values.length);
        for (float value : result) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException(label + " values must be finite");
            }
        }
        return result;
    }
}
